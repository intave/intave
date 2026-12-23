/*
 * Copyright 2026 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.cloud;

import ac.intave.cloud.protocol.Packet;
import ac.intave.cloud.protocol.listener.Serverbound;
import ac.intave.cloud.protocol.packets.ServerboundCommand;
import ac.intave.cloud.protocol.packets.ServerboundRequestTrustfactor;
import ac.intave.cloud.protocol.packets.base.ServerboundIncidentIdRequest;
import ac.intave.cloud.protocol.packets.player.ServerboundBroadcast;
import ac.intave.cloud.protocol.packets.player.ServerboundICER;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerInfoRequest;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerInfoSuggest;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerKicked;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerStoreSet;
import ac.intave.cloud.protocol.packets.player.ServerboundRequestPlaytime;
import ac.intave.cloud.protocol.packets.player.ServerboundViolationHistoryRequest;
import ac.intave.cloud.protocol.packets.player.playtime.PlaytimeOfDay;
import ac.intave.cloud.protocol.packets.player.violation.ViolationHistorySession;
import ac.intave.cloud.protocol.packets.sampling.ServerboundPassSample;
import com.google.gson.JsonObject;
import de.jpx3.intave.IntaveAccessor;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.annotate.HighOrderService;
import de.jpx3.intave.cleanup.ShutdownTasks;
import de.jpx3.intave.cloud.exception.ExceptionCollector;
import de.jpx3.intave.cloud.exception.ExceptionContext;
import de.jpx3.intave.cloud.protocol.CloudToken;
import de.jpx3.intave.cloud.request.CloudStorageGateaway;
import de.jpx3.intave.executor.BackgroundExecutors;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.executor.task.Task;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.ChatColor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongFunction;

import static de.jpx3.intave.user.permission.IntavePermissions.ALERT_RECEIVE;

@HighOrderService
public final class Cloud {
	private static final int MAX_RECONNECT_ATTEMPTS = 20;
	private static final int RECONNECT_COOLDOWN_HOURS = 12;

	private final ObjectStore objectStore = new ObjectStore();
	private final CloudStorageGateaway storageGateway = new CloudStorageGateaway(this);
	private final ExceptionCollector exceptions = new ExceptionCollector();

	private volatile CloudConfig cloudConfig;
	private Task keepAliveTask;
	private volatile Session session;
	private volatile int reconnectAttempts;
	private volatile boolean shuttingDown;

	public void init() {
		try {
			objectStore.initialize();
		} catch (Exception exception) {
			throw new IllegalStateException("Unable to initialize the cloud object store", exception);
		}
		ShutdownTasks.add(objectStore::shutdown);
		setupKeepAliveTick();
	}

	public void configInit(YamlConfiguration config) {
		cloudConfig = CloudConfig.from(config);
	}

	public CloudConfig config() {
		return cloudConfig;
	}

	public void connectMasterShard() {
		shuttingDown = false;
		if (cloudConfig.isEnabled()) {
			openSession(cloudConfig.connectionSettings());
			ShutdownTasks.add(this::disable);
		} else if (cloudConfig.connectionError() != null) {
			IntaveLogger.logger().error("[Cloud] " + cloudConfig.connectionError() + ". No connection attempted.");
		} else {
			IntaveLogger.logger().info("Cloud is disabled");
		}
	}

	private void disable() {
		shuttingDown = true;
		Session activeSession = session;
		if (activeSession != null) {
			activeSession.flushExceptions(exceptions);
			activeSession.closeAfterPendingWrites();
		}
		if (keepAliveTask != null) {
			keepAliveTask.cancel();
			keepAliveTask = null;
		}
	}

	public void openSession(CloudToken cloudToken) {
		if (shuttingDown) {
			return;
		}
		if (cloudToken == null) {
			throw new IllegalArgumentException("Shard cannot be null");
		}
		Session target = new Session(cloudToken, objectStore);
		target.tryToConnect(connected -> {
			if (connected) {
				onConnected(target);
			} else {
				onDisconnected(target, cloudToken);
			}
		});
	}

	private void onConnected(Session target) {
		if (shuttingDown) {
			target.close();
			return;
		}
		session = target;
		target.subscribeToStarted(unused -> onHandshakeCompleted(target));
	}

	private void onHandshakeCompleted(Session target) {
		IntaveLogger.logger().info("Handshake with cloud completed");
		if (reconnectAttempts > 0) {
			reconnectAttempts = 0;
			IntaveLogger.logger().info("Successfully reconnected to cloud");
		}
		setupPlayerStorage(target);
		Synchronizer.synchronize(() -> UserRepository.applyOnAll(user ->
			Synchronizer.synchronize(user, () -> announceUser(target, user))
		));
	}

	private void announceUser(Session target, User user) {
		if (session != target || UserRepository.userOf(user.id()) != user) {
			return;
		}
		target.announceUser(user);
		if (Modules.storage().storageGateway() == storageGateway && !user.storageLoaded()) {
			Modules.storage().requestStorageFor(user.player());
		}
	}

	private void onDisconnected(Session target, CloudToken cloudToken) {
		if (session != null && session != target) {
			return;
		}
		if (session == target && !shuttingDown) {
			Modules.nayoro().resetSamplingBufferSizes();
		}
		session = null;
		if (shuttingDown) {
			return;
		}

		long requestedMillis = target.reconnectDelayMillis();
		long delayTicks = reconnectDelayTicks(requestedMillis);
		String retry = "Retrying in " + ConnectionDiagnostics.retryDelay(delayTicks);
		if (requestedMillis > 0) {
			retry += " as requested by the cloud";
		}
		if (reconnectAttempts < MAX_RECONNECT_ATTEMPTS) {
			reconnectAttempts++;
			retry += ", attempt " + reconnectAttempts + "/" + MAX_RECONNECT_ATTEMPTS;
		} else if (requestedMillis <= 0) {
			retry = MAX_RECONNECT_ATTEMPTS + " attempts failed, retrying in " + RECONNECT_COOLDOWN_HOURS + " hours";
		}
		IntaveLogger.logger().warn(target.connectionReport() + ". " + retry);
		Tasks.delayedNamed("Cloud.reconnect", () ->
			BackgroundExecutors.executeWhenever(() -> openSession(cloudToken)), delayTicks).startSync();
	}

	long reconnectDelayTicks(long requestedMillis) {
		if (requestedMillis > 0) {
			// Round up to a full tick without overflowing for large delays.
			return 1 + (requestedMillis - 1) / 50;
		}
		if (reconnectAttempts >= MAX_RECONNECT_ATTEMPTS) {
			return 20L * 60 * 60 * RECONNECT_COOLDOWN_HOURS;
		}
		int seconds = (int) (Math.pow(2, reconnectAttempts + 1.75) * 2) + 10;
		return 20L * (seconds + (int) (seconds * Math.random() * 0.25));
	}

	private void setupKeepAliveTick() {
		keepAliveTask = Tasks.periodicNamed(
			"Cloud.heartbeat", this::heartbeat, 20 * 10, 20 * 60
		).startAsync();
	}

	private void setupPlayerStorage(Session target) {
		if (cloudConfig.features().cloudStorageEnabled() && target.canRequestPlayerStore()
			&& target.canSend(ServerboundPlayerStoreSet.class) && !Modules.storage().hasStorageGateway()) {
			IntaveAccessor.unsafeAccess().setStorageGateway(storageGateway);
		}
	}

	public long sentBytes() {
		Session target = session;
		return target != null ? target.sentBytes() : 0;
	}

	public long receivedBytes() {
		Session target = session;
		return target != null ? target.receivedBytes() : 0;
	}

	public boolean isConnected() {
		Session target = session;
		return target != null && target.active();
	}

	public boolean collectException(Throwable failure) {
		return collectException(failure, ExceptionContext.DEFAULT);
	}

	public boolean collectException(Throwable failure, ExceptionContext context) {
		CloudConfig config = cloudConfig;
		// Exception messages and their cause chains may contain player data.
		if (!shuttingDown && config != null && config.isEnabled() && config.privacy() == PrivacyMode.BEST_DETECTION) {
			return exceptions.collect(failure, System.currentTimeMillis(), context);
		}
		return false;
	}

	public void sendPlayerPacket(
		User user, LongFunction<? extends Packet<Serverbound>> generator
	) {
		Session target = session;
		if (target != null && target.active()) {
			target.sendUserPacket(user, generator);
		}
	}

	public boolean requestPlayerInfo(User viewer, String query, long targetId, long sessionId) {
		Session target = session;
		if (target == null || !target.canSend(ServerboundPlayerInfoRequest.class) || !viewer.hasPlayer()) return false;
		target.sendUserPacket(viewer, id -> new ServerboundPlayerInfoRequest(id, query, targetId, sessionId));
		return true;
	}

	public boolean canSuggestPlayerInfo(User viewer) {
		Session target = session;
		return target != null && target.canSend(ServerboundPlayerInfoSuggest.class) && target.hasUserId(viewer);
	}

	public void suggestPlayerInfo(User viewer, UUID request, String prefix) {
		Session target = session;
		if (target == null || !target.canSend(ServerboundPlayerInfoSuggest.class) || !target.hasUserId(viewer)) return;
		target.sendUserPacket(viewer, id -> new ServerboundPlayerInfoSuggest(id, request, prefix));
	}

	public void requestViolationHistory(User user, Consumer<List<ViolationHistorySession>> callback) {
		tryRequestViolationHistory(user, callback);
	}

	public boolean tryRequestViolationHistory(User user, Consumer<List<ViolationHistorySession>> callback) {
		Objects.requireNonNull(callback, "callback");
		Session target = session;
		if (target == null || !target.canRequestViolationHistory() || !user.hasPlayer()) {
			return false;
		}
		target.sendUserPacket(user, id -> {
			UUID requestId = UUID.randomUUID();
			target.registerViolationHistoryCallback(requestId, callback);
			return new ServerboundViolationHistoryRequest(id, requestId);
		});
		return true;
	}

	public void requestPlaytime(User user, Consumer<PlaytimeOfDay[]> callback) {
		Objects.requireNonNull(callback, "callback");
		Session target = session;
		if (target == null) {
			return;
		}
		target.sendUserPacket(user, id -> {
			UUID requestId = UUID.randomUUID();
			target.registerPlaytimeCallback(requestId, callback);
			return new ServerboundRequestPlaytime(id, requestId);
		});
	}

	public void requestIncidentId(User user, Consumer<String> callback) {
		Objects.requireNonNull(callback, "callback");
		Session target = session;
		if (target == null) {
			return;
		}
		target.sendUserPacket(user, id -> {
			UUID requestId = UUID.randomUUID();
			target.registerIncidentIdCallback(requestId, callback);
			return new ServerboundIncidentIdRequest(id, requestId);
		});
	}

	public void requestTrustfactor(User user) {
		sendPlayerPacket(user, ServerboundRequestTrustfactor::new);
	}

	/** Returns whether the request was queued. A missing key is delivered as null. */
	public boolean requestPlayerStore(User user, String key, Consumer<JsonObject> callback) {
		Session target = session;
		if (target == null || !user.hasPlayer() || !cloudConfig.features().cloudStorageEnabled()
			|| !target.canRequestPlayerStore()) {
			return false;
		}
		target.requestPlayerStore(user, key, callback);
		return true;
	}

	public boolean setPlayerStore(User user, String key, JsonObject value) {
		Session target = session;
		if (target == null || !user.hasPlayer() || !cloudConfig.features().cloudStorageEnabled()
			|| !target.canSend(ServerboundPlayerStoreSet.class)) {
			return false;
		}
		Objects.requireNonNull(key, "key");
		Objects.requireNonNull(value, "value");
		target.sendUserPacket(user, id -> new ServerboundPlayerStoreSet(id, key, value));
		return true;
	}

	public void reportCommandExecution(User user, String rawCommand, String command, String check, String threshold) {
		Session target = session;
		if (target == null || !target.canSend(ServerboundICER.class) || UserRepository.userOf(user.id()) != user) {
			return;
		}
		try {
			// Queue before dispatch since the command itself can log the player out.
			target.sendUserPacket(user, id -> new ServerboundICER(id, rawCommand, command, check, threshold));
		} catch (RuntimeException exception) {
			IntaveLogger.logger().warn("Failed to report command execution to cloud: " + Session.describeFailure(exception));
		}
	}

	public void broadcastStaffAlert(String alert) {
		String message = ChatColor.translateAlternateColorCodes('&', alert);
		Session target = session;
		if (target != null && target.canSend(ServerboundBroadcast.class)) {
			TextComponent text = new TextComponent(TextComponent.fromLegacyText(message));
			target.sendPacket(new ServerboundBroadcast(text, Collections.singletonList(ALERT_RECEIVE)));
			return;
		}
		UserRepository.applyOnOnlineUsers(user -> {
			if (user.receives(MessageChannel.ALERTS)) {
				user.sendMessage(message);
			}
		});
	}

	public boolean sendCommand(User user, String command) {
		if (!user.hasPlayer()) {
			return false;
		}
		Session target = session;
		if (target == null || !target.canSend(ServerboundCommand.class)) {
			return false;
		}
		target.sendUserPacket(user, playerId -> new ServerboundCommand(playerId, command));
		return true;
	}

	public void playerLogin(Player player) {
		User user = UserRepository.userOf(player);
		Session target = session;
		if (target != null) {
			target.announceUser(user);
		}
	}

	public void updatePlayerMetadata(User user) {
		Session target = session;
		if (target != null && UserRepository.userOf(user.id()) == user) {
			target.sendMetadataUpdate(user);
		}
	}

	public void playerLogout(Player player) {
		User user = UserRepository.userOf(player);
		if (Modules.nayoro().recordingActiveFor(user)) {
			Modules.nayoro().disableRecordingFor(user);
		}
		Session target = session;
		if (target != null) {
			target.sendUserLogout(user);
		}
	}

	public void playerKicked(Player player, String reason) {
		User user = UserRepository.userOf(player);
		Session target = session;
		UUID requestId = target == null ? null : target.consumeKickRequest(player.getUniqueId());
		UUID finalRequestId = requestId == null ? UUID.randomUUID() : requestId;
		String finalReason = reason == null ? "" : reason;
		sendPlayerPacket(user, id -> new ServerboundPlayerKicked(id, finalReason, finalRequestId));
	}

	private void heartbeat() {
		objectStore.garbageCollect();
		Session target = session;
		if (target != null) {
			target.garbageCollectCallbacks();
		}
		if (target == null || !target.active()) {
			return;
		}
		target.keepAliveTick();
		target.retryMissedAttestations();
		target.flushExceptions(exceptions);
	}

	public void uploadSample(
		Player player, ByteBuffer buffer,
		UUID transmissionId, int sampleSubIndex
	) {
		User user = UserRepository.userOf(player);
		Session target = session;
		if (target != null) {
			target.sendUserPacket(
				user,
				id -> new ServerboundPassSample(id, transmissionId, sampleSubIndex, buffer)
			);
		}
	}

	public void completeSampleTransmission(
		Player player, UUID transmissionId, int sampleSubIndex
	) {
		uploadSample(player, ByteBuffer.allocate(0), transmissionId, sampleSubIndex);
	}

	public boolean isEnabled() {
		return cloudConfig.isEnabled();
	}
}

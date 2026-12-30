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

import ac.intave.access.cloud.CloudCapability;
import ac.intave.access.cloud.CloudUnavailableException;
import ac.intave.access.player.UnknownPlayerException;
import ac.intave.cloud.protocol.AttestedPacket;
import ac.intave.cloud.protocol.Identity;
import ac.intave.cloud.protocol.Packet;
import ac.intave.cloud.protocol.listener.Serverbound;
import ac.intave.cloud.protocol.packets.ServerboundCommand;
import ac.intave.cloud.protocol.packets.ServerboundCorrection;
import ac.intave.cloud.protocol.packets.ServerboundRequestTrustfactor;
import ac.intave.cloud.protocol.packets.base.ServerboundIncidentIdRequest;
import ac.intave.cloud.protocol.packets.player.Ban;
import ac.intave.cloud.protocol.packets.player.ClientboundPlayerBanResult;
import ac.intave.cloud.protocol.packets.player.KickReasons;
import ac.intave.cloud.protocol.packets.player.ServerboundBroadcast;
import ac.intave.cloud.protocol.packets.player.ServerboundICER;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerBan;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerBanList;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerInfoRequest;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerInfoSuggest;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerKicked;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerStoreSet;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerUnban;
import ac.intave.cloud.protocol.packets.player.playtime.PlaytimeOfDay;
import ac.intave.cloud.protocol.packets.player.violation.ViolationHistorySession;
import ac.intave.cloud.protocol.packets.sampling.ServerboundPassSample;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.gson.JsonObject;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.annotate.HighOrderService;
import de.jpx3.intave.executor.ShutdownTasks;
import de.jpx3.intave.cloud.exception.ExceptionCollector;
import de.jpx3.intave.cloud.exception.ExceptionContext;
import de.jpx3.intave.cloud.protocol.CloudToken;
import de.jpx3.intave.cloud.request.CloudStorageGateaway;
import de.jpx3.intave.executor.BackgroundExecutors;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.executor.task.Task;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.player.PlayerKick;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.user.i18n.LanguagePreference;
import de.jpx3.intave.user.i18n.MessageRecipient;
import de.jpx3.intave.user.i18n.DurationTranslator;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.LongFunction;

import static de.jpx3.intave.user.permission.IntavePermissions.ALERT_RECEIVE;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_BANS;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_UNBAN;

@HighOrderService
public final class Cloud {
	private static final int MAX_RECONNECT_ATTEMPTS = 20;
	private static final int RECONNECT_COOLDOWN_HOURS = 12;

	private final ObjectStore objectStore = new ObjectStore();
	private final LocalBans localBans = new LocalBans(System::currentTimeMillis);
	private final BanCache banCache = new BanCache(System::currentTimeMillis, localBans::addressKey);
	private final Cache<UUID, Language> loginLanguages = CacheBuilder.newBuilder().maximumSize(16384).build();
	private final CloudStorageGateaway storageGateway = new CloudStorageGateaway(this);
	private final ExceptionCollector exceptions = new ExceptionCollector();

	private volatile CloudConfig cloudConfig;
	private Task keepAliveTask;
	private volatile Session session;
	private volatile int reconnectAttempts;
	private volatile boolean shuttingDown;

	public void init() {
		ShutdownTasks.add(localBans::clear);
		ShutdownTasks.add(banCache::clear);
		ShutdownTasks.add(loginLanguages::invalidateAll);
		try {
			objectStore.initialize();
		} catch (Exception exception) {
			throw new IllegalStateException("Unable to initialize the cloud object store", exception);
		}
		ShutdownTasks.add(objectStore::shutdown);
		setupKeepAliveTick();
	}

	public void configInit(YamlConfiguration config) {
		CloudConfig settings = CloudConfig.from(config);
		CloudToken token = settings.connectionSettings();
		localBans.configure(token == null ? null : token.token(), settings.shareBanIps());
		banCache.configure(token == null ? null : token.token(), settings.shareBanIps());
		cloudConfig = settings;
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
			IntaveLogger.logger().error(cloudConfig.connectionError() + ". No connection attempted.");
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
		if (session != target || shuttingDown) {
			return;
		}
		IntaveLogger.logger().info("Handshake with cloud completed");
		if (reconnectAttempts > 0) {
			reconnectAttempts = 0;
			IntaveLogger.logger().info("Successfully reconnected to cloud");
		}
		target.uploadBans(localBans, cloudConfig.shareBanIps());
		target.synchronizeBans(banCache);
		setupPlayerStorage(target);
		Synchronizer.synchronize(() -> UserRepository.applyOnAll(user ->
			Synchronizer.synchronize(user, () -> restoreUser(target, user))
		));
	}

	private void restoreUser(Session target, User user) {
		if (session != target || UserRepository.userOf(user.id()) != user) {
			return;
		}
		rememberLanguage(user);
		announceUser(target, user);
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
		if (supportsPlayerStorage(target) && !Modules.storage().hasStorageGateway()) {
			Modules.storage().setStorageGateway(storageGateway);
		}
	}

	private boolean supportsPlayerStorage(Session target) {
		return cloudConfig.features().cloudStorageEnabled() && target.canRequestPlayerStore()
			&& target.canSend(ServerboundPlayerStoreSet.class);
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

	private Session currentSession() {
		Session target = session;
		if (target == null || !target.active()) {
			throw new CloudUnavailableException("Intave Cloud is offline");
		}
		return target;
	}

	public boolean supports(CloudCapability capability) {
		Session target = session;
		return target != null && target.supports(capability);
	}

	public boolean collectException(Throwable failure) {
		return collectException(failure, ExceptionContext.DEFAULT);
	}

	public boolean collectException(Throwable failure, ExceptionContext context) {
		CloudConfig config = cloudConfig;
		// Exception messages and their cause chains may contain player data.
		if (!shuttingDown && config != null && config.isEnabled() && config.privacy() == PrivacyMode.BEST_DETECTION) {
			boolean queued = exceptions.collect(failure, System.currentTimeMillis(), context);
			Session target = session;
			if (queued && context == ExceptionContext.SIMULATED && target != null) {
				target.flushExceptions(exceptions, true);
			}
			return queued;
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

	public boolean banPlayer(User user, int durationSeconds) {
		if (!user.hasPlayer() || UserRepository.userOf(user.id()) != user) {
			return false;
		}
		Player player = user.player();
		if (!player.isOnline()) {
			return false;
		}
		rememberLanguage(user);
		Session target = session;
		if (target == null || !target.active()) {
			localBans.ban(user.id(), player.getName(), banAddressOf(player), durationSeconds);
			notifyConsole("Locally banned " + player.getName() + " for " + DurationTranslator.remaining(durationSeconds * 1000L, Language.ENGLISH) + ".");
			Synchronizer.synchronize(user, () -> {
				if (UserRepository.userOf(user.id()) == user && player.isOnline() && !isConnected()) {
					checkLocalBan(user);
				}
			});
			return true;
		}
		if (!target.canSend(ServerboundPlayerBan.class)) {
			return false;
		}
		// If login is still in flight, send the ban before logout with that login's assigned ID.
		target.sendUserReport(user, id -> new ServerboundPlayerBan(id, durationSeconds));
		return true;
	}

	public boolean unbanPlayer(MessageRecipient sender, String target) {
		if (!isConnected()) {
			sender.sendMessage("[Intave] " + localBans.unban(target));
			return true;
		}
		return sendBanRequest(sender, new ServerboundPlayerUnban(target), COMMAND_UNBAN);
	}

	public boolean listBans(MessageRecipient sender) {
		if (!isConnected()) {
			localBans.list().forEach(line -> sender.sendMessage("[Intave] " + line));
			return true;
		}
		return sendBanRequest(sender, new ServerboundPlayerBanList(), COMMAND_BANS);
	}

	private static void notifyConsole(String message) {
		Bukkit.getConsoleSender().sendMessage("[Intave] " + message);
	}

	static void showConsoleBanResult(ClientboundPlayerBanResult result) {
		Synchronizer.synchronizeGlobal(() -> showBanResult(result, Cloud::notifyConsole, System.currentTimeMillis()));
	}

	private static void showBanResult(ClientboundPlayerBanResult result, Consumer<String> reply, long now) {
		Ban ban = result.ban();
		String remaining = ban == null ? null : DurationTranslator.remaining(ban.expiresAtMillis() - now, Language.ENGLISH);
		String target = result.target();
		switch (result.status()) {
			case BANNED:
			case BANNED_WITH_IP:
				String scope = result.status() == ClientboundPlayerBanResult.Status.BANNED_WITH_IP
					? "Account and IP." : "Account only.";
				reply.accept("Banned " + ban.original().name() + " for " + remaining + ". " + scope);
				break;
			case LISTED:
			case LIST_CONTINUATION:
				int start = result.status() == ClientboundPlayerBanResult.Status.LIST_CONTINUATION ? 1 : 0;
				for (int i = start; i < ban.players().size(); i++) {
					Identity player = ban.players().get(i);
					String source = i == 0 ? "" : " (inherited from " + ban.original().name() + ")";
					reply.accept(player.name() + " [" + player.id() + "] ban expires in " + remaining + source);
				}
				break;
			case EMPTY:
				reply.accept("No active bans.");
				break;
			case UNBANNED:
				reply.accept("Removed the ban for " + target + " and its inherited entries.");
				break;
			case NOT_FOUND:
				reply.accept("No active ban for " + target + ".");
				break;
			case MULTIPLE_ACCOUNTS:
				reply.accept("Multiple accounts match " + target + ". Use a UUID from " + IntavePlugin.command().path() + " bans.");
				break;
			case MULTIPLE_BANS:
				reply.accept("Multiple bans cover " + target + ". Unban the original account from " + IntavePlugin.command().path() + " bans.");
				break;
			case PLAYER_OFFLINE:
				reply.accept("Ban failed. The player is no longer connected.");
				break;
			case MISSING_UUID:
				reply.accept("Ban failed. The player has no UUID.");
				break;
		}
	}

	private static InetAddress banAddressOf(Player player) {
		if (!CloudConfig.INCLUDE_BAN_IPS) {
			return null;
		}
		InetSocketAddress address = player.getAddress();
		return address == null ? null : address.getAddress();
	}

	private boolean checkLocalBan(User user) {
		Player player = user.player();
		long expires = localBans.checkJoin(user.id(), player.getName(), banAddressOf(player));
		if (expires == 0) {
			return false;
		}
		PlayerKick.kick(user, KickReasons.ban(expires));
		return true;
	}

	private boolean sendBanRequest(MessageRecipient sender, AttestedPacket<Serverbound> packet, String permission) {
		Session target = session;
		if (target == null || !target.canSend(packet)) {
			return false;
		}
		target.sendBanRequest(packet, results -> {
			Consumer<String> reply = line -> sender.sendMessage("[Intave] " + line);
			Runnable deliver = () -> {
				long now = System.currentTimeMillis();
				results.forEach(result -> showBanResult(result, reply, now));
			};
			if (sender instanceof User) {
				User user = (User) sender;
				Synchronizer.synchronize(user, () -> {
					if (UserRepository.userOf(user.id()) == user && user.player().hasPermission(permission)) {
						deliver.run();
					}
				});
			} else {
				Synchronizer.synchronizeGlobal(deliver);
			}
		});
		return true;
	}

	public boolean requestPlayerInfo(User viewer, String query, long targetId, long sessionId) {
		Session target = session;
		if (target == null || !target.canSend(ServerboundPlayerInfoRequest.class) || !viewer.hasPlayer()) {
			return false;
		}
		target.sendUserPacket(viewer, id -> new ServerboundPlayerInfoRequest(id, query, targetId, sessionId));
		return true;
	}

	public boolean canSuggestPlayerInfo(User viewer) {
		Session target = session;
		return target != null && target.canSend(ServerboundPlayerInfoSuggest.class) && target.hasUserId(viewer);
	}

	public void suggestPlayerInfo(User viewer, UUID request, String prefix) {
		Session target = session;
		if (target == null || !target.canSend(ServerboundPlayerInfoSuggest.class) || !target.hasUserId(viewer)) {
			return;
		}
		target.sendUserPacket(viewer, id -> new ServerboundPlayerInfoSuggest(id, request, prefix));
	}

	public CompletableFuture<List<ViolationHistorySession>> violationHistory(User user) {
		return currentSession().violationHistory(user);
	}

	public CompletableFuture<PlaytimeOfDay[]> playtimeHistory(User user) {
		return currentSession().playtimeHistory(user);
	}

	public boolean tryRequestViolationHistory(User user, Consumer<List<ViolationHistorySession>> callback) {
		Objects.requireNonNull(callback, "callback");
		try {
			violationHistory(user).thenAccept(callback);
			return true;
		} catch (CloudUnavailableException | UnknownPlayerException | UnsupportedOperationException unavailable) {
			return false;
		}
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

	public void reportCorrection(Player player, Correction correction) {
		Session target = session;
		if (target == null || !target.canSend(ServerboundCorrection.class)) {
			return;
		}
		User user = UserRepository.userOf(player);
		if (!user.hasPlayer() || user.player() != player) {
			return;
		}
		try {
			target.sendUserReport(user, id -> new ServerboundCorrection(
				id, correction.checkName(), correction.type().name(), correction.reason()
			));
		} catch (RuntimeException exception) {
			IntaveLogger.logger().warn("Failed to report correction to cloud: " + Session.describeFailure(exception));
		}
	}

	public void reportCommandExecution(User user, String rawCommand, String command, String check, String threshold) {
		Session target = session;
		if (target == null || !target.canSend(ServerboundICER.class) || UserRepository.userOf(user.id()) != user) {
			return;
		}
		try {
			target.sendUserReport(user, id -> new ServerboundICER(id, rawCommand, command, check, threshold));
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

	/** Applies the choice immediately and returns whether the network write was queued. */
	public boolean setLanguage(User user, LanguagePreference preference) {
		if (!user.hasPlayer() || UserRepository.userOf(user.id()) != user) {
			return false;
		}
		user.meta().protocol().languagePreference.set(preference);
		loginLanguages.put(user.id(), user.language());
		Session target = session;
		if (target == null || !supportsPlayerStorage(target)) {
			return false;
		}
		// A server switch during login must still send the choice before logout.
		target.sendUserReport(user, id -> new ServerboundPlayerStoreSet(id, LanguagePreference.STORE_KEY, preference.toJson()));
		return true;
	}

	private void announceUser(Session target, User user) {
		target.announceUser(user);
		if (!supportsPlayerStorage(target)) {
			return;
		}
		UUID id = user.id();
		ProtocolMetadata protocol = user.meta().protocol();
		LanguagePreference previous = protocol.languagePreference.get();
		target.requestPlayerStore(user, LanguagePreference.STORE_KEY, value -> {
			if (session != target || UserRepository.userOf(id) != user) {
				return;
			}
			// Keep any choice made after login, including an explicit reset.
			if (protocol.languagePreference.compareAndSet(previous, LanguagePreference.fromJson(value))) {
				rememberLanguage(user);
			}
		});
	}

	// Brand updates can arrive before client settings. Don't overwrite a known language with a default.
	private void rememberLanguage(User user) {
		ProtocolMetadata protocol = user.meta().protocol();
		String locale = protocol.reportedLocale();
		if (!protocol.languagePreference.get().automatic() || (locale != null && !locale.isEmpty())) {
			loginLanguages.put(user.id(), user.language());
		}
	}

	/** Pre-login runs before the client sends its current language. */
	public Language loginLanguage(UUID id) {
		Language language = loginLanguages.getIfPresent(id);
		return language == null ? banCache.language(id) : language;
	}

	/** Never wait for a cloud response during pre-login. */
	public long checkLogin(UUID id, String name, InetAddress address) {
		long expiry = banCache.checkLogin(id, name, address);
		if (!isConnected()) {
			InetAddress localAddress = CloudConfig.INCLUDE_BAN_IPS ? address : null;
			expiry = Math.max(expiry, localBans.checkJoin(id, name, localAddress));
		}
		return expiry;
	}

	public void playerLogin(Player player) {
		User user = UserRepository.userOf(player);
		if (!user.hasPlayer() || user.player() != player) {
			return;
		}
		rememberLanguage(user);
		Session target = session;
		if ((target == null || !target.active()) && checkLocalBan(user)) {
			return;
		}
		if (target != null) {
			announceUser(target, user);
		}
	}

	public void updatePlayerMetadata(User user) {
		if (UserRepository.userOf(user.id()) != user) {
			return;
		}
		rememberLanguage(user);
		Session target = session;
		if (target != null) {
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
		Session target = session;
		UUID requestId = target == null ? null : target.consumeKickRequest(player.getUniqueId());
		if (target == null || !target.canSend(ServerboundPlayerKicked.class)) {
			return;
		}
		User user = UserRepository.userOf(player);
		UUID finalRequestId = requestId == null ? UUID.randomUUID() : requestId;
		String finalReason = reason == null ? "" : reason;
		target.sendUserReport(user, id -> new ServerboundPlayerKicked(id, finalReason, finalRequestId));
	}

	private void heartbeat() {
		objectStore.garbageCollect();
		localBans.removeExpired();
		banCache.heartbeat();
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

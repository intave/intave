/*
 * Copyright 2027 Intave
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
import ac.intave.cloud.protocol.*;
import ac.intave.cloud.protocol.compression.CompressionAlgorithm;
import ac.intave.cloud.protocol.compression.CompressionAlgorithms;
import ac.intave.cloud.protocol.listener.Clientbound;
import ac.intave.cloud.protocol.listener.Serverbound;
import ac.intave.cloud.protocol.packets.ServerboundExceptionReport;
import ac.intave.cloud.protocol.packets.base.ClientboundDisconnect;
import ac.intave.cloud.protocol.packets.base.ServerboundKeepAlive;
import ac.intave.cloud.protocol.packets.player.ClientboundBanRemoval;
import ac.intave.cloud.protocol.packets.player.ClientboundBanSnapshot;
import ac.intave.cloud.protocol.packets.player.ClientboundBanUpdate;
import ac.intave.cloud.protocol.packets.player.ServerboundBanMatch;
import ac.intave.cloud.protocol.packets.player.ServerboundBanSnapshotRequest;
import ac.intave.cloud.protocol.packets.player.ClientboundPlayerBanResult;
import ac.intave.cloud.protocol.packets.player.ClientboundPlayerStoreGive;
import ac.intave.cloud.protocol.packets.player.ClientboundRespondPlaytime;
import ac.intave.cloud.protocol.packets.player.ServerboundRequestPlaytime;
import ac.intave.cloud.protocol.packets.player.ClientboundViolationHistoryResponse;
import ac.intave.cloud.protocol.packets.player.ServerboundViolationHistoryRequest;
import ac.intave.cloud.protocol.packets.player.ServerboundMetadataUpdate;
import ac.intave.cloud.protocol.packets.player.ServerboundPacketLog;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerBanUpload;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerLogin;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerLogout;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerStoreGet;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerUnban;
import ac.intave.cloud.protocol.packets.player.playtime.PlaytimeOfDay;
import ac.intave.cloud.protocol.packets.player.violation.ViolationHistorySession;
import ac.intave.cloud.protocol.pipeline.*;
import com.google.common.collect.HashBasedTable;
import com.google.common.collect.Table;
import com.google.gson.JsonObject;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.cloud.exception.ExceptionCollector;
import de.jpx3.intave.cloud.exception.ExceptionContext;
import de.jpx3.intave.cloud.protocol.Attestation;
import de.jpx3.intave.cloud.protocol.Attestations;
import de.jpx3.intave.cloud.protocol.CloudToken;
import de.jpx3.intave.cloud.protocol.pipeline.Errors;
import de.jpx3.intave.cloud.protocol.pipeline.HandshakeReceiver;
import de.jpx3.intave.executor.BackgroundExecutors;
import de.jpx3.intave.executor.IntaveThreadFactory;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.ProtocolVersions;
import io.netty.bootstrap.Bootstrap;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.timeout.ReadTimeoutHandler;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import javax.crypto.Cipher;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.channels.ClosedChannelException;
import java.security.Key;
import java.security.PublicKey;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.LongFunction;

import static ac.intave.cloud.protocol.Direction.CLIENTBOUND;
import static ac.intave.cloud.protocol.Direction.SERVERBOUND;
import static io.netty.channel.ChannelOption.CONNECT_TIMEOUT_MILLIS;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;

public final class Session {
	public static final int READ_TIMEOUT_SECONDS = 120;
	private static final int CONNECT_WAIT_SECONDS = 10;

	private CloudToken cloudToken;
	private volatile Channel channel;
	private ProtocolSpecification protocol = new ProtocolSpecification();
	private final Queue<Packet<Serverbound>> pendingOutgoing = new ConcurrentLinkedQueue<>();
	private final Queue<Packet<Clientbound>> pendingIncoming = new ConcurrentLinkedQueue<>();
	private final List<Consumer<Void>> startupSubscribers = new ArrayList<>();
	private final List<Consumer<Session>> shutdownSubscribers = new ArrayList<>();

	private PublicKey serverPublicKey;
	private String encryptionAlgorithm;
	private String encryptionScheme;
	private Key primaryKey;
	private byte[] verifyBytes;
	private CompressionAlgorithm compressionAlgorithm = CompressionAlgorithms.initial();

	private volatile boolean started;
	private volatile long reconnectDelayMillis;
	private final AtomicReference<String> closeReason = new AtomicReference<>();
	private volatile String connectionReport;
	private final LongAdder receivedBytes = new LongAdder();
	private final LongAdder sentBytes = new LongAdder();

	private final Map<UUID, Long> userToPlayerId = new HashMap<>();
	private final Long2ObjectMap<UUID> playerIdToUser = new Long2ObjectOpenHashMap<>();
	private final Long2ObjectMap<PacketLogging.Recording> packetLogs = new Long2ObjectOpenHashMap<>();
	private final Map<UUID, Deque<PendingPlayerLogin>> pendingLogins = new HashMap<>();
	private final Map<UUID, UUID> pendingKickRequests = new ConcurrentHashMap<>();
	private final HistoryRequests<List<ViolationHistorySession>> violationHistoryRequests = new HistoryRequests<>();
	private final HistoryRequests<PlaytimeOfDay[]> playtimeRequests = new HistoryRequests<>();
	private final Map<UUID, PendingConsumer<String>> incidentIdCallbacks = new ConcurrentHashMap<>();
	private final Table<Long, String, PlayerStoreCallbacks> playerStoreCallbacks = HashBasedTable.create();
	private final Map<AttestedPacket<Serverbound>, Consumer<List<ClientboundPlayerBanResult>>> banCallbacks = new HashMap<>();
	private final List<ClientboundPlayerBanResult> banResults = new ArrayList<>();
	private final ObjectStore objectStore;
	private volatile BanCache banCache;
	private final Attestations attestations = new Attestations();
	private final Executor sendExecutor;
	// Only touched on the channel's event loop. One failed batch shares a cause across its promises.
	private final Map<ClosedChannelException, Map<String, Integer>> closedWrites = new IdentityHashMap<>();

	public Session(CloudToken cloudToken) {
		this(cloudToken, new ObjectStore());
	}

	public Session(CloudToken cloudToken, ObjectStore objectStore) {
		this(cloudToken, objectStore, BackgroundExecutors::execute);
	}

	public Session(CloudToken cloudToken, ObjectStore objectStore, Executor sendExecutor) {
		this.cloudToken = cloudToken;
		this.objectStore = objectStore;
		this.sendExecutor = sendExecutor;
	}

	public ObjectStore objectStore() {
		return objectStore;
	}

	public void tryToConnect(Consumer<Boolean> connectionListener) {
		ConnectionDiagnostics diagnostics = new ConnectionDiagnostics(cloudToken, System::nanoTime);
		EventLoopGroup group = null;
		try {
			group = new NioEventLoopGroup(2, IntaveThreadFactory.ofPriority(3));
			ChannelFuture connectFuture = bootstrap(group, diagnostics).connect(cloudToken.domain(), cloudToken.port());
			channel = connectFuture.channel();
			if (!connectFuture.await(CONNECT_WAIT_SECONDS, SECONDS)) {
				connectionReport = diagnostics.failed("Connection timed out after " + CONNECT_WAIT_SECONDS + " seconds", null);
				connectFuture.cancel(false);
			} else if (!connectFuture.isSuccess()) {
				connectionReport = diagnostics.failed("Unable to connect", connectFuture.cause());
			} else {
				connectionListener.accept(true);
				listenForClose(group, diagnostics, connectionListener);
				return;
			}
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			connectionReport = diagnostics.failed("Interrupted while connecting", exception);
		} catch (Exception exception) {
			connectionReport = diagnostics.failed("Failed to initialize connection", exception);
		}
		if (channel != null) {
			channel.close();
		}
		if (group != null) {
			group.shutdownGracefully();
		}
		connectionListener.accept(false);
	}

	private Bootstrap bootstrap(EventLoopGroup group, ConnectionDiagnostics diagnostics) {
		return new Bootstrap().group(group).channel(NioSocketChannel.class)
			.option(CONNECT_TIMEOUT_MILLIS, 8000).handler(new ChannelInitializer<SocketChannel>() {
				@Override
				protected void initChannel(SocketChannel ch) {
					ch.pipeline().addLast("diagnostics", diagnostics)
						.addLast("timeout", new ReadTimeoutHandler(READ_TIMEOUT_SECONDS))
						.addLast("decompression", new Decompression(256, compressionAlgorithm))
						.addLast("compression", new Compression(256, compressionAlgorithm))
						.addLast("batching", new Batching(1024 * 128, 500, MILLISECONDS))
						.addLast("codec", new PacketCodec(protocol, CLIENTBOUND))
						.addLast("processor", new HandshakeReceiver(Session.this))
						.addLast("errors", new Errors(Session.this));
				}
			});
	}

	private void listenForClose(EventLoopGroup group, ConnectionDiagnostics diagnostics, Consumer<Boolean> connectionListener) {
		channel.closeFuture().addListener(closeFuture -> {
			connectionReport = diagnostics.closed(this, closeReason.get(), closeFuture.cause());
			started = false;
			try {
				notifyShutdownSubscribers();
			} finally {
				group.shutdownGracefully();
				connectionListener.accept(false);
			}
		});
	}

	public void keepAliveTick() {
		if (canSend(ServerboundKeepAlive.class)) {
			sendPacket(new ServerboundKeepAlive());
		}
	}

	public void retryMissedAttestations() {
		sendExecutor.execute(() -> {
			attestations.removeExpired();
			Channel current = channel;
			if (current != null) {
				attestations.forEachResendable(
					() -> started && channel == current && current.isActive() && current.isWritable(),
					this::writePacket
				);
			}
		});
	}

	public void confirmAttestations(List<UUID> uuids) {
		sendExecutor.execute(() -> attestations.confirm(uuids));
	}

	public boolean active() {
		return started && channel != null && channel.isActive();
	}

	public synchronized void reset() {
		cloudToken = null;
		channel = null;
		protocol = new ProtocolSpecification();
		compressionAlgorithm = CompressionAlgorithms.initial();
		started = false;
		reconnectDelayMillis = 0;
		closeReason.set(null);
		connectionReport = null;
		pendingIncoming.clear();
		pendingOutgoing.clear();
		userToPlayerId.clear();
		playerIdToUser.clear();
		clearPendingRequests();
	}

	public void sendUserPacket(
		User user, LongFunction<? extends Packet<Serverbound>> packetGenerator
	) {
		withPlayerId(user, false, enqueuePacket(packetGenerator));
	}

	/** Reports can outlive the player. Capture only the event data in the factory. */
	void sendUserReport(User user, LongFunction<? extends AttestedPacket<Serverbound>> report) {
		withPlayerId(user, true, enqueuePacket(report));
	}

	private LongConsumer enqueuePacket(LongFunction<? extends Packet<Serverbound>> generator) {
		return id -> sendExecutor.execute(() -> sendPacketNow(generator.apply(id)));
	}

	private synchronized void withPlayerId(User user, boolean retainOnLogout, LongConsumer enqueue) {
		if (!user.hasPlayer()) {
			return;
		}
		UUID userId = user.id();
		if (hasUserId(userId)) {
			enqueue.accept(playerIdByUser(userId));
		} else {
			Deque<PendingPlayerLogin> logins = pendingLogins.get(userId);
			PendingPlayerLogin login = logins == null ? requestPlayerId(user, userId) : logins.getLast();
			login.enqueue(enqueue, retainOnLogout);
		}
	}

	CompletableFuture<List<ViolationHistorySession>> violationHistory(User user) {
		return requestHistory(user, CloudCapability.VIOLATION_HISTORY, violationHistoryRequests, ServerboundViolationHistoryRequest::new);
	}

	CompletableFuture<PlaytimeOfDay[]> playtimeHistory(User user) {
		return requestHistory(user, CloudCapability.PLAYTIME_HISTORY, playtimeRequests, ServerboundRequestPlaytime::new);
	}

	private synchronized <T> CompletableFuture<T> requestHistory(
		User user, CloudCapability capability, HistoryRequests<T> requests, BiFunction<Long, UUID, Packet<Serverbound>> packet
	) {
		if (!active()) {
			throw new CloudUnavailableException("Intave Cloud is offline");
		}
		if (!supports(capability)) {
			throw new UnsupportedOperationException("Intave Cloud does not support " + capability);
		}
		if (!user.hasPlayer() || UserRepository.userOf(user.id()) != user) {
			throw new UnknownPlayerException("Player is no longer tracked");
		}
		UUID requestId = UUID.randomUUID();
		CompletableFuture<T> result = requests.start(requestId, user.id(), channel.eventLoop());
		try {
			withPlayerId(user, false, id -> {
				if (!result.isDone()) {
					sendPacket(packet.apply(id, requestId));
				}
			});
		} catch (RuntimeException failure) {
			result.completeExceptionally(failure);
		}
		return result;
	}

	public void registerIncidentIdCallback(UUID requestId, Consumer<String> callback) {
		incidentIdCallbacks.put(requestId, new PendingConsumer<>(callback));
	}

	boolean canRequestPlayerStore() {
		return canSend(ServerboundPlayerStoreGet.class)
			&& protocol.packetAvailable(CLIENTBOUND, PacketRegistry.clientboundName(ClientboundPlayerStoreGive.class));
	}

	boolean supports(CloudCapability capability) {
		switch (capability) {
			case VIOLATION_HISTORY:
				return canSend(ServerboundViolationHistoryRequest.class)
					&& protocol.packetAvailable(CLIENTBOUND, PacketRegistry.clientboundName(ClientboundViolationHistoryResponse.class));
			case PLAYTIME_HISTORY:
				return canSend(ServerboundRequestPlaytime.class)
					&& protocol.packetAvailable(CLIENTBOUND, PacketRegistry.clientboundName(ClientboundRespondPlaytime.class));
			default:
				return false;
		}
	}

	void requestPlayerStore(User user, String key, Consumer<JsonObject> callback) {
		Objects.requireNonNull(key, "key");
		Objects.requireNonNull(callback, "callback");
		withPlayerId(user, false, id -> {
			playerStoreCallbacks.row(id).computeIfAbsent(key, ignored -> new PlayerStoreCallbacks()).add(callback);
			sendPacket(new ServerboundPlayerStoreGet(id, key));
		});
	}

	public synchronized void completePlayerStore(long playerId, String key, JsonObject value) {
		PlayerStoreCallbacks callbacks = playerStoreCallbacks.get(playerId, key);
		if (callbacks == null) {
			return;
		}
		PendingConsumer<JsonObject> pending = callbacks.poll(System.currentTimeMillis());
		if (callbacks.isEmpty()) {
			playerStoreCallbacks.remove(playerId, key);
		}
		if (pending != null) {
			BackgroundExecutors.execute(() -> pending.accept(value));
		}
	}

	public void rememberKickRequest(long playerId, UUID requestId) {
		UUID playerUuid = playerUUIDBy(playerId);
		if (playerUuid != null && requestId != null) {
			pendingKickRequests.put(playerUuid, requestId);
		}
	}

	public UUID consumeKickRequest(UUID playerUuid) {
		return pendingKickRequests.remove(playerUuid);
	}

	public void completeViolationHistory(UUID requestId, List<ViolationHistorySession> sessions) {
		violationHistoryRequests.complete(requestId, sessions);
	}

	public void completePlaytime(UUID requestId, PlaytimeOfDay[] playtime) {
		playtimeRequests.complete(requestId, playtime);
	}

	public void completeIncidentId(UUID requestId, String incidentId) {
		complete(incidentIdCallbacks, requestId, incidentId);
	}

	public void garbageCollectCallbacks() {
		garbageCollectCallbacks(System.currentTimeMillis());
	}

	synchronized void garbageCollectCallbacks(long now) {
		incidentIdCallbacks.entrySet().removeIf(entry -> entry.getValue().expired(now));
		playerStoreCallbacks.values().forEach(callbacks -> callbacks.expire(now));
	}

	public synchronized void announceUser(User user) {
		if (!user.hasPlayer()) {
			return;
		}
		UUID userId = user.id();
		if (!hasUserId(userId)) {
			requestPlayerId(user, userId);
		}
	}

	synchronized void sendMetadataUpdate(User user) {
		// Until login completes, setUserId will pick up the latest values in one snapshot.
		if (!canSend(ServerboundMetadataUpdate.class) || !user.hasPlayer() || !hasUserId(user)) {
			return;
		}
		ProtocolMetadata metadata = user.meta().protocol();
		sendPacket(new ServerboundMetadataUpdate(playerIdByUser(user), metadata.clientBrand(), metadata.reportedLocale()));
	}

	public synchronized void sendUserLogout(User user) {
		UUID userId = user.id();
		cancelHistory(userId);
		if (!hasUserId(userId)) {
			Deque<PendingPlayerLogin> logins = pendingLogins.get(userId);
			if (logins != null) {
				logins.getLast().logout();
			}
			return;
		}
		long playerId = playerIdByUser(userId);
		sendPacket(new ServerboundPlayerLogout(playerId));
		removeUserId(userId);
	}

	public void sendPacket(Packet<Serverbound> packet) {
		sendExecutor.execute(() -> sendPacketNow(packet));
	}

	boolean canSyncBans() {
		return canSend(ServerboundBanSnapshotRequest.class) && canSend(ServerboundBanMatch.class)
			&& protocol.packetAvailable(CLIENTBOUND, PacketRegistry.clientboundName(ClientboundBanSnapshot.class))
			&& protocol.packetAvailable(CLIENTBOUND, PacketRegistry.clientboundName(ClientboundBanUpdate.class))
			&& protocol.packetAvailable(CLIENTBOUND, PacketRegistry.clientboundName(ClientboundBanRemoval.class));
	}

	synchronized void synchronizeBans(BanCache cache) {
		if (!active()) {
			return;
		}
		banCache = cache;
		cache.start(this);
	}

	public void receiveBanSnapshot(ClientboundBanSnapshot packet) {
		BanCache cache = banCache;
		if (cache != null) {
			cache.receive(this, packet);
		}
	}

	public void receiveBanUpdate(ClientboundBanUpdate packet) {
		BanCache cache = banCache;
		if (cache != null) {
			cache.receive(this, packet);
		}
	}

	public void receiveBanRemoval(ClientboundBanRemoval packet) {
		BanCache cache = banCache;
		if (cache != null) {
			cache.receive(this, packet);
		}
	}

	public void observeBanKick(User user, long expires) {
		BanCache cache = banCache;
		if (cache == null) {
			return;
		}
		InetSocketAddress address = user.player().getAddress();
		if (address != null) {
			cache.observeKick(this, user.id(), address.getAddress(), expires);
		}
	}

	void sendBanRequest(AttestedPacket<Serverbound> packet, Consumer<List<ClientboundPlayerBanResult>> callback) {
		sendExecutor.execute(() -> {
			synchronized (this) {
				if (!canSend(packet)) {
					return;
				}
				banCallbacks.put(packet, callback);
			}
			attestations.add(new Attestation(packet, 3, 60, SECONDS, success -> completeBanRequest(packet, success)));
			writePacket(packet);
		});
	}

	// Monolith writes each command's results together, followed by its acknowledgement.
	// Only the acknowledgement identifies the request, so process both on the same executor.
	public void receiveBanResult(ClientboundPlayerBanResult result) {
		sendExecutor.execute(() -> {
			if (!bufferBanResult(result)) {
				Cloud.showConsoleBanResult(result);
			}
		});
	}

	private synchronized boolean bufferBanResult(ClientboundPlayerBanResult result) {
		if (banCallbacks.isEmpty()) {
			return false;
		}
		switch (result.status()) {
			case LISTED:
			case LIST_CONTINUATION:
			case EMPTY:
				break;
			default:
				// Unban results carry the target. Ban creation always replies to the console.
				if (result.target() == null) {
					return false;
				}
		}
		banResults.add(result);
		return true;
	}

	private void completeBanRequest(AttestedPacket<Serverbound> packet, boolean success) {
		Consumer<List<ClientboundPlayerBanResult>> callback;
		List<ClientboundPlayerBanResult> results;
		synchronized (this) {
			callback = banCallbacks.remove(packet);
			if (callback == null) {
				return;
			}
			if (!success) {
				if (banCallbacks.isEmpty()) {
					banResults.clear();
				}
				return;
			}
			// A late reply to an expired request must never cross command permissions or targets.
			String target = packet instanceof ServerboundPlayerUnban ? ((ServerboundPlayerUnban) packet).target() : null;
			banResults.removeIf(result -> !Objects.equals(target, result.target()));
			results = new ArrayList<>(banResults);
			banResults.clear();
		}
		if (!results.isEmpty()) {
			callback.accept(results);
		}
	}

	void uploadBans(LocalBans bans, boolean shareAddresses) {
		if (!canSend(ServerboundPlayerBanUpload.class)) {
			return;
		}
		sendExecutor.execute(() -> {
			CloudToken token = cloudToken;
			if (token == null || !canSend(ServerboundPlayerBanUpload.class)) {
				return;
			}
			bans.upload(token.token(), shareAddresses, (packet, confirmed) -> {
				attestations.add(new Attestation(packet, 3, 60, SECONDS, success -> {
					if (success) {
						confirmed.run();
					}
				}));
				writePacket(packet);
			});
		});
	}

	void flushExceptions(ExceptionCollector exceptions) {
		flushExceptions(exceptions, false);
	}

	void flushExceptions(ExceptionCollector exceptions, boolean immediateOnly) {
		if (exceptions.isEmpty()) {
			return;
		}
		sendExecutor.execute(() -> {
			// Keep reports in the shared collector until a heartbeat has a writable connection.
			Channel current = channel;
			if (current != null && current.isWritable() && canSend(ServerboundExceptionReport.class)) {
				List<ServerboundExceptionReport> reports = immediateOnly ? exceptions.drainImmediate() : exceptions.drain();
				reports.forEach(this::sendPacketNow);
			}
		});
	}

	private void sendPacketNow(Packet<Serverbound> packet) {
		if (!packetSupported(packet)) {
			return;
		}
		if (packet instanceof AttestedPacket) {
			AttestedPacket<Serverbound> attestedPacket = (AttestedPacket<Serverbound>) packet;
			if (attestedPacket.hasIdempotencyToken()) {
				throw new IllegalArgumentException("AttestedPacket already has an idempotency token");
			}
			attestations.add(new Attestation(attestedPacket, 3, 60, SECONDS));
		}
		writePacket(packet);
	}

	private void writePacket(Packet<Serverbound> packet) {
		pendingOutgoing.add(packet);
		flushPendingPackets();
	}

	public long sentBytes() {
		return sentBytes.longValue();
	}

	public long receivedBytes() {
		return receivedBytes.longValue();
	}

	public void receivePacketLater(Packet<Clientbound> packet) {
		pendingIncoming.add(packet);
	}

	public Queue<Packet<Clientbound>> pendingIncoming() {
		return pendingIncoming;
	}

	public synchronized void setEncryption(Cipher downwardDecryption, Cipher upwardEncryption) {
		ChannelPipeline pipeline = channel.pipeline();
		ChannelHandler current = pipeline.get("encryption");

		Encryption encryption = new Encryption(upwardEncryption, sentBytes);
		Decryption decryption = new Decryption(downwardDecryption, receivedBytes);

		if (current == null) {
			pipeline.addAfter("timeout", "encryption", encryption);
			pipeline.addAfter("timeout", "decryption", decryption);

			pipeline.addAfter("decryption", "accumulator", new Accumulator());
			pipeline.addAfter("encryption", "prepender", new Prepender());
		} else {
			pipeline.replace("encryption", "encryption", encryption);
			pipeline.replace("decryption", "decryption", decryption);
		}
	}

	public void setProcessor(ChannelHandler handler) {
		pipeline().replace("processor", "processor", handler);
	}

	public void selectCompressionAlgorithm(String name) {
		CompressionAlgorithm selected = CompressionAlgorithms.fromName(name);
		if (selected.name().equals(compressionAlgorithm.name())) {
			return;
		}
		ChannelPipeline pipeline = pipeline();
		pipeline.replace("decompression", "decompression", new Decompression(256, selected));
		pipeline.replace("compression", "compression", new Compression(256, selected));
		compressionAlgorithm = selected;
	}

	public ChannelPipeline pipeline() {
		return channel.pipeline();
	}

	public CloudToken shard() {
		return cloudToken;
	}

	String connectionReport() {
		return connectionReport;
	}

	// Netty's close future usually succeeds even when a pipeline exception caused the close.
	public void recordCloseReason(String reason) {
		closeReason.compareAndSet(null, reason);
	}

	public void closeFromCloud(ClientboundDisconnect packet) {
		String reason = packet.reason();
		if (reason == null || reason.trim().isEmpty()) {
			reason = "no reason supplied";
		}
		reconnectDelayMillis = packet.reconnectDelayMillis();
		close("Cloud requested disconnect (" + reason + ")");
	}

	public void close(long reconnectDelayMillis) {
		this.reconnectDelayMillis = reconnectDelayMillis;
		close();
	}

	long reconnectDelayMillis() {
		return reconnectDelayMillis;
	}

	public void close() {
		close("Closed locally by Intave");
	}

	void closeAfterPendingWrites() {
		sendExecutor.execute(this::close);
	}

	private void close(String reason) {
		recordCloseReason(reason);
		clearPendingRequests();
		Channel current = channel;
		if (current != null) {
			current.close();
		}
	}

	public boolean canSend(Packet<Serverbound> packet) {
		return active() && protocol.packetAvailable(SERVERBOUND, packet.name());
	}

	public boolean canSend(Class<? extends Packet<Serverbound>> packetClass) {
		return active() && protocol.packetAvailable(SERVERBOUND, PacketRegistry.serverboundName(packetClass));
	}

	public synchronized void subscribeToStarted(Consumer<Void> consumer) {
		if (started) {
			consumer.accept(null);
		} else {
			startupSubscribers.add(consumer);
		}
	}

	public synchronized void markStarted() {
		started = true;
		sendExecutor.execute(this::flushPendingPackets);
		startupSubscribers.forEach(subscriber -> subscriber.accept(null));
		startupSubscribers.clear();
	}

	public boolean started() {
		return started;
	}

	public synchronized void subscribeToShutdown(Consumer<Session> consumer) {
		shutdownSubscribers.add(consumer);
	}

	public ProtocolSpecification protocol() {
		return protocol;
	}

	public PublicKey serverPublicKey() {
		return serverPublicKey;
	}

	public void setServerPublicKey(PublicKey serverPublicKey) {
		this.serverPublicKey = serverPublicKey;
	}

	public String encryptionAlgorithm() {
		return encryptionAlgorithm;
	}

	public void setEncryptionAlgorithm(String encryptionAlgorithm) {
		this.encryptionAlgorithm = encryptionAlgorithm;
	}

	public String encryptionScheme() {
		return encryptionScheme;
	}

	public void setEncryptionScheme(String encryptionScheme) {
		this.encryptionScheme = encryptionScheme;
	}

	public Key primaryKey() {
		return primaryKey;
	}

	public void setPrimaryKey(Key aesKey) {
		this.primaryKey = aesKey;
	}

	public byte[] verifyBytes() {
		return verifyBytes;
	}

	public void setVerifyBytes(byte[] verifyBytes) {
		this.verifyBytes = verifyBytes;
	}

	public synchronized @NotNull User userById(long playerId) {
		UUID userId = playerUUIDBy(playerId);
		return userId == null ? UserRepository.fallback() : UserRepository.userOf(userId);
	}

	public synchronized UUID playerUUIDBy(long playerId) {
		return playerIdToUser.get(playerId);
	}

	public synchronized void startPacketLog(long playerId, Player player, PacketLogging logging) {
		if (!started || !player.getUniqueId().equals(playerIdToUser.get(playerId)) || !player.isOnline()) {
			return;
		}
		PacketLogging.Recording recording = logging.startRemoteRecording(player);
		if (recording != null) {
			packetLogs.put(playerId, recording);
		}
	}

	public synchronized void stopPacketLog(long playerId) {
		PacketLogging.Recording recording = packetLogs.remove(playerId);
		if (recording == null) {
			if (playerIdToUser.containsKey(playerId)) {
				sendPacket(new ServerboundPacketLog(playerId, Collections.emptyList()));
			}
			return;
		}
		recording.close();
		// Seal before the next START, then expand the log off the game thread in send order.
		sendExecutor.execute(() -> sendPacketNow(new ServerboundPacketLog(playerId, recording.readLines())));
	}

	public synchronized long playerIdByUser(User user) {
		return playerIdByUser(user.id());
	}

	private long playerIdByUser(UUID userId) {
		return userToPlayerId.getOrDefault(userId, -1L);
	}

	public synchronized void setUserId(UUID userId, long playerId) {
		PacketLogging.Recording recording = packetLogs.get(playerId);
		if (recording != null && !recording.userId().equals(userId)) {
			packetLogs.remove(playerId);
			recording.close();
		}
		if (userToPlayerId.containsKey(userId)) {
			long previousPlayerId = userToPlayerId.get(userId);
			if (previousPlayerId != playerId) {
				playerIdToUser.remove(previousPlayerId);
				playerStoreCallbacks.row(previousPlayerId).clear();
			}
		}
		UUID previousUserId = playerIdToUser.get(playerId);
		if (previousUserId != null && !previousUserId.equals(userId)) {
			userToPlayerId.remove(previousUserId);
			playerStoreCallbacks.row(playerId).clear();
		}
		userToPlayerId.put(userId, playerId);
		playerIdToUser.put(playerId, userId);
		Deque<PendingPlayerLogin> logins = pendingLogins.get(userId);
		if (logins == null) {
			return;
		}
		PendingPlayerLogin login = logins.removeFirst();
		if (logins.isEmpty()) {
			pendingLogins.remove(userId);
		}
		if (!login.loggedOut) {
			sendMetadataUpdate(UserRepository.userOf(userId));
		}
		login.sendPending(playerId);
		if (login.loggedOut) {
			sendPacket(new ServerboundPlayerLogout(playerId));
			unmapPlayerId(userId);
			if (!logins.isEmpty()) {
				sendPacket(logins.getFirst().request);
			}
		}
	}

	public synchronized void removeUserId(User user) {
		cancelHistory(user.id());
		removeUserId(user.id());
	}

	private void cancelHistory(UUID playerId) {
		violationHistoryRequests.logout(playerId);
		playtimeRequests.logout(playerId);
	}

	private void removeUserId(UUID userId) {
		unmapPlayerId(userId);
		pendingLogins.remove(userId);
	}

	private void unmapPlayerId(UUID userId) {
		Long playerId = userToPlayerId.remove(userId);
		if (playerId != null) {
			playerIdToUser.remove(playerId.longValue());
			playerStoreCallbacks.row(playerId).clear();
		}
	}

	public synchronized boolean hasUserId(User user) {
		return hasUserId(user.id());
	}

	private boolean hasUserId(UUID userId) {
		return userToPlayerId.containsKey(userId);
	}

	public synchronized boolean awaitingPlayerId(Identity identity) {
		UUID userId = identity.id();
		return userId != null && pendingLogins.containsKey(userId);
	}

	public synchronized void clarifyUnknownPlayerId(User user, long id) {
		sendExecutor.execute(() -> sendPacketNow(playerLogin(user, id)));
		sendMetadataUpdate(user);
	}

	private void flushPendingPackets() {
		Channel currentChannel = channel;
		if (!started || currentChannel == null || !currentChannel.isActive()) {
			return;
		}
		Packet<Serverbound> pendingPacket;
		while ((pendingPacket = pendingOutgoing.poll()) != null) {
			writeToChannel(currentChannel, pendingPacket);
		}
	}

	private PendingPlayerLogin requestPlayerId(User user, UUID userId) {
		Deque<PendingPlayerLogin> logins = pendingLogins.get(userId);
		if (logins != null && !logins.getLast().loggedOut) {
			return logins.getLast();
		}
		// Replies identify only the UUID. Send a rejoin after the previous login's logout.
		PendingPlayerLogin login = new PendingPlayerLogin(playerLogin(user, -1L));
		if (logins == null) {
			sendPacket(login.request);
			logins = new ArrayDeque<>();
			pendingLogins.put(userId, logins);
		}
		logins.addLast(login);
		return login;
	}

	private void writeToChannel(Channel currentChannel, Packet<Serverbound> packet) {
		if (!packetSupported(packet)) {
			return;
		}
		currentChannel.writeAndFlush(packet).addListener(future -> {
			if (!future.isSuccess()) {
				Throwable cause = future.cause();
				boolean active = currentChannel.isActive();
				boolean writable = currentChannel.isWritable();
				// Count every failed write at its original reporting site, except failed reports themselves.
				if (cause != null && !(packet instanceof ServerboundExceptionReport)) {
					IntaveLogger.logger().collectException(cause, ExceptionContext.cloudWrite(active, writable));
				}
				if (!active && !writable && cause instanceof ClosedChannelException && currentChannel.eventLoop().inEventLoop()) {
					logClosedWrite(currentChannel.eventLoop(), packet, (ClosedChannelException) cause);
					return;
				}
				String message = "Failed to send serverbound packet '" + packet.name() + "' (version " + packet.version()
					+ ") to cloud; channel active=" + active + ", writable=" + writable
					+ ": " + describeFailure(cause);
				IntaveLogger.logger().localError(message, cause);
			}
		});
	}

	private void logClosedWrite(EventLoop loop, Packet<Serverbound> packet, ClosedChannelException failure) {
		Map<String, Integer> counts = closedWrites.computeIfAbsent(failure, ignored -> new LinkedHashMap<>());
		String type = packet.name() + " v" + packet.version();
		boolean first = counts.isEmpty();
		counts.merge(type, 1, Integer::sum);
		if (first) {
			try {
				loop.execute(() -> logClosedWrites(failure));
			} catch (RejectedExecutionException shuttingDown) {
				logClosedWrites(failure);
			}
		}
	}

	private void logClosedWrites(ClosedChannelException failure) {
		Map<String, Integer> counts = closedWrites.remove(failure);
		IntaveLogger.logger().localError("Cloud writes failed on a closed channel (active=false, writable=false) " + counts, failure);
	}

	private boolean packetSupported(Packet<Serverbound> packet) {
		return !protocol.packetIdsKnownFor(SERVERBOUND)
			|| protocol.packetAvailable(SERVERBOUND, packet.name());
	}

	private static Identity identityOf(User user) {
		if (!user.hasPlayer()) {
			throw new IllegalArgumentException("User does not have a player");
		}
		Player player = user.player();
		InetAddress address = null;
		if (IntavePlugin.singletonInstance().cloud().config().privacy().annotateINetAdds()) {
			address = player.getAddress().getAddress();
		}
		return new Identity(player.getUniqueId(), player.getName(), address);
	}

	private static ServerboundPlayerLogin playerLogin(User user, long requestedId) {
		return new ServerboundPlayerLogin(
			identityOf(user), requestedId, loginProtocolVersion(user),
			MinecraftVersion.current().toStringCompact()
		);
	}

	private static int loginProtocolVersion(User user) {
		try {
			return user.protocolVersion();
		} catch (IllegalStateException noBinding) {
			// Players already online at enable can have protocol metadata without a captured handshake.
			int protocol = user.meta().protocol().protocolVersion();
			if (protocol <= 0 || protocol == ProtocolVersions.VER_INVALID) {
				throw noBinding;
			}
			return protocol;
		}
	}

	private void notifyShutdownSubscribers() {
		clearPendingRequests();
		List<Consumer<Session>> subscribers;
		synchronized (this) {
			subscribers = new ArrayList<>(shutdownSubscribers);
			shutdownSubscribers.clear();
		}
		subscribers.forEach(subscriber -> subscriber.accept(this));
	}

	private synchronized void clearPendingRequests() {
		if (banCache != null) {
			banCache.disconnected(this);
			banCache = null;
		}
		packetLogs.values().forEach(PacketLogging.Recording::close);
		packetLogs.clear();
		pendingLogins.clear();
		pendingKickRequests.clear();
		violationHistoryRequests.disconnect();
		playtimeRequests.disconnect();
		incidentIdCallbacks.clear();
		playerStoreCallbacks.clear();
		banCallbacks.clear();
		banResults.clear();
	}

	private static final class PendingPlayerLogin {
		private final ServerboundPlayerLogin request;
		private final List<LongConsumer> packets = new ArrayList<>();
		private final List<LongConsumer> reports = new ArrayList<>();
		private boolean loggedOut;

		private PendingPlayerLogin(ServerboundPlayerLogin request) {
			this.request = request;
		}

		void enqueue(LongConsumer packet, boolean retainOnLogout) {
			if (loggedOut) {
				return;
			}
			packets.add(packet);
			if (retainOnLogout) {
				reports.add(packet);
			}
		}

		void logout() {
			loggedOut = true;
			packets.clear();
		}

		void sendPending(long playerId) {
			(loggedOut ? reports : packets).forEach(packet -> packet.accept(playerId));
		}
	}

	// Store replies carry only the player and key. Count expired reads to preserve reply order
	// without retaining their callbacks for the rest of the login.
	private static final class PlayerStoreCallbacks {
		private final Queue<PendingConsumer<JsonObject>> pending = new ArrayDeque<>();
		private int expiredReplies;

		void add(Consumer<JsonObject> callback) {
			pending.add(new PendingConsumer<>(callback));
		}

		void expire(long now) {
			while (!pending.isEmpty() && pending.element().expired(now)) {
				pending.remove();
				expiredReplies++;
			}
		}

		PendingConsumer<JsonObject> poll(long now) {
			expire(now);
			if (expiredReplies > 0) {
				expiredReplies--;
				return null;
			}
			return pending.remove();
		}

		boolean isEmpty() {
			return expiredReplies == 0 && pending.isEmpty();
		}
	}

	private static <T> void complete(
		Map<UUID, PendingConsumer<T>> callbacks, UUID requestId, T value
	) {
		if (requestId == null) {
			return;
		}
		PendingConsumer<T> pending = callbacks.remove(requestId);
		if (pending != null && !pending.expired(System.currentTimeMillis())) {
			BackgroundExecutors.execute(() -> pending.accept(value));
		}
	}

	public static String describeFailure(Throwable throwable) {
		if (throwable == null) {
			return "unknown failure";
		}
		StringBuilder description = new StringBuilder();
		Throwable current = throwable;
		int depth = 0;
		while (current != null && depth++ < 6) {
			if (description.length() > 0) {
				description.append(" caused by ");
			}
			description.append(current.getClass().getSimpleName());
			String message = current.getMessage();
			if (message != null && !message.trim().isEmpty()) {
				description.append(": ").append(message);
			}
			current = current.getCause();
		}
		return description.toString();
	}
}

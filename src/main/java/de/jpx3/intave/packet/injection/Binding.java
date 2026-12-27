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

package de.jpx3.intave.packet.injection;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.BundleDelimiterPacket;
import de.jpx3.intave.packet.contract.immutable.HandshakePacket;
import de.jpx3.intave.packet.contract.mutable.Mutable;
import de.jpx3.intave.packet.contract.mutable.MutableDisconnectPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.event.PacketSendPlan;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.reflect.PlayerChannel;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.registry.PacketTypeRegistry;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static de.jpx3.intave.packet.ConnectionState.*;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_4;

public final class Binding implements AutoCloseable {
	private static final String RECEIVE_HANDLER_NAME = "intave-decoder";
	private static final String SEND_HANDLER_NAME = "intave-encoder";
	// Handshake/status IDs and the login disconnect format are available before version negotiation.
	private static final int FALLBACK_PROTOCOL = 47;

	private User user;
	private final Channel channel;
	private final Receiver receiver;
	private final Sender sender;
	private final Registries registries = new Registries(this);
	private final AtomicBoolean closed = new AtomicBoolean();
	private volatile ConnectionState connectionState = HANDSHAKING;
	private PacketType pendingFramedLogin;
	private long incomingPacketCount;
	private final Map<PacketType, PacketCounter> packetCounters = new HashMap<>();
	private int playSession;
	private volatile int protocolVersion = -1;
	private int bundleDelimiterId = -1;
	private BundleDelimiterPacket bundleDelimiter;
	private boolean bundleOpen;
	private boolean awaitingConfigurationAck;
	private volatile boolean disconnecting;

	private Binding(Channel channel, HandlerPlacement receivePlacement, HandlerPlacement sendPlacement) {
		this.channel = channel;
		this.receiver = new Receiver(receivePlacement, this);
		this.sender = new Sender(sendPlacement, this);
	}

	public static Binding bind(Channel channel) {
		ChannelPipeline pipeline = channel.pipeline();
		HandlerPlacement receivePlacement = HandlerPlacement.beforeDecoder(RECEIVE_HANDLER_NAME, pipeline);
		HandlerPlacement sendPlacement = HandlerPlacement.beforeEncoder(SEND_HANDLER_NAME, pipeline);

		Binding binding = new Binding(channel, receivePlacement, sendPlacement);
		synchronized (channel) {
			if (pipeline.context(RECEIVE_HANDLER_NAME) != null || pipeline.context(SEND_HANDLER_NAME) != null) {
				throw new IllegalStateException("Client packet handlers are already installed on " + channel);
			}
			pipeline.addBefore(receivePlacement.initialAnchorName(), RECEIVE_HANDLER_NAME, binding.receiver);
			try {
				pipeline.addBefore(sendPlacement.initialAnchorName(), SEND_HANDLER_NAME, binding.sender);
			} catch (RuntimeException failure) {
				pipeline.remove(RECEIVE_HANDLER_NAME);
				throw failure;
			}
		}
		return binding;
	}

	public static Binding of(Channel channel) {
		ChannelHandlerContext context = channel.pipeline().context(SEND_HANDLER_NAME);
		if (context == null || !(context.handler() instanceof Sender)) {
			throw new IllegalStateException("Client packet handlers are not installed on " + channel);
		}
		return ((Sender) context.handler()).binding();
	}

	@Override
	public void close() {
		if (!this.closed.compareAndSet(false, true)) {
			return;
		}
		synchronized (this.channel) {
			removeIfOwned(this.channel.pipeline(), RECEIVE_HANDLER_NAME, this.receiver);
			removeIfOwned(this.channel.pipeline(), SEND_HANDLER_NAME, this.sender);
		}
	}

	private static void removeIfOwned(ChannelPipeline pipeline, String name, ChannelHandler handler) {
		ChannelHandlerContext context = pipeline.context(name);
		if (context != null && context.handler() == handler) {
			pipeline.remove(name);
		}
	}

	public ConnectionState connectionState() {
		return this.connectionState;
	}

	public int protocolVersion() {
		return protocolVersion;
	}

	public Registries registries() {
		return registries;
	}

	public boolean isActivePlayConnection() {
		return !disconnecting && !closed.get() && channel.isActive() && connectionState == PLAY;
	}

	boolean isDisconnecting() {
		return disconnecting;
	}

	public User tryGetUser() {
		if (this.user == null) {
			for (Player otherPlayer : Bukkit.getOnlinePlayers()) {
				Channel otherChannel = PlayerChannel.channelOf(otherPlayer);
				if (matchesChannel(otherChannel)) {
					User registered = UserRepository.userOf(otherPlayer);
					if (registered.hasPlayer() && registered.player() == otherPlayer) {
						this.user = registered;
					}
					break;
				}
			}
		}
		return this.user;
	}

	boolean matchesChannel(Channel otherChannel) {
		return otherChannel.pipeline().context(this.receiver) != null;
	}

	private void registerJoiningUser() {
		try {
			Player player = PlayerChannel.playerOf(channel);
			if (player != null) {
				user = UserRepository.registerJoiningUser(player);
			}
		} catch (RuntimeException | LinkageError failure) {
			// Forward the login so Bukkit's join handler can finish registration.
			logPacketFailure(CLIENTBOUND, "registering user for", failure);
		}
	}

	public EventLoop eventLoop() {
		return channel.eventLoop();
	}

	public void executeOnEventLoop(Runnable task) {
		EventLoop loop = eventLoop();
		if (loop.inEventLoop()) {
			task.run();
		} else {
			loop.execute(task);
		}
	}

	public ChannelFuture send(Packet packet) {
		Objects.requireNonNull(packet, "packet");
		return send(() -> packet, true);
	}

	public ChannelFuture sendSilently(Packet packet) {
		Objects.requireNonNull(packet, "packet");
		return sendSilently(() -> packet);
	}

	public ChannelFuture sendSilently(Supplier<Packet> packetFactory) {
		return send(packetFactory, false);
	}

	private ChannelFuture send(Supplier<Packet> packetFactory, boolean withEvent) {
		Objects.requireNonNull(packetFactory, "packetFactory");
		ChannelPromise promise = channel.newPromise();
		Runnable send = () -> {
			try {
				if (!isActivePlayConnection()) {
					promise.cancel(false);
					return;
				}
				if (!promise.setUncancellable()) {
					return;
				}
				Packet packet = packetFactory.get();
				if (!(packet.type() instanceof PacketType.Server)) {
					throw new IllegalArgumentException("Expected a clientbound play packet on a play connection");
				}
				writePacket(connectionState, protocolVersion, packet, promise, withEvent);
			} catch (RuntimeException | Error failure) {
				promise.tryFailure(failure);
			}
		};
		try {
			executeOnEventLoop(send);
		} catch (RuntimeException failure) {
			if (failure instanceof RejectedExecutionException && !isActivePlayConnection()) {
				promise.cancel(false);
			} else {
				promise.tryFailure(failure);
			}
		}
		return promise;
	}

	private void writePacket(ConnectionState state, int encodingProtocol, Packet packet, ChannelPromise promise, boolean withEvent) {
		ByteBuf encoded = encodePacket(state, encodingProtocol, packet);
		sender.send(channel.pipeline(), encoded, promise, withEvent, packet.type());
	}

	private ByteBuf encodePacket(ConnectionState state, int encodingProtocol, Packet packet) {
		ByteBuf encoded = channel.alloc().buffer();
		try {
			WirePackets.encodePacket(state, packet, encodingProtocol, encoded);
			return encoded;
		} catch (RuntimeException | Error failure) {
			encoded.release();
			throw failure;
		}
	}

	public void sendServerboundPacket(Packet packet) {
		sendServerboundPacket(packet, true);
	}

	public void sendServerboundPacketSilently(Packet packet) {
		sendServerboundPacket(packet, false);
	}

	private void sendServerboundPacket(Packet packet, boolean withEvent) {
		requireServerboundPlayPacket(packet);
		if (isActivePlayConnection()) {
			receiver.receive(channel.pipeline(), encodePacket(PLAY, protocolVersion, packet), withEvent);
		}
	}

	/** Captures the packet now for a one-time replay that bypasses receive subscriptions. */
	public Runnable replayTaskFor(Packet packet) {
		requireServerboundPlayPacket(packet);
		ByteBuf encoded = encodePacket(PLAY, protocolVersion, packet);
		byte[] snapshot;
		try {
			snapshot = new byte[encoded.readableBytes()];
			encoded.readBytes(snapshot);
		} finally {
			encoded.release();
		}
		int session = playSession;
		return new Runnable() {
			private boolean consumed;

			@Override
			public void run() {
				if (!eventLoop().inEventLoop()) {
					throw new IllegalStateException("Replay inbound packets on the connection's event loop");
				}
				if (consumed) {
					return;
				}
				consumed = true;
				if (session == playSession && isActivePlayConnection()) {
					receiver.receive(channel.pipeline(), Unpooled.wrappedBuffer(snapshot), false);
				}
			}
		};
	}

	private void requireServerboundPlayPacket(Packet packet) {
		if (!eventLoop().inEventLoop() || connectionState != PLAY) {
			throw new IllegalStateException("Serverbound packets require the PLAY connection's event loop");
		}
		if (!(packet.type() instanceof PacketType.Client)) {
			throw new IllegalArgumentException("Expected a serverbound packet, got " + packet.type());
		}
	}

	List<ByteBuf> onPacketReceive(ByteBuf message) {
		long packetNumber = nextIncomingPacketNumber();
		try {
			if (connectionState == LOGIN && consumeLoginFrame(message, PacketType.Client.LOGIN_ACK)) {
				transitionTo(nextStateAfterReceiving(PacketType.Client.LOGIN_ACK));
				return Collections.singletonList(message);
			}
			int packetId = connectionState == HANDSHAKING ? observedPacketId(message) : readPacketId(SERVERBOUND, message);
			PacketType.Client type = PacketTypeRegistries.serverbound().typeOf(connectionState, packetId, trafficProtocol(connectionState));
			recordPacket(type, message.readableBytes());
			if (type == PacketType.Client.OPTIONS_APPLIED && channel.pipeline().context("via-decoder") != null) {
				pendingFramedLogin = PacketType.Client.LOGIN_ACK;
			}
			if (this.connectionState == HANDSHAKING) {
				// The binding itself consumes the handshake to negotiate the protocol and connection state.
				HandshakePacket handshake;
				try {
					handshake = WirePackets.createPacket(SERVERBOUND, HANDSHAKING, message);
				} catch (RuntimeException failure) {
					logPacketFailure(SERVERBOUND, "decoding handshake", failure);
					disconnectAfterDecodeFailure(SERVERBOUND, "Handshake");
					return Collections.emptyList();
				}
				if (handshake == null) {
					return Collections.singletonList(message);
				}
				int advertisedProtocol = handshake.protocolVersion();
				ConnectionState nextState = handshake.nextConnectionState();
				// Status probes can advertise -1 and never enter play.
				if (nextState != ConnectionState.STATUS) {
					if (!supports(advertisedProtocol)) {
						disconnect(nextState, FALLBACK_PROTOCOL,
							"Your client uses Minecraft protocol " + advertisedProtocol + ", which this version of Intave does not support."
								+ "\nSelect the server's Minecraft version in your launcher and reconnect, or ask server staff to update Intave.");
						return Collections.emptyList();
					}
					this.bundleDelimiterId = PacketTypeRegistries.clientbound().idOf(PLAY, PacketType.Server.BUNDLE_DELIMITER, advertisedProtocol);
					this.bundleDelimiter = bundleDelimiterId >= 0
						? WirePackets.createPlayPacket(PacketType.Server.BUNDLE_DELIMITER, advertisedProtocol)
						: null;
				}
				this.protocolVersion = advertisedProtocol;
				transitionTo(nextState);
				return Collections.singletonList(message);
			}

			if (isUnsolicitedConfigurationAck(type)) {
				return Collections.singletonList(message);
			}

			Packet packet = PacketEventBus.hasListeners(type) ? decodePacket(SERVERBOUND, message) : null;
			ByteBuf forwarded = message;
			if (packet != null) {
				PacketReceiveEvent event = new PacketReceiveEvent(tryGetUser(), packet, false, packetNumber);
				PacketEventBus.dispatch(event);
				if (event.isCancelled()) {
					return Collections.emptyList();
				}
				if (event.dirty()) {
					forwarded = encodePacket(this.connectionState, this.protocolVersion, event.packet());
				}
			}
			transitionTo(nextStateAfterReceiving(type));
			return Collections.singletonList(forwarded);
		} catch (RuntimeException | Error failure) {
			logPacketFailure(SERVERBOUND, "processing", failure);
			throw failure;
		}
	}

	long nextIncomingPacketNumber() {
		return ++incomingPacketCount;
	}

	List<ByteBuf> onPacketSend(ByteBuf message) {
		ConnectionState state = connectionState;
		try {
			if (state == LOGIN && consumeLoginFrame(message, PacketType.Server.SUCCESS)) {
				transitionTo(nextStateAfterSentPacket(PacketType.Server.SUCCESS));
				if (connectionState == LOGIN) {
					pendingFramedLogin = PacketType.Client.LOGIN_ACK;
				}
				return Collections.singletonList(message);
			}
			List<ByteBuf> outgoing = processPacketSend(message);
			try {
				registries.onPacketSend(outgoing);
			} catch (RuntimeException | Error failure) {
				String detail = outgoing.size() == 1 ? describeFailedPacket(CLIENTBOUND, outgoing.get(0)) : "Configuration registry data";
				disconnectAfterDecodeFailure(CLIENTBOUND, detail);
				for (ByteBuf packet : outgoing) {
					if (packet != message) {
						packet.release();
					}
				}
				throw failure;
			}
			for (ByteBuf packet : outgoing) {
				recordClientboundFrame(state, packet);
			}
			return outgoing;
		} catch (RuntimeException | Error failure) {
			logPacketFailure(CLIENTBOUND, "processing", failure);
			throw failure;
		}
	}

	private List<ByteBuf> processPacketSend(ByteBuf message) {
		int packetId = readPacketId(CLIENTBOUND, message);
		PacketType.Server type = PacketTypeRegistries.clientbound().typeOf(connectionState, packetId, trafficProtocol(connectionState));
		if (connectionState == LOGIN && type == PacketType.Server.SET_COMPRESSION && protocolVersion < VER_26_4
			&& channel.pipeline().context("via-encoder") != null) {
			pendingFramedLogin = PacketType.Server.SUCCESS;
		}
		Packet packet = PacketEventBus.hasListeners(type) ? decodePacket(CLIENTBOUND, message) : null;
		ConnectionState nextState = nextStateAfterSentPacket(type);
		try {
			if (user == null && connectionState == PLAY && type == PacketType.Server.LOGIN) {
				registerJoiningUser();
			}

			if (packet != null) {
				PacketSendEvent sendEvent = new PacketSendEvent(tryGetUser(), packet);
				PacketSendPlan plan = PacketEventBus.dispatchSendPlan(sendEvent);
				BundleDelimiterPacket delimiterPacket = connectionState == PLAY ? bundleDelimiter : null;
				List<Packet> outgoingPackets = plan.outgoingPackets(delimiterPacket, bundleOpen);
				// Dispatch already omits cancelled packets while preserving queued packets.
				if (outgoingPackets.isEmpty()) {
					return Collections.emptyList();
				}
				boolean originalUnchanged = packet instanceof Mutable && !((Mutable) packet).couldHaveBeenMutated();
				if (originalUnchanged && outgoingPackets.size() == 1 && outgoingPackets.get(0) == packet) {
					return Collections.singletonList(message);
				}
				List<ByteBuf> newMessages = new ArrayList<>(outgoingPackets.size());
				try {
					for (Packet outgoingPacket : outgoingPackets) {
						if (originalUnchanged && outgoingPacket == packet) {
							newMessages.add(message.duplicate().retain());
							continue;
						}
						ByteBuf newMessage = channel.alloc().buffer();
						newMessages.add(newMessage);
						WirePackets.encodePacket(this.connectionState, outgoingPacket, this.protocolVersion, newMessage);
					}
				} catch (RuntimeException | Error failure) {
					for (ByteBuf newMessage : newMessages) {
						newMessage.release();
					}
					throw failure;
				}
				return newMessages;
			}
			return Collections.singletonList(message);
		} finally {
			transitionTo(nextState);
		}
	}

	// Inspect only the expected login frame. Via still needs the original envelope.
	private boolean consumeLoginFrame(ByteBuf frame, PacketType expected) {
		if (pendingFramedLogin != expected) {
			return false;
		}
		pendingFramedLogin = null;
		boolean ack = expected == PacketType.Client.LOGIN_ACK;
		if (!hasLoginEnvelope(ack)) {
			return false;
		}
		byte[] packet;
		try {
			// A login acknowledgement consists solely of its one-byte ID.
			packet = CompressionRescue.packetBytes(frame, ack ? 1 : CompressionRescue.MAX_PACKET_BYTES);
		} catch (RuntimeException invalidEnvelope) {
			return false;
		}
		PacketTypeRegistry<?> registry = ack ? PacketTypeRegistries.serverbound() : PacketTypeRegistries.clientbound();
		if (registry.typeOf(LOGIN, packet[0] & 0xFF, protocolVersion) != expected) {
			return false;
		}
		recordPacket(expected, packet.length);
		return true;
	}

	private boolean hasLoginEnvelope(boolean acknowledgement) {
		ChannelPipeline pipeline = channel.pipeline();
		if (acknowledgement && protocolVersion >= VER_26_4) {
			// Legacy servers install decompression after Via. Via moves it on the first
			// read, so our receiver still sees the envelope on that acknowledgement.
			List<String> names = pipeline.names();
			int via = names.indexOf("via-decoder");
			return via >= 0 && via < names.indexOf("decompress");
		}
		// Via can frame login success (and older clients' ACKs) before the server installs compression.
		return pipeline.context(acknowledgement ? "decompress" : "compress") == null;
	}

	boolean isBundleDelimiter(ByteBuf packet) {
		// A delimiter consists solely of its VarInt ID.
		if (connectionState != PLAY || bundleDelimiterId < 0) {
			return false;
		}
		int size = packet.readableBytes();
		if (size == 1) {
			return packet.getUnsignedByte(packet.readerIndex()) == bundleDelimiterId;
		}
		if (size > 5 || packet.getByte(packet.readerIndex()) >= 0 || packet.getByte(packet.writerIndex() - 1) < 0) {
			return false;
		}
		ByteBuf header = packet.duplicate();
		return ByteBufStreamCodecs.VARINT.decode(header) == bundleDelimiterId && !header.isReadable();
	}

	void onBundleDelimiterWrite() {
		bundleOpen = !bundleOpen;
	}

	private void transitionTo(ConnectionState nextState) {
		if (connectionState == nextState) {
			return;
		}
		if (connectionState == PLAY) {
			playSession++;
			bundleOpen = false;
			awaitingConfigurationAck = false;
		}
		registries.onStateChange(connectionState, nextState);
		connectionState = nextState;
	}

	private boolean isUnsolicitedConfigurationAck(PacketType.Client type) {
		return connectionState == PLAY && type == PacketType.Client.CONFIGURATION_ACK && !awaitingConfigurationAck;
	}

	private ConnectionState nextStateAfterReceiving(PacketType.Client type) {
		switch (this.connectionState) {
			case LOGIN:
				if (type == PacketType.Client.LOGIN_ACK) {
					return ConnectionState.CONFIGURATION;
				}
				break;
			case PLAY:
				if (type == PacketType.Client.CONFIGURATION_ACK && awaitingConfigurationAck) {
					return ConnectionState.CONFIGURATION;
				}
				break;
			case CONFIGURATION:
				if (type == PacketType.Client.FINISH_CONFIGURATION) {
					return PLAY;
				}
				break;
			default:
				break;
		}
		return this.connectionState;
	}

	private ConnectionState nextStateAfterSentPacket(PacketType.Server type) {
		if (this.connectionState != LOGIN || type != PacketType.Server.SUCCESS) {
			return this.connectionState;
		}
		return PacketTypeRegistries.serverbound().idOf(
			LOGIN,
			PacketType.Client.LOGIN_ACK,
			this.protocolVersion
		) < 0 ? PLAY : LOGIN;
	}

	private static boolean supports(int protocolVersion) {
		return PacketTypeRegistries.serverbound().supportedProtocolVersions().contains(protocolVersion);
	}

	private int trafficProtocol(ConnectionState state) {
		return state == HANDSHAKING || state == ConnectionState.STATUS ? FALLBACK_PROTOCOL : protocolVersion;
	}

	/** Live totals for observed packet types. Read on this connection's event loop. */
	public Collection<PacketCounter> packetCounters() {
		return Collections.unmodifiableCollection(packetCounters.values());
	}

	void recordClientboundFrame(ConnectionState state, ByteBuf packet) {
		int id = observedPacketId(packet);
		PacketType.Server type = PacketTypeRegistries.clientbound().typeOf(state, id, trafficProtocol(state));
		if (state == PLAY && type == PacketType.Server.START_CONFIGURATION) {
			awaitingConfigurationAck = true;
		}
		// Via may send APPLY_OPTIONS and framed SUCCESS together while the sender is being repositioned.
		if (state == LOGIN && protocolVersion >= VER_26_4 && channel.pipeline().context("via-compression-options") != null) {
			if (type == PacketType.Server.APPLY_OPTIONS) {
				pendingFramedLogin = PacketType.Server.SUCCESS;
			} else if (consumeLoginFrame(packet, PacketType.Server.SUCCESS)) {
				return;
			}
		}
		recordPacket(type, packet.readableBytes());
	}

	void recordPacket(PacketType type, int bytes) {
		if (type != null) packetCounters.computeIfAbsent(type, PacketCounter::new).record(bytes);
	}

	private Packet decodePacket(PacketDirection direction, ByteBuf message) {
		try {
			return WirePackets.decodePacket(direction, connectionState, protocolVersion, message);
		} catch (RuntimeException | Error failure) {
			disconnectAfterDecodeFailure(direction, describeFailedPacket(direction, message));
			throw failure;
		}
	}

	private int readPacketId(PacketDirection direction, ByteBuf message) {
		try {
			return packetIdFromHeader(message);
		} catch (RuntimeException failure) {
			disconnectAfterDecodeFailure(direction, "Unreadable packet ID");
			throw failure;
		}
	}

	private static int observedPacketId(ByteBuf packet) {
		try {
			return packetIdFromHeader(packet);
		} catch (RuntimeException malformedHeader) {
			return -1;
		}
	}

	private static int packetIdFromHeader(ByteBuf message) {
		if (message.isReadable()) {
			int first = message.getByte(message.readerIndex());
			if (first >= 0) return first;
		}
		return ByteBufStreamCodecs.VARINT.decode(message.duplicate());
	}

	private String describeFailedPacket(PacketDirection direction, ByteBuf message) {
		String description = "Unreadable packet ID";
		try {
			int id = packetIdFromHeader(message);
			description = "Packet ID " + id;
			PacketTypeRegistry<?> registry = direction == SERVERBOUND ? PacketTypeRegistries.serverbound() : PacketTypeRegistries.clientbound();
			PacketType type = registry.typeOf(connectionState, id, protocolVersion);
			if (type != null) {
				description = type.registryName() + " (ID " + id + ")";
			}
		} catch (RuntimeException ignored) {
			// A malformed header or unavailable registry must still allow the disconnect.
		}
		return description;
	}

	void disconnectAfterDecodeFailure(PacketDirection direction, String packetDescription) {
		String summary = direction == SERVERBOUND
			? "The server could not read a packet from your Minecraft client."
			: "The server could not process an outgoing packet.";
		disconnect(connectionState, protocolVersion, summary + "\n" + packetDescription + " | Phase " + connectionState + " | Protocol " + protocolVersion
			+ "\nPlease reconnect. If this happens again, share this message with server staff.");
	}

	private void disconnect(ConnectionState state, int encodingProtocol, String reason) {
		if (disconnecting) {
			return;
		}
		disconnecting = true;
		if (!channel.isActive() || state == HANDSHAKING || state == ConnectionState.STATUS) {
			channel.close();
			return;
		}
		try {
			channel.config().setAutoRead(false);
			MutableDisconnectPacket disconnect = WirePackets.createPacket(state, PacketType.Server.DISCONNECT, encodingProtocol);
			disconnect.setReasonText(reason);
			if (bundleOpen) {
				// The client buffers packets until the closing delimiter arrives.
				writePacket(state, encodingProtocol, bundleDelimiter, channel.newPromise(), false);
			}
			ChannelPromise sent = channel.newPromise();
			writePacket(state, encodingProtocol, disconnect, sent, false);
			sent.addListener(ChannelFutureListener.CLOSE);
			if (!sent.isDone()) {
				ScheduledFuture<?> timeout = eventLoop().schedule((Runnable) channel::close, 5, TimeUnit.SECONDS);
				channel.closeFuture().addListener(ignored -> timeout.cancel(false));
			}
		} catch (RuntimeException | Error failure) {
			channel.close();
			logPacketFailure(CLIENTBOUND, "sending disconnect", failure);
		}
	}

	void logPacketFailure(PacketDirection direction, String operation, Throwable failure) {
		String message = "Exception while " + operation + " " + direction + " packet"
			+ " (state=" + this.connectionState + ", protocol=" + this.protocolVersion
			+ ", channel=" + this.channel + ")";
		IntaveLogger.report(message, failure);
	}
}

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

package de.jpx3.intave.packet.wire;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.registry.PacketTypeRegistry;
import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public final class WirePackets {
	private final PacketDirection direction;
	private final PacketTypeRegistry<?> registry;
	private static final WirePackets SERVERBOUND = new WirePackets(PacketDirection.SERVERBOUND, PacketTypeRegistries.serverbound());
	private static final WirePackets CLIENTBOUND = new WirePackets(PacketDirection.CLIENTBOUND, PacketTypeRegistries.clientbound());
	private static final Map<PacketType.Client, List<Class<?>>> CLIENT_PACKETS;
	private static final Map<PacketType.Server, List<Class<?>>> SERVER_PACKETS;
	private static final Set<String> WARNED_LEFTOVER_PACKETS = ConcurrentHashMap.newKeySet();
	static volatile @Nullable Consumer<String> leftoverWarningSink;
	private final Int2ObjectMap<Map<ConnectionState, WirePacketDefinition<?>[]>> packets = new Int2ObjectOpenHashMap<>();

	static {
		for (Class<? extends Packet> packetClass : WirePacketCatalog.packetClasses()) {
			WirePacketDefinition<?> definition = WirePacketDefinition.from(packetClass);
			Packet prototype = definition.createEmpty();
			wirePacketsOf(prototype.type().direction()).registerPacket(definition, prototype);
		}
		CLIENT_PACKETS = SERVERBOUND.registeredPackets(PacketType.Client.class);
		SERVER_PACKETS = CLIENTBOUND.registeredPackets(PacketType.Server.class);
	}

	private WirePackets(PacketDirection direction, PacketTypeRegistry<?> registry) {
		this.direction = direction;
		this.registry = registry;
		for (int protocolVersion : registry.supportedProtocolVersions()) {
			packets.put(protocolVersion, new EnumMap<>(ConnectionState.class));
		}
	}

	static void resetLeftoverWarningsForTest() {
		WARNED_LEFTOVER_PACKETS.clear();
	}

	public static <T extends Packet> T createPlayPacket(PacketType type, int protocolVersion) {
		return wirePacketsOf(type.direction()).createPlayPacket0(type, protocolVersion);
	}

	public static <T extends Packet> T createPlayPacket(PacketDirection direction, PacketType packetType, int protocolVersion) {
		return wirePacketsOf(direction).createPlayPacket0(packetType, protocolVersion);
	}

	public static <T extends Packet> T createLoginPacket(PacketType type, int protocolVersion) {
		return wirePacketsOf(type.direction()).createLoginPacket0(type, protocolVersion);
	}

	public static <T extends Packet> T createLoginPacket(PacketDirection direction, PacketType type, int protocolVersion) {
		return wirePacketsOf(direction).createLoginPacket0(type, protocolVersion);
	}

	public static <T extends Packet> T createStatusPacket(PacketType type, int protocolVersion) {
		PacketDirection direction = type.direction();
		return wirePacketsOf(direction).createStatusPacket0(type, protocolVersion);
	}

	public static <T extends Packet> T createStatusPacket(PacketDirection direction, PacketType type, int protocolVersion) {
		return wirePacketsOf(direction).createStatusPacket0(type, protocolVersion);
	}

	public static <T extends Packet> T createPacket(ConnectionState state, PacketType type, int protocolVersion) {
		PacketDirection direction = type.direction();
		return wirePacketsOf(direction).createPacket0(state, type, protocolVersion);
	}

	public static <T extends Packet> T createPacket(PacketDirection direction, ConnectionState state, PacketType packetType, int protocolVersion) {
		return wirePacketsOf(direction).createPacket0(state, packetType, protocolVersion);
	}

	public static <T extends Packet> T createServerboundPacket(ConnectionState state, int packetId, int protocolVersion) {
		return SERVERBOUND.createPacket0(state, packetId, protocolVersion);
	}

	public static <T extends Packet> T createPacket(PacketDirection direction, ConnectionState state, int packetId, int protocolVersion) {
		return wirePacketsOf(direction).createPacket0(state, packetId, protocolVersion);
	}

	public static <T extends Packet> @Nullable T createPacket(PacketDirection direction, ConnectionState state, ByteBuf packet) {
		return wirePacketsOf(direction).createPacket0(state, packet);
	}

	public static <T extends Packet> @Nullable T decodeServerboundPacket(ConnectionState state, int protocolVersion, ByteBuf packet) {
		return SERVERBOUND.decodePacket0(state, protocolVersion, packet);
	}

	public static <T extends Packet> @Nullable T decodePacket(PacketDirection direction, ConnectionState state, int protocolVersion, ByteBuf packet) {
		return wirePacketsOf(direction).decodePacket0(state, protocolVersion, packet);
	}

	public static void encodePacket(ConnectionState state, Packet packet, int protocolVersion, ByteBuf output) {
		PacketType type = packet.type();
		WirePackets packets = wirePacketsOf(type.direction());
		int id = packets.registry.idOf(state, type, protocolVersion);
		WirePacketDefinition<?> definition = packets.find(state, id, protocolVersion);
		int start = output.writerIndex();
		try {
			ByteBufStreamCodecs.VARINT.encode(output, id);
			definition.encode(output, packet);
		} catch (RuntimeException failure) {
			output.writerIndex(start);
			throw failure;
		}
	}

	public static boolean packetIdKnown(PacketDirection direction, ConnectionState state, int packetId, int protocolVersion) {
		return wirePacketsOf(direction).packetIdKnown0(state, packetId, protocolVersion);
	}

	public static Map<PacketType.Client, List<Class<?>>> registeredClientPackets() {
		return CLIENT_PACKETS;
	}

	public static Map<PacketType.Server, List<Class<?>>> registeredServerPackets() {
		return SERVER_PACKETS;
	}

	private void registerPacket(WirePacketDefinition<?> definition, Packet prototype) {
		PacketType type = prototype.type();
		for (int protocolVersion : registry.supportedProtocolVersions()) {
			if (!prototype.appliesTo(protocolVersion)) {
				continue;
			}
			for (ConnectionState state : ConnectionState.values()) {
				if (prototype.appliesTo(state)) {
					int id = registry.idOf(state, type, protocolVersion);
					if (id >= 0) {
						register(protocolVersion, state, type, id, definition);
					}
				}
			}
		}
	}

	private void register(int protocolVersion, ConnectionState state, PacketType type, int packetId, WirePacketDefinition<?> definition) {
		Map<ConnectionState, WirePacketDefinition<?>[]> states = packets.get(protocolVersion);
		WirePacketDefinition<?>[] registrations = states.get(state);
		if (registrations == null) {
			registrations = new WirePacketDefinition<?>[packetId + 1];
			states.put(state, registrations);
		} else if (packetId >= registrations.length) {
			registrations = Arrays.copyOf(registrations, packetId + 1);
			states.put(state, registrations);
		}
		if (registrations[packetId] != null) {
			throw new IllegalStateException("Duplicate wire packet " + type + " in state " + state + " for protocol version " + protocolVersion);
		}
		registrations[packetId] = definition;
	}

	private static WirePackets wirePacketsOf(PacketDirection direction) {
		return Objects.requireNonNull(direction, "direction") == PacketDirection.SERVERBOUND ? SERVERBOUND : CLIENTBOUND;
	}

	private <T extends Packet> T createPlayPacket0(PacketType type, int protocolVersion) {
		return createPacket0(ConnectionState.PLAY, type, protocolVersion);
	}

	private <T extends Packet> T createLoginPacket0(PacketType type, int protocolVersion) {
		return createPacket0(ConnectionState.LOGIN, type, protocolVersion);
	}

	private <T extends Packet> T createStatusPacket0(PacketType type, int protocolVersion) {
		return createPacket0(ConnectionState.STATUS, type, protocolVersion);
	}

	private <T extends Packet> T createPacket0(ConnectionState state, PacketType type, int protocolVersion) {
		int packetId = registry.idOf(state, type, protocolVersion);
		if (packetId < 0) {
			throw new IllegalArgumentException("No packet with type " + type + " found in state " + state + " for protocol version " + protocolVersion);
		}
		return createPacket0(state, packetId, protocolVersion);
	}

	private <T extends Packet> T createPacket0(ConnectionState state, int packetId, int protocolVersion) {
		//noinspection unchecked
		return (T) find(state, packetId, protocolVersion).createEmpty();
	}

	@SuppressWarnings("unchecked")
	private <T extends Packet> @Nullable T createPacket0(ConnectionState state, ByteBuf packet) {
		ByteBuf input = packet.duplicate();
		int packetId = ByteBufStreamCodecs.VARINT.decode(input);
		WirePacketDefinition<?> packetType = findVersionIndependentPacketType(state, packetId);
		if (packetType == null) {
			return null;
		}
		int payloadBytes = input.readableBytes();
		Packet decoded = packetType.decode(input);
		warnIfLeftoverBytes(state, -1, packetId, packetType, decoded, payloadBytes, input.readableBytes());
		return (T) decoded;
	}

	@SuppressWarnings("unchecked")
	private <T extends Packet> @Nullable T decodePacket0(ConnectionState state, int protocolVersion, ByteBuf packet) {
		ByteBuf input = packet.duplicate();
		int packetId = ByteBufStreamCodecs.VARINT.decode(input);
		if (!packetIdKnown0(state, packetId, protocolVersion)) {
			return null;
		}
		return (T) decodePayload(state, packetId, protocolVersion, input);
	}

	private Packet decodePayload(ConnectionState state, int packetId, int protocolVersion, ByteBuf payload) {
		WirePacketDefinition<?> definition = find(state, packetId, protocolVersion);
		int payloadBytes = payload.readableBytes();
		Packet decoded = definition.decode(payload);
		warnIfLeftoverBytes(state, protocolVersion, packetId, definition, decoded, payloadBytes, payload.readableBytes());
		return decoded;
	}

	private void warnIfLeftoverBytes(
		ConnectionState state,
		int protocolVersion,
		int packetId,
		WirePacketDefinition<?> definition,
		Packet decoded,
		int payloadBytes,
		int leftoverBytes
	) {
		if (leftoverBytes <= 0) {
			return;
		}
		String key = direction + ":" + state + ":" + protocolVersion + ":" + definition.packetClass().getName();
		if (!WARNED_LEFTOVER_PACKETS.add(key)) {
			return;
		}
		String name = decoded.type() != null ? decoded.type().registryName() : definition.packetClass().getSimpleName();
		String message = "Decoded " + direction + " packet " + name
			+ " (" + definition.packetClass().getName()
			+ ", id=" + packetId + ", state=" + state + ", protocol=" + protocolVersion
			+ ") with " + leftoverBytes + " leftover byte(s) out of " + payloadBytes + " payload byte(s)";
		Consumer<String> sink = leftoverWarningSink;
		if (sink != null) {
			sink.accept(message);
			return;
		}
		IntaveLogger logger = IntaveLogger.logger();
		if (logger != null) {
			logger.warn(message);
		} else {
			System.err.println("[Intave] " + message);
		}
	}

	private boolean packetIdKnown0(ConnectionState state, int packetId, int protocolVersion) {
		Map<ConnectionState, WirePacketDefinition<?>[]> states = packets.get(protocolVersion);
		if (states == null) {
			return false;
		}
		WirePacketDefinition<?>[] registrations = states.get(state);
		return registrations != null && packetId >= 0 && packetId < registrations.length && registrations[packetId] != null;
	}

	private WirePacketDefinition<?> find(ConnectionState state, int packetId, int protocolVersion) {
		Objects.requireNonNull(state, "state");
		Map<ConnectionState, WirePacketDefinition<?>[]> states = packets.get(protocolVersion);
		if (states == null) {
			throw new IllegalArgumentException("Unsupported packet protocol version " + protocolVersion);
		}
		WirePacketDefinition<?>[] registrations = states.get(state);
		if (registrations != null && packetId >= 0 && packetId < registrations.length && registrations[packetId] != null) {
			return registrations[packetId];
		}
		throw new IllegalArgumentException("No wire packet with ID " + packetId + " found in state " + state + " for protocol version " + protocolVersion);
	}

	private @Nullable WirePacketDefinition<?> findVersionIndependentPacketType(ConnectionState state, int packetId) {
		WirePacketDefinition<?> packetType = null;
		for (Map<ConnectionState, WirePacketDefinition<?>[]> states : packets.values()) {
			WirePacketDefinition<?>[] registrations = states.get(state);
			if (registrations == null || packetId < 0 || packetId >= registrations.length) {
				return null;
			}
			WirePacketDefinition<?> candidate = registrations[packetId];
			if (candidate == null) {
				return null;
			}
			if (packetType == null) {
				packetType = candidate;
			} else if (packetType != candidate) {
				return null;
			}
		}
		return packetType;
	}

	private <T extends Enum<T> & PacketType> Map<T, List<Class<?>>> registeredPackets(Class<T> packetTypeClass) {
		Map<T, List<Class<?>>> registered = new EnumMap<>(packetTypeClass);
		for (int protocolVersion : registry.supportedProtocolVersions()) {
			for (Map.Entry<ConnectionState, WirePacketDefinition<?>[]> state : packets.get(protocolVersion).entrySet()) {
				WirePacketDefinition<?>[] definitions = state.getValue();
				for (int packetId = 0; packetId < definitions.length; packetId++) {
					WirePacketDefinition<?> definition = definitions[packetId];
					if (definition == null) {
						continue;
					}
					T packetType = packetTypeClass.cast(registry.typeOf(state.getKey(), packetId, protocolVersion));
					List<Class<?>> classes = registered.computeIfAbsent(packetType, ignored -> new ArrayList<>());
					if (!classes.contains(definition.packetClass())) {
						classes.add(definition.packetClass());
					}
				}
			}
		}
		registered.replaceAll((packetType, classes) -> Collections.unmodifiableList(classes));
		return Collections.unmodifiableMap(registered);
	}
}

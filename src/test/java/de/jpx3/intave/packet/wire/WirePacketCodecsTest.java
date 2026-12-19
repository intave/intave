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

import com.google.common.reflect.TypeToken;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.contract.mutable.Mutable;
import de.jpx3.intave.packet.contract.mutable.MutableClientCommandPacket;
import de.jpx3.intave.packet.contract.mutable.MutableTabCompleteResponsePacket;
import de.jpx3.intave.packet.wire.entity.EntityPositionSyncWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityPositionWirePacket;
import de.jpx3.intave.packet.wire.player.PlayerGroundWirePacket;
import de.jpx3.intave.packet.wire.player.PlayerPositionRotationWirePacket;
import de.jpx3.intave.packet.wire.player.PlayerPositionWirePacket;
import de.jpx3.intave.packet.wire.player.PlayerRotationWirePacket;
import de.jpx3.intave.packet.wire.vehicle.VehicleMoveWirePacket;
import de.jpx3.intave.packet.wire.world.WorldBorderInitializeWirePacket;
import de.jpx3.intave.packet.wire.world.WorldBorderSetCenterWirePacket;
import de.jpx3.intave.packet.wire.world.WorldBorderSetSizeWirePacket;
import de.jpx3.intave.registry.PacketTypeRegistry;
import de.jpx3.intave.share.ClientCommand;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.*;
import java.util.stream.Collectors;

import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.*;
import static de.jpx3.intave.share.ClientCommand.*;
import static org.junit.jupiter.api.Assertions.*;

final class WirePacketCodecsTest {
	@Test
	void eachPacketContractIdentifiesOnePacketType() {
		Map<Class<?>, PacketType> typeByContract = new HashMap<>();
		for (Class<? extends Packet> implementation : WirePacketCatalog.packetClasses()) {
			PacketType type = WirePacketDefinition.from(implementation).createEmpty().type();
			for (Class<?> contract : TypeToken.of(implementation).getTypes().interfaces().rawTypes()) {
				if (contract == Packet.class || !contract.getName().startsWith("de.jpx3.intave.packet.contract.")) continue;
				boolean definesPacket = Packet.class.isAssignableFrom(contract);
				assertEquals(definesPacket, contract.getSimpleName().endsWith("Packet"), contract::getName);
				if (definesPacket) {
					assertSame(typeByContract.computeIfAbsent(contract, ignored -> type), type, contract::getName);
				}
			}
		}
	}

	@Test
	void everyRegistrationMatchesItsDirectionStateTypeAndProtocol() {
		for (PacketDirection direction : PacketDirection.values()) {
			PacketTypeRegistry<?> registry = registry(direction);
			for (int protocol : registry.supportedProtocolVersions()) {
				for (ConnectionState state : ConnectionState.values()) {
					for (Map.Entry<? extends PacketType, Integer> entry :
							registry.packetIds(state, protocol).entrySet()) {
						if (!WirePackets.packetIdKnown(
								direction, state, entry.getValue(), protocol)) continue;
						Packet packet =
								WirePackets.createPacket(
										direction, state, entry.getValue(), protocol);
						assertTrue(
								packet.getClass().getPackage().getName()
										.startsWith("de.jpx3.intave.packet.wire."));
						assertSame(entry.getKey(), packet.type());
						assertTrue(packet.appliesTo(state));
						assertTrue(packet.appliesTo(protocol));
						if (packet instanceof Mutable) {
							assertFalse(((Mutable) packet).couldHaveBeenMutated(), "Matching must not expose mutable packet fields");
						}
					}
				}
			}
		}
	}

	@Test
	void protocol779CoversEveryTrackedPacketFrom778() {
		for (PacketDirection direction : PacketDirection.values()) {
			PacketTypeRegistry<?> registry = registry(direction);
			for (ConnectionState state : ConnectionState.values()) {
				assertEquals(registry.packetIds(state, 778), registry.packetIds(state, 779));
				registry.packetIds(state, 778).forEach((type, id) -> {
					if (WirePackets.packetIdKnown(direction, state, id, 778)) {
						assertTrue(WirePackets.packetIdKnown(direction, state, id, 779), type::registryName);
					}
				});
			}
		}
	}

	@Test
	void protocolVariantsAreHiddenAndTheirHoldersAreNotPackets() throws ReflectiveOperationException {
		List<Class<? extends Packet>> catalog = WirePacketCatalog.packetClasses();
		assertEquals(catalog.size(), new HashSet<>(catalog).size(), "Each implementation is registered once");
		Set<Class<?>> families = new HashSet<>();
		Set<Integer> protocols = new HashSet<>();
		for (PacketDirection direction : PacketDirection.values()) {
			protocols.addAll(registry(direction).supportedProtocolVersions());
		}
		for (Class<?> type : catalog) {
			families.add(type.isMemberClass() ? type.getDeclaringClass() : type);
		}
		for (Class<?> family : families) {
			assertTrue(Modifier.isPublic(family.getModifiers()), family.getName());
			Set<Class<?>> declared = Arrays.stream(family.getDeclaredClasses())
				.filter(Packet.class::isAssignableFrom)
				.filter(type -> !Modifier.isAbstract(type.getModifiers())).collect(Collectors.toSet());
			if (declared.isEmpty()) continue;
			assertFalse(Packet.class.isAssignableFrom(family), family.getName());
			assertTrue(Modifier.isFinal(family.getModifiers()), family.getName());
			assertTrue(Modifier.isPrivate(family.getDeclaredConstructor().getModifiers()), family.getName());
			assertEquals(0, Arrays.stream(family.getDeclaredFields()).filter(field -> !field.isSynthetic()).count(),
				"Holders have no state or codec: " + family.getName());
			assertFalse(catalog.contains(family), family.getName());
			List<?> registered = (List<?>) family.getDeclaredMethod("registeredClasses").invoke(null);
			assertEquals(declared, new HashSet<>(registered), family.getName());
			assertEquals(declared.size(), registered.size(), family.getName());
			assertTrue(catalog.containsAll(registered), family.getName());
			for (Class<?> variant : declared) {
				int modifiers = variant.getModifiers();
				assertTrue(Modifier.isStatic(modifiers), variant.getName());
				assertFalse(Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers), variant.getName());
				Packet packet = WirePacketDefinition.from(variant.asSubclass(Packet.class)).createEmpty();
				int firstProtocol = protocols.stream().mapToInt(Integer::intValue)
					.filter(packet::appliesTo).min().orElseThrow(AssertionError::new);
				assertEquals("Protocol" + firstProtocol, variant.getSimpleName());
			}
		}
	}

	@Test
	void keepAliveHasADistinctTypeInEachDirectionAcrossStates() {
		for (PacketType type : Arrays.asList(PacketType.Client.KEEP_ALIVE_IN, PacketType.Server.KEEP_ALIVE_OUT)) {
			for (ConnectionState state : Arrays.asList(ConnectionState.CONFIGURATION, PLAY)) {
				Packet packet = WirePackets.createPacket(state, type, 768);
				if (type == PacketType.Client.KEEP_ALIVE_IN) {
					assertInstanceOf(KeepAliveInPacket.class, packet);
				} else {
					assertInstanceOf(KeepAliveOutPacket.class, packet);
				}
				assertSame(type, packet.type());
				assertTrue(packet.appliesTo(state));
				assertFalse(packet.appliesTo(ConnectionState.LOGIN));
			}
		}
	}

	@Test
	void sharedContractsKeepDistinctWireCodecs() {
		assertEquals(PlayerGroundWirePacket.class.getName() + "$Protocol768", WirePackets.createPlayPacket(PacketType.Client.FLYING, 768).getClass().getName());
		assertEquals(PlayerPositionWirePacket.class.getName() + "$Protocol768", WirePackets.createPlayPacket(PacketType.Client.POSITION, 768).getClass().getName());
		assertEquals(PlayerRotationWirePacket.class.getName() + "$Protocol768", WirePackets.createPlayPacket(PacketType.Client.LOOK, 768).getClass().getName());
		assertEquals(PlayerPositionRotationWirePacket.class.getName() + "$Protocol768", WirePackets.createPlayPacket(PacketType.Client.POSITION_LOOK, 768).getClass().getName());
		assertEquals(VehicleMoveWirePacket.class.getName() + "$Protocol107", WirePackets.createPlayPacket(PacketType.Client.VEHICLE_MOVE, 768).getClass().getName());
		assertEquals(EntityPositionWirePacket.class.getName() + "$Protocol768", WirePackets.createPlayPacket(PacketType.Server.ENTITY_TELEPORT, 768).getClass().getName());
		assertEquals(EntityPositionSyncWirePacket.class.getName() + "$Protocol768", WirePackets.createPlayPacket(PacketType.Server.ENTITY_POSITION_SYNC, 768).getClass().getName());
		assertEquals(WorldBorderInitializeWirePacket.class, WirePackets.createPlayPacket(PacketType.Server.INITIALIZE_BORDER, 768).getClass());
		assertEquals(WorldBorderSetCenterWirePacket.class, WirePackets.createPlayPacket(PacketType.Server.SET_BORDER_CENTER, 768).getClass());
		assertEquals(WorldBorderSetSizeWirePacket.class, WirePackets.createPlayPacket(PacketType.Server.SET_BORDER_SIZE, 768).getClass());
	}

	@Test
	void onlyPlayerLookAndPositionLookImplementPlayerRotation() {
		WirePackets.registeredClientPackets().forEach((type, implementations) -> {
			boolean carriesPlayerRotation = type == PacketType.Client.LOOK || type == PacketType.Client.POSITION_LOOK;
			for (Class<?> implementation : implementations) {
				assertEquals(carriesPlayerRotation, PlayerRotation.class.isAssignableFrom(implementation), implementation.getName());
			}
		});
	}

	@Test
	void opaqueClientboundPacketsRoundTripOnEveryProtocolThatCarriesThem() {
		PacketType.Server[] types = {
			PacketType.Server.SPAWN_ENTITY_EXPERIENCE_ORB, PacketType.Server.SPAWN_ENTITY_PAINTING,
			PacketType.Server.SPAWN_ENTITY_WEATHER,
			PacketType.Server.ENTITY_HEAD_ROTATION, PacketType.Server.ENTITY_SOUND, PacketType.Server.WORLD_PARTICLES,
			PacketType.Server.CUSTOM_SOUND_EFFECT, PacketType.Server.NAMED_SOUND_EFFECT, PacketType.Server.CHAT_OUT
		};
		byte[] payload = {0, 3, 10, -1, 0, -128, 1, 42};
		for (int protocol : registry(CLIENTBOUND).supportedProtocolVersions()) {
			for (PacketType.Server type : types) {
				if (registry(CLIENTBOUND).idOf(PLAY, type, protocol) < 0 || (type == PacketType.Server.CHAT_OUT && protocol < 759)) continue;
				roundTrip(CLIENTBOUND, type, protocol, output -> output.writeBytes(payload));
			}
		}
	}

	@Test
	void entityEquipmentRoundTripsOnEverySupportedProtocol() {
		for (int protocol : registry(CLIENTBOUND).supportedProtocolVersions()) {
			EntityEquipmentPacket packet = roundTrip(CLIENTBOUND, PacketType.Server.ENTITY_EQUIPMENT, protocol, output -> {
				if (protocol == 5) output.writeInt(300);
				else ByteBufStreamCodecs.VARINT.encode(output, 300);
				if (protocol < 107) output.writeShort(4);
				else if (protocol < 735) ByteBufStreamCodecs.VARINT.encode(output, 5);
				else output.writeByte(0x80 | 5);
				if (protocol < 404) output.writeShort(-1);
				else output.writeByte(0);
				if (protocol >= 735) {
					output.writeByte(0);
					output.writeByte(0);
				}
			});
			assertEquals(300, packet.entityId());
			assertEquals(protocol >= 735 ? 2 : 1, packet.equipment().size());
			assertEquals(EntityEquipmentPacket.Slot.HEAD, packet.equipment().get(0).slot());
			assertTrue(packet.equipment().get(0).empty());
			if (protocol >= 735) {
				assertEquals(EntityEquipmentPacket.Slot.MAIN_HAND, packet.equipment().get(1).slot());
				assertTrue(packet.equipment().get(1).empty());
			}
		}
	}

	@Test
	void theSameCanonicalNameUsesDirectionSpecificFields() {
		var received = (Packet & HeldItemSlot)
				roundTrip(SERVERBOUND, PacketType.Client.HELD_ITEM_SLOT_IN, 768, b -> b.writeShort(7));
		var sent = (Packet & HeldItemSlot)
				roundTrip(CLIENTBOUND, PacketType.Server.HELD_ITEM_SLOT_OUT, 768, b -> b.writeByte(7));
		assertEquals(7, received.slot());
		assertEquals(7, sent.slot());
		assertSame(PacketType.Client.HELD_ITEM_SLOT_IN, received.type());
		assertSame(PacketType.Server.HELD_ITEM_SLOT_OUT, sent.type());
		assertFalse(sent.appliesTo(ConnectionState.LOGIN));
	}

	@Test
	void clientboundHeldSlotSwitchesFromSignedByteToVarIntInProtocol769() {
		HeldItemSlotOutPacket legacy = roundTrip(CLIENTBOUND, PacketType.Server.HELD_ITEM_SLOT_OUT, 768,
			out -> out.writeByte(-1));
		assertEquals(-1, legacy.slot());
		for (int protocol : new int[]{769, 778}) {
			for (int slot : new int[]{-1, 300}) {
				HeldItemSlotOutPacket packet = roundTrip(CLIENTBOUND, PacketType.Server.HELD_ITEM_SLOT_OUT, protocol,
					out -> ByteBufStreamCodecs.VARINT.encode(out, slot));
				assertEquals(slot, packet.slot());
			}
		}
	}

	@Test
	void jsonSuggestionsAndObjectivesRemainAvailableBeforeNbt() {
		TabCompleteResponsePacket suggestions =
				roundTrip(
						CLIENTBOUND,
						PacketType.Server.TAB_COMPLETE_OUT,
						764,
						b -> {
							b.writeBytes(new byte[] {9, 1, 2, 1});
							ByteBufStreamCodecs.VARINT_STRING.encode(b, "help");
							b.writeBoolean(true);
							ByteBufStreamCodecs.VARINT_STRING.encode(b, "{\"text\":\"Help\"}");
						});
		assertEquals("help", suggestions.suggestions().get(0));
		ScoreboardObjectivePacket objective =
				roundTrip(
						CLIENTBOUND,
						PacketType.Server.SCOREBOARD_OBJECTIVE,
						764,
						b -> {
							ByteBufStreamCodecs.VARINT_STRING.encode(b, "score");
							b.writeByte(0);
							ByteBufStreamCodecs.VARINT_STRING.encode(b, "{\"text\":\"Score\"}");
							b.writeByte(1);
						});
		assertEquals("{\"text\":\"Score\"}", objective.displayNameJson());
	}

	@Test
	void filteringSuggestionsKeepsEachRetainedTooltipAndTheReplacementRange() {
		MutableTabCompleteResponsePacket suggestions = roundTrip(CLIENTBOUND, PacketType.Server.TAB_COMPLETE_OUT, 764, out -> {
			out.writeBytes(new byte[]{11, 3, 7, 3});
			for (String text : List.of("first", "hidden", "last")) {
				ByteBufStreamCodecs.VARINT_STRING.encode(out, text);
				out.writeBoolean(true);
				ByteBufStreamCodecs.VARINT_STRING.encode(out, "\"" + text + " tooltip\"");
			}
		});
		suggestions.removeSuggestionsIf("missing"::equals);
		assertFalse(suggestions.couldHaveBeenMutated());
		suggestions.removeSuggestionsIf("hidden"::equals);
		ByteBuf out = Unpooled.buffer();
		try {
			encodePayload(suggestions, out);
			for (int value : new int[]{11, 3, 7, 2}) assertEquals(value, ByteBufStreamCodecs.VARINT.decode(out));
			for (String text : List.of("first", "last")) {
				assertEquals(text, ByteBufStreamCodecs.VARINT_STRING.decode(out));
				assertTrue(out.readBoolean());
				assertEquals("\"" + text + " tooltip\"", ByteBufStreamCodecs.VARINT_STRING.decode(out));
			}
			assertFalse(out.isReadable());
		} finally {
			out.release();
		}
	}

	@Test
	void clientCommandIdsFollowTheClientProtocol() {
		for (int protocol : registry(SERVERBOUND).supportedProtocolVersions()) {
			ClientCommand[] commands = protocol < 335 ? new ClientCommand[]{PERFORM_RESPAWN, REQUEST_STATS, OPEN_INVENTORY}
				: protocol < 775 ? new ClientCommand[]{PERFORM_RESPAWN, REQUEST_STATS}
				: new ClientCommand[]{PERFORM_RESPAWN, REQUEST_STATS, REQUEST_GAMERULE_VALUES};
			for (int id = 0; id < commands.length; id++) {
				int wireId = id;
				MutableClientCommandPacket packet = roundTrip(SERVERBOUND, PacketType.Client.CLIENT_COMMAND, protocol, b -> b.writeByte(wireId));
				assertEquals(commands[id], packet.command(), "command " + id + " in " + protocol);
				assertFalse(packet.couldHaveBeenMutated());
				packet.setCommand(commands[0]);
				assertTrue(packet.couldHaveBeenMutated());
				ClientCommandPacket edited = roundTrip(SERVERBOUND, PacketType.Client.CLIENT_COMMAND, protocol, b -> encodePayload(packet, b));
				assertEquals(PERFORM_RESPAWN, edited.command());
			}
			assertThrows(IllegalArgumentException.class, () -> roundTrip(SERVERBOUND, PacketType.Client.CLIENT_COMMAND, protocol,
				b -> b.writeByte(commands.length)));
			MutableClientCommandPacket packet = WirePackets.createPlayPacket(PacketType.Client.CLIENT_COMMAND, protocol);
			if (protocol >= 335) assertThrows(IllegalArgumentException.class, () -> packet.setCommand(OPEN_INVENTORY));
			if (protocol < 775) assertThrows(IllegalArgumentException.class, () -> packet.setCommand(REQUEST_GAMERULE_VALUES));
		}
	}

	@Test
	void menuAndWindowIdsRetainTheirVersionSpecificWidths() {
		WindowClose oldClose =
				roundTrip(SERVERBOUND, PacketType.Client.CLOSE_WINDOW, 767, b -> b.writeByte(255));
		WindowClose newClose =
				roundTrip(
						SERVERBOUND,
						PacketType.Client.CLOSE_WINDOW,
						768,
						b -> ByteBufStreamCodecs.VARINT.encode(b, 300));
		assertEquals(255, oldClose.containerId());
		assertEquals(300, newClose.containerId());
		MenuButtonPacket oldButton =
				roundTrip(SERVERBOUND, PacketType.Client.ENCHANT_ITEM, 765, b -> b.writeByte(12).writeByte(3));
		MenuButtonPacket newButton =
				roundTrip(
						SERVERBOUND,
						PacketType.Client.ENCHANT_ITEM,
						766,
						b -> {
							ByteBufStreamCodecs.VARINT.encode(b, 300);
							ByteBufStreamCodecs.VARINT.encode(b, 400);
						});
		assertEquals(12, oldButton.containerId());
		assertEquals(400, newButton.button());
	}

	@Test
	void malformedCookieAndCollectionLengthsAreRejectedWithoutConsumingTheFrame() {
		ByteBuf input = Unpooled.buffer();
		try {
			ByteBufStreamCodecs.VARINT.encode(
					input, registry(SERVERBOUND).idOf(PLAY, PacketType.Client.COOKIE_RESPONSE, 768));
			ByteBufStreamCodecs.VARINT_STRING.encode(input, "minecraft:test");
			input.writeBoolean(true);
			ByteBufStreamCodecs.VARINT.encode(input, 5121);
			assertThrows(
					IllegalArgumentException.class,
					() -> WirePackets.decodePacket(SERVERBOUND, PLAY, 768, input));
			assertEquals(0, input.readerIndex());
			input.clear();
			ByteBufStreamCodecs.VARINT.encode(
					input, registry(CLIENTBOUND).idOf(PLAY, PacketType.Server.ENTITY_DESTROY, 768));
			ByteBufStreamCodecs.VARINT.encode(input, -1);
			assertThrows(
					IllegalArgumentException.class,
					() -> WirePackets.decodePacket(CLIENTBOUND, PLAY, 768, input));
		} finally {
			input.release();
		}
	}
}

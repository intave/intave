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

import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.ClientSettingsPacket;
import de.jpx3.intave.packet.contract.mutable.*;
import de.jpx3.intave.packet.event.PacketEvent;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.block.BlockBreakAckWirePacket;
import de.jpx3.intave.packet.wire.cookie.CookieResponseWirePacket;
import de.jpx3.intave.packet.wire.entity.MountEntityWirePacket;
import de.jpx3.intave.packet.wire.payload.PayloadInWirePacket;
import de.jpx3.intave.packet.contract.mutable.MutablePayloadInPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePayloadOutPacket;
import de.jpx3.intave.packet.wire.window.TransactionWirePacket;
import de.jpx3.intave.packet.wire.world.WorldBorderAction;
import de.jpx3.intave.packet.wire.world.WorldBorderSetCenterWirePacket;
import de.jpx3.intave.packet.wire.world.WorldBorderWirePacket;
import de.jpx3.intave.registry.PacketTypeRegistry;
import de.jpx3.intave.share.*;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Array;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.*;

import static de.jpx3.intave.packet.wire.WirePacketTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

final class WirePacketMutationTest {
	private static final Class<? extends MutablePayloadOutPacket> PAYLOAD_OUT =
		WirePackets.<MutablePayloadOutPacket>createPlayPacket(PacketType.Server.CUSTOM_PAYLOAD_OUT, 47).getClass();
	private static final Class<? extends MutablePayloadInPacket> PAYLOAD_IN =
		WirePackets.<MutablePayloadInPacket>createPlayPacket(PacketType.Client.CUSTOM_PAYLOAD_IN, 47).getClass();

	@Test
	void scalarPacketsStayCleanUntilASetterIsCalled() {
		TransactionWirePacket packet = new TransactionWirePacket(3, (short) 7, true);
		MutableWindowTransaction mutable = packet;
		assertFalse(mutable.couldHaveBeenMutated());
		assertEquals(3, packet.containerId());
		assertEquals(7, packet.actionNumber());
		assertTrue(packet.accepted());
		assertFalse(mutable.couldHaveBeenMutated());

		mutable.setActionNumber((short) 8);
		assertTrue(mutable.couldHaveBeenMutated());
		mutable.setActionNumber((short) 7);
		assertTrue(mutable.couldHaveBeenMutated(), "Returning to the original value must not clear tracking");
	}

	@Test
	void decodedScalarPacketsStartCleanAndEncodeTheirMutations() {
		ByteBuf input = Unpooled.buffer(), output = Unpooled.buffer();
		try {
			input.writeByte(3).writeShort(7).writeBoolean(true);
			TransactionWirePacket packet = decodePayload(TransactionWirePacket.class, input);
			assertFalse(packet.couldHaveBeenMutated());
			packet.setAccepted(false);
			encodePayload(packet, output);
			assertTrue(packet.couldHaveBeenMutated());
			assertFalse(decodePayload(TransactionWirePacket.class, output).accepted());
		} finally {
			input.release();
			output.release();
		}
	}

	@Test
	void absentPositionsStayCleanAndAreNotCreatedForEditing() {
		MutablePlayerMovement ground = WirePackets.createPlayPacket(PacketType.Client.FLYING, 768);
		assertNull(ground.mutablePosition());
		assertFalse(ground.couldHaveBeenMutated());
		MutablePlayerMovement rotation = WirePackets.createPlayPacket(PacketType.Client.LOOK, 768);
		assertNull(rotation.mutablePosition());
		assertFalse(rotation.couldHaveBeenMutated());

		WorldBorderWirePacket border = new WorldBorderWirePacket(
			WorldBorderAction.SET_SIZE, Position.mutableOf(1, 0, 2), 100, 200, 0, 29999984, 5, 15);
		assertNull(border.center());
		assertNull(border.mutableCenter());
		assertFalse(border.couldHaveBeenMutated());
	}

	@Test
	void borderCentersBecomeMutableOnlyWhenRequested() {
		Position original = new Position(1, 0, 2);
		WorldBorderSetCenterWirePacket packet = new WorldBorderSetCenterWirePacket(original);
		assertSame(original, packet.center());
		assertFalse(packet.couldHaveBeenMutated());
		Position editable = packet.mutableCenter();
		assertFalse(editable.isImmutable());
		assertSame(editable, packet.mutableCenter());
		assertTrue(packet.couldHaveBeenMutated());
		editable.setZ(9);
		assertEquals(2, original.getZ());
		ByteBuf output = Unpooled.buffer();
		try {
			encodePayload(packet, output);
			assertEquals(new Position(1, 0, 9), decodePayload(WorldBorderSetCenterWirePacket.class, output).center());
		} finally {
			output.release();
		}
	}

	@Test
	void sameValueSetterCallsAreConservativelyMarked() {
		TransactionWirePacket packet = new TransactionWirePacket();
		packet.setContainerId(packet.containerId());
		assertTrue(packet.couldHaveBeenMutated());
	}

	@Test
	void sameValueScoreSettersAreConservativelyMarked() {
		for (int protocol : new int[]{47, 765}) {
			MutableScoreboardScoreUpdate score = WirePackets.createPlayPacket(PacketType.Server.SCOREBOARD_SCORE, protocol);
			score.setRemoved(false);
			assertTrue(score.couldHaveBeenMutated());
			score = WirePackets.createPlayPacket(PacketType.Server.SCOREBOARD_SCORE, protocol);
			score.setDisplayNameJson(null);
			assertTrue(score.couldHaveBeenMutated());
		}
		MutableScoreboardScoreUpdate reset = WirePackets.createPlayPacket(PacketType.Server.RESET_SCORE, 765);
		reset.setRemoved(true);
		assertTrue(reset.couldHaveBeenMutated());
		reset = WirePackets.createPlayPacket(PacketType.Server.RESET_SCORE, 765);
		reset.setDisplayNameJson(null);
		assertTrue(reset.couldHaveBeenMutated());
	}

	@Test
	void immutablePacketsStayCleanUntilReplaced() {
		BlockBreakAckWirePacket packet = new BlockBreakAckWirePacket();
		PacketEvent event = new PacketSendEvent(null, packet);
		assertFalse(event.dirty());
		packet.blockUpdate();
		packet.blockUpdates();
		packet.blockPosition();
		assertFalse(event.dirty());
		event.setPacket(new BlockBreakAckWirePacket());
		assertTrue(event.dirty());
	}

	@Test
	void subclassSettersShareTheMutationFlag() {
		MutableClientSettingsPacket packet = WirePackets.createPlayPacket(PacketType.Client.SETTINGS, 107);
		assertFalse(packet.couldHaveBeenMutated());
		packet.setMainHand(ClientSettingsPacket.MainHand.LEFT);
		assertTrue(packet.couldHaveBeenMutated());
	}

	@Test
	void returnedArraysMarkPossibleChanges() {
		byte[] payload = {1, 2};
		CookieResponseWirePacket packet = new CookieResponseWirePacket(MinecraftKey.withDefaultNamespace("test"), payload);
		assertFalse(packet.couldHaveBeenMutated());
		byte[] exposed = packet.payload();
		assertTrue(packet.couldHaveBeenMutated());
		exposed[0] = 9;
		exposed[1] = 8;
		ByteBuf output = Unpooled.buffer();
		try {
			encodePayload(packet, output);
			assertArrayEquals(new byte[]{9, 8}, decodePayload(CookieResponseWirePacket.class, output).payload());
			assertTrue(packet.couldHaveBeenMutated());
		} finally {
			output.release();
		}
	}

	@Test
	void copiedPayloadBytesAreDetachedInBothDirections() {
		ByteBuf input = Unpooled.buffer();
		try {
			encodePayload(PayloadInWirePacket.of("test", new byte[]{1, 2}), input);
			List<MutableCustomPayload> payloads = List.of(
				decodePayload(PAYLOAD_IN, input.duplicate()),
				decodePayload(PAYLOAD_OUT, input));
			for (MutableCustomPayload payload : payloads) {
				byte[] copy = payload.copyPayload();
				copy[0] = 9;
				assertArrayEquals(new byte[]{1, 2}, payload.copyPayload());
				assertFalse(payload.couldHaveBeenMutated());

				payload.setPayload(copy);
				assertArrayEquals(new byte[]{9, 2}, payload.copyPayload());
				assertTrue(payload.couldHaveBeenMutated());
			}
		} finally {
			input.release();
		}
	}

	@Test
	void decodedPayloadStartsCleanUntilItsArrayIsExposed() {
		ByteBuf input = Unpooled.buffer(), output = Unpooled.buffer();
		try {
			encodePayload(PayloadInWirePacket.of("test", new byte[]{1, 2}), input);
			var packet = decodePayload(PAYLOAD_IN, input);
			PacketEvent event = new PacketReceiveEvent(null, packet);
			assertEquals("test", packet.tag());
			assertFalse(packet.couldHaveBeenMutated());
			assertFalse(event.dirty());
			encodePayload(packet, output);
			assertFalse(packet.couldHaveBeenMutated());
			byte[] exposed = packet.payload();
			assertTrue(event.dirty());
			exposed[0] = 9;
			output.clear();
			encodePayload(packet, output);
			assertArrayEquals(new byte[]{9, 2}, decodePayload(PAYLOAD_IN, output).payload());
		} finally {
			input.release();
			output.release();
		}
	}

	@Test
	void eventsDetectInPlaceEditsAndReplacement() {
		TransactionWirePacket packet = new TransactionWirePacket();
		PacketEvent event = new PacketSendEvent(null, packet);
		assertFalse(event.dirty());
		packet.setAccepted(true);
		assertTrue(event.dirty());

		PacketEvent replaced = new PacketSendEvent(null, new TransactionWirePacket());
		assertFalse(replaced.dirty());
		replaced.setPacket(new TransactionWirePacket());
		assertTrue(replaced.dirty());

		MountEntityWirePacket mount = new MountEntityWirePacket(1, new int[]{2});
		PacketEvent aliased = new PacketSendEvent(null, mount);
		assertFalse(aliased.dirty());
		mount.passengerIds();
		assertTrue(aliased.dirty());
	}

	@Test
	void untrackedImplementationsUseTheConservativeDefault() {
		class UntrackedPacket implements Packet, Mutable {
			@Override
			public PacketType type() {
				return PacketType.Server.TRANSACTION_OUT;
			}
		}
		UntrackedPacket packet = new UntrackedPacket();
		assertTrue(packet.couldHaveBeenMutated());
		assertTrue(new PacketSendEvent(null, packet).dirty());
	}

	@Test
	void everyRegisteredMutableWirePacketTracksSuccessfulSetters() throws ReflectiveOperationException {
		Set<Class<? extends Packet>> packetClasses = new HashSet<>();
		for (PacketDirection direction : PacketDirection.values()) {
			PacketTypeRegistry<?> registry = registry(direction);
			for (int protocol : registry.supportedProtocolVersions()) {
				for (ConnectionState state : ConnectionState.values()) {
					for (Map.Entry<? extends PacketType, Integer> entry : registry.packetIds(state, protocol).entrySet()) {
						if (WirePackets.packetIdKnown(direction, state, entry.getValue(), protocol)) {
							packetClasses.add(WirePackets.createPacket(direction, state, entry.getValue(), protocol).getClass());
						}
					}
				}
			}
		}
		assertTrue(packetClasses.size() > 100, "Exercise version-specific implementations as well as base packets");
		Set<Method> checked = new HashSet<>();
		for (Class<? extends Packet> packetClass : packetClasses) {
			if (!Mutable.class.isAssignableFrom(packetClass)) {
				assertFalse(Arrays.stream(packetClass.getMethods()).anyMatch(method ->
					method.getName().startsWith("set") && !Modifier.isStatic(method.getModifiers())),
					"Packets with setters must implement Mutable: " + packetClass.getName());
				continue;
			}
			WirePacketDefinition<?> definition = WirePacketDefinition.from(packetClass);
			assertFalse(((Mutable) definition.createEmpty()).couldHaveBeenMutated(), packetClass.getName());
			for (Method method : packetClass.getMethods()) {
				method.setAccessible(true);
				if (method.getParameterCount() == 0 && !method.getName().startsWith("mutable")
					&& (method.getReturnType() == Position.class || method.getReturnType() == BlockPosition.class
					|| method.getReturnType() == PositionAndRotation.class)) {
					Packet packet = definition.createEmpty();
					Object position = method.invoke(packet);
					if (position instanceof Position) assertTrue(((Position) position).isImmutable(), method.toString());
					assertFalse(((Mutable) packet).couldHaveBeenMutated(), method.toString());
				}
				if (!method.getName().startsWith("set") || Modifier.isStatic(method.getModifiers())) continue;
				Packet packet = definition.createEmpty();
				Object[] arguments = Arrays.stream(method.getParameterTypes()).map(WirePacketMutationTest::argument).toArray();
				try {
					method.invoke(packet, arguments);
				} catch (InvocationTargetException failure) {
					// Rejected values and unavailable protocol fields need not mark a mutation.
					assertInstanceOf(RuntimeException.class, failure.getCause());
					continue;
				}
				assertTrue(((Mutable) packet).couldHaveBeenMutated(), method.toString());
				checked.add(method);
			}
		}
		assertTrue(checked.size() >= 200, "Cover both contract setters and concrete wire setters");
	}

	private static Object argument(Class<?> type) {
		if (type == boolean.class) return false;
		if (type == byte.class) return (byte) 0;
		if (type == short.class) return (short) 0;
		if (type == int.class) return 0;
		if (type == long.class) return 0L;
		if (type == float.class) return 0F;
		if (type == double.class) return 0D;
		if (type == String.class) return "";
		if (type == EntityTypeData.class) return new EntityTypeData("Cow", null, 0, true, 0);
		if (type == BlockPosition.class) return BlockPosition.ORIGIN;
		if (type == Optional.class) return Optional.empty();
		if (type == OptionalInt.class) return OptionalInt.empty();
		if (type == PositionMoveRotation.class) return new PositionMoveRotation(new Position(), Motion.newEmpty(), Rotation.zero());
		if (type.isEnum()) return type.getEnumConstants()[0];
		if (type.isArray()) return Array.newInstance(type.getComponentType(), 0);
		return null;
	}
}

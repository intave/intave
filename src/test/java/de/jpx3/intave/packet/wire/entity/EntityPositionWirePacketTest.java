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

package de.jpx3.intave.packet.wire.entity;

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Relative;
import de.jpx3.intave.share.Rotation;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

final class EntityPositionWirePacketTest {
	@Test
	void legacyTeleportsExposeRotationAndGroundState() {
		verifyLegacy(EntityPositionWirePacket.Protocol47.STREAM_CODEC, true);
		verifyLegacy(EntityPositionWirePacket.Protocol107.STREAM_CODEC, false);
	}

	private static <T extends EntityPositionWirePacket.Base> void verifyLegacy(
		StreamCodec<ByteBuf, ByteBuf, T> codec, boolean fixedPoint
	) {
		T packet = roundTrip(codec, buffer -> {
			buffer.writeByte(42);
			if (fixedPoint) buffer.writeInt(48).writeInt(64).writeInt(-32);
			else buffer.writeDouble(1.5).writeDouble(2).writeDouble(-1);
			buffer.writeByte(0x81).writeByte(0xff).writeBoolean(true);
		});
		assertEquals(new Rotation(-127 * 360.0f / 256, -360.0f / 256), packet.rotation());
		assertTrue(packet.onGround());
		packet.setPosition(new Position(4, 5, -6));
		packet.setRotation(new Rotation(90, -45));
		packet.setOnGround(false);
		assertEncoding(codec, packet, buffer -> {
			buffer.writeByte(42);
			if (fixedPoint) buffer.writeInt(128).writeInt(160).writeInt(-192);
			else buffer.writeDouble(4).writeDouble(5).writeDouble(-6);
			buffer.writeByte(64).writeByte(-32).writeBoolean(false);
		});
	}

	@Test
	void modernTeleportPreservesMotionRotationFlagsAndGroundWhenPositionChanges() {
		EntityPositionWirePacket.Protocol768 packet = roundTrip(EntityPositionWirePacket.Protocol768.STREAM_CODEC, buffer ->
			buffer.writeByte(42).writeDouble(1).writeDouble(2).writeDouble(3)
				.writeDouble(0.1).writeDouble(-0.2).writeDouble(0.3)
				.writeFloat(-90.5f).writeFloat(45.25f).writeInt(329).writeBoolean(true));
		assertEquals(new Motion(0.1, -0.2, 0.3), packet.motion());
		assertEquals(new Rotation(-90.5f, 45.25f), packet.rotation());
		assertEquals(EnumSet.of(Relative.X, Relative.Y_ROT, Relative.DELTA_Y, Relative.ROTATE_DELTA), packet.flags());
		assertTrue(packet.onGround());
		packet.setPosition(new Position(4, 5, 6));
		assertEncoding(EntityPositionWirePacket.Protocol768.STREAM_CODEC, packet, buffer ->
			buffer.writeByte(42).writeDouble(4).writeDouble(5).writeDouble(6)
				.writeDouble(0.1).writeDouble(-0.2).writeDouble(0.3)
				.writeFloat(-90.5f).writeFloat(45.25f).writeInt(329).writeBoolean(true));
	}

	@Test
	void earlierSyncPreservesMotionAndAllowsEditingTheFormerTrailingFields() {
		EntityPositionSyncWirePacket.Protocol768 packet = roundTrip(
			EntityPositionSyncWirePacket.Protocol768.STREAM_CODEC, buffer ->
				buffer.writeByte(42).writeDouble(1).writeDouble(2).writeDouble(3)
					.writeDouble(0.1).writeDouble(0.2).writeDouble(0.3)
					.writeFloat(90).writeFloat(45).writeBoolean(true));
		assertEquals(new Motion(0.1, 0.2, 0.3), packet.motion());
		assertEquals(new Rotation(90, 45), packet.rotation());
		assertTrue(packet.onGround());
		packet.setPosition(new Position(4, 5, 6));
		packet.setRotation(new Rotation(-90, -45));
		packet.setOnGround(false);
		assertEncoding(EntityPositionSyncWirePacket.Protocol768.STREAM_CODEC, packet, buffer ->
			buffer.writeByte(42).writeDouble(4).writeDouble(5).writeDouble(6)
				.writeDouble(0.1).writeDouble(0.2).writeDouble(0.3)
				.writeFloat(-90).writeFloat(-45).writeBoolean(false));
	}

	@Test
	void linearSyncPreservesItsPathTypeWhenPositionChanges() {
		EntityPositionSyncWirePacket.Protocol777 packet = roundTrip(EntityPositionSyncWirePacket.Protocol777.STREAM_CODEC, buffer ->
			buffer.writeByte(42).writeByte(0).writeDouble(1).writeDouble(2).writeDouble(3)
				.writeFloat(90).writeFloat(45).writeBoolean(true));
		assertFalse(packet.path().stepped());
		assertEquals(new Rotation(90, 45), packet.rotation());
		assertTrue(packet.onGround());
		packet.setPosition(new Position(4, 5, 6));
		assertEncoding(EntityPositionSyncWirePacket.Protocol777.STREAM_CODEC, packet, buffer ->
			buffer.writeByte(42).writeByte(0).writeDouble(4).writeDouble(5).writeDouble(6)
				.writeFloat(90).writeFloat(45).writeBoolean(true));
	}

	@Test
	void positionSyncKeepsIndependentHeadYawWhenBodyRotationChanges() {
		EntityPositionSyncWirePacket.Protocol778 packet = roundTrip(EntityPositionSyncWirePacket.Protocol778.STREAM_CODEC, buffer ->
			buffer.writeByte(42).writeByte(0).writeDouble(1).writeDouble(2).writeDouble(3)
				.writeFloat(90).writeFloat(45).writeFloat(-123.75f).writeBoolean(true));
		packet.setRotation(new Rotation(-90, -45));
		assertEncoding(EntityPositionSyncWirePacket.Protocol778.STREAM_CODEC, packet, buffer ->
			buffer.writeByte(42).writeByte(0).writeDouble(1).writeDouble(2).writeDouble(3)
				.writeFloat(-90).writeFloat(-45).writeFloat(-123.75f).writeBoolean(true));
	}

	@Test
	void steppedSyncPreservesEarlierStepsAndTickOffsetsWhenItsEndpointChanges() {
		EntityPositionSyncWirePacket.Protocol777 packet = roundTrip(EntityPositionSyncWirePacket.Protocol777.STREAM_CODEC, buffer ->
			buffer.writeByte(42).writeByte(1).writeByte(2)
				.writeDouble(1).writeDouble(2).writeDouble(3).writeByte(2)
				.writeDouble(4).writeDouble(5).writeDouble(6).writeByte(5)
				.writeFloat(90).writeFloat(45).writeBoolean(true));
		assertTrue(packet.path().stepped());
		assertEquals(new Position(4, 5, 6), packet.position());
		assertEquals(2, packet.path().steps().get(0).tickOffset());
		assertEquals(5, packet.path().steps().get(1).tickOffset());
		Position original = packet.position();
		Position editable = packet.mutablePosition();
		assertSame(editable, packet.mutablePosition());
		editable.setX(7);
		editable.setY(8);
		editable.setZ(9);
		assertEquals(new Position(4, 5, 6), original);
		assertEncoding(EntityPositionSyncWirePacket.Protocol777.STREAM_CODEC, packet, buffer ->
			buffer.writeByte(42).writeByte(1).writeByte(2)
				.writeDouble(1).writeDouble(2).writeDouble(3).writeByte(2)
				.writeDouble(7).writeDouble(8).writeDouble(9).writeByte(5)
				.writeFloat(90).writeFloat(45).writeBoolean(true));
	}

	@Test
	void pathsOnlyMarkMutationWhenTheyExposeMutablePositions() {
		EntityPositionPath immutablePath = new EntityPositionPath(true, Arrays.asList(
			new EntityPositionPath.Step(new Position(1, 2, 3), 2),
			new EntityPositionPath.Step(new Position(4, 5, 6), 5)));
		EntityPositionSyncWirePacket.Protocol777 clean = new EntityPositionSyncWirePacket.Protocol777(42, immutablePath, Rotation.zero(), true);
		assertSame(immutablePath, clean.path());
		assertEquals(new Position(4, 5, 6), clean.position());
		assertFalse(clean.couldHaveBeenMutated());

		Position first = Position.mutableOf(1, 2, 3);
		EntityPositionPath mutablePath = new EntityPositionPath(true, Arrays.asList(
			new EntityPositionPath.Step(first, 2),
			new EntityPositionPath.Step(Position.mutableOf(4, 5, 6), 5)));
		EntityPositionSyncWirePacket.Protocol777 packet = new EntityPositionSyncWirePacket.Protocol777(42, mutablePath, Rotation.zero(), true);
		assertEquals(new Position(4, 5, 6), packet.position());
		assertTrue(packet.position().isImmutable());
		assertFalse(packet.couldHaveBeenMutated());
		packet.path().steps().get(0).position().setX(9);
		assertTrue(packet.couldHaveBeenMutated());
		assertEncoding(EntityPositionSyncWirePacket.Protocol777.STREAM_CODEC, packet, buffer ->
			buffer.writeByte(42).writeByte(1).writeByte(2)
				.writeDouble(9).writeDouble(2).writeDouble(3).writeByte(2)
				.writeDouble(4).writeDouble(5).writeDouble(6).writeByte(5)
				.writeFloat(0).writeFloat(0).writeBoolean(true));
	}

	@Test
	void absoluteTargetsCopyMutableCoordinatesWithoutMarkingThePacketDirty() {
		Position endpoint = Position.mutableOf(4, 5, 6);
		var teleport = new EntityPositionWirePacket.Protocol107(42, endpoint, Rotation.zero(), false);
		var sync = new EntityPositionSyncWirePacket.Protocol777(42, EntityPositionPath.linear(endpoint), Rotation.zero(), false);
		Position teleportTarget = teleport.absolutePosition(Position.immutableEmpty());
		Position syncTarget = sync.absolutePosition(Position.immutableEmpty());
		endpoint.setX(8);
		assertEquals(4, teleportTarget.getX());
		assertEquals(4, syncTarget.getX());
		assertFalse(teleport.couldHaveBeenMutated());
		assertFalse(sync.couldHaveBeenMutated());
	}

	@Test
	void steppedSyncIn264EncodesAndDecodesStartImmediately() {
		for (boolean startImmediately : new boolean[] {false, true}) {
			EntityPositionSyncWirePacket.Protocol778 packet = roundTrip(
				EntityPositionSyncWirePacket.Protocol778.STREAM_CODEC,
				buffer -> buffer.writeByte(42).writeByte(1).writeByte(2)
					.writeDouble(1).writeDouble(2).writeDouble(3).writeByte(2)
					.writeDouble(4).writeDouble(5).writeDouble(6).writeByte(5)
					.writeBoolean(startImmediately)
					.writeFloat(90).writeFloat(45).writeFloat(-123.75f).writeBoolean(true));
			assertTrue(packet.path().stepped());
			assertEquals(startImmediately, packet.path().startImmediately());
			assertEquals(new Position(4, 5, 6), packet.position());
			packet.setPosition(new Position(7, 8, 9));
			assertEquals(startImmediately, packet.path().startImmediately());
			assertEncoding(EntityPositionSyncWirePacket.Protocol778.STREAM_CODEC, packet, buffer ->
				buffer.writeByte(42).writeByte(1).writeByte(2)
					.writeDouble(1).writeDouble(2).writeDouble(3).writeByte(2)
					.writeDouble(7).writeDouble(8).writeDouble(9).writeByte(5)
					.writeBoolean(startImmediately)
					.writeFloat(90).writeFloat(45).writeFloat(-123.75f).writeBoolean(true));
		}
	}

	@Test
	void malformedPositionPathsAreRejected() {
		for (byte[] bytes : new byte[][] {{2}, {1, 0}, {1, 127}, {0, 0}}) {
			ByteBuf buffer = Unpooled.wrappedBuffer(bytes);
			try {
				assertThrows(RuntimeException.class, () -> EntityPositionPath.STREAM_CODEC.decode(buffer));
			} finally {
				buffer.release();
			}
		}
	}

	private static <T> T roundTrip(StreamCodec<ByteBuf, ByteBuf, T> codec, Consumer<ByteBuf> writer) {
		ByteBuf input = Unpooled.buffer();
		try {
			writer.accept(input);
			T packet = codec.decode(input);
			assertFalse(input.isReadable());
			assertEncoding(codec, packet, writer);
			return packet;
		} finally {
			input.release();
		}
	}

	private static <T> void assertEncoding(
		StreamCodec<ByteBuf, ByteBuf, T> codec, T packet, Consumer<ByteBuf> writer
	) {
		ByteBuf actual = Unpooled.buffer();
		ByteBuf expected = Unpooled.buffer();
		try {
			writer.accept(expected);
			codec.encode(actual, packet);
			assertEquals(expected, actual);
		} finally {
			actual.release();
			expected.release();
		}
	}
}

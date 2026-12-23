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

package de.jpx3.intave.module.dispatch;

import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.entity.size.HitboxSize;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.dispatch.NativeTeleportFeedbackTest.Client;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.EntityTracker;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.PlayerPositionLookPacket;
import de.jpx3.intave.packet.contract.immutable.TeleportAcceptPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityPositionSyncPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerPositionLookPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerTeleportPacket;
import de.jpx3.intave.packet.contract.mutable.MutableTeleportAcceptPacket;
import de.jpx3.intave.packet.contract.mutable.MutableVehicleMovePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityPositionWirePacket;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.PositionAndRotation;
import de.jpx3.intave.share.Relative;
import de.jpx3.intave.share.Rotation;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.EnumSet;
import java.util.stream.Stream;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.POSITION_LOOK;
import static de.jpx3.intave.packet.contract.PacketType.Client.TELEPORT_ACCEPT;
import static de.jpx3.intave.packet.contract.PacketType.Client.VEHICLE_MOVE;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_21_2;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_26_3;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

class BoatTeleportTest {
	private static final Position START = new Position(0.5, 64, 0.5);
	private static final Position RIDER = START.add(0, 0.5625F / 3 - 0.6, 0);
	private static final int BOAT = 10;
	private static final int TELEPORT_ID = 42;

	@TestFactory
	Stream<DynamicTest> teleportWhileDriving() {
		return Stream.of(768, 769, 774, 776, 777, 779).flatMap(protocol -> Stream.of(
			dynamicTest("Protocol " + protocol + " interpolates 8 blocks", () -> verifyTeleport(protocol, 8)),
			dynamicTest("Protocol " + protocol + " snaps 96 blocks", () -> verifyTeleport(protocol, 96))
		));
	}

	@Test
	void relativeTeleportUsesTheLastDrivingFrameAndPreservesTheRidersView() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(779)) {
			mount(feedback, client);
			var movement = client.user.meta().movement();
			Packet packet = roundTrip(CLIENTBOUND, Server.ENTITY_TELEPORT, client.protocol, output -> {
				VARINT.encode(output, BOAT);
				Position.STREAM_CODEC.encode(output, new Position(8, 70, -2));
				Motion.STREAM_CODEC.encode(output, new Motion(0.125, 0, 0));
				Rotation.STREAM_CODEC.encode(output, new Rotation(15, 0));
				Relative.FLAGS_STREAM_CODEC.encode(output, EnumSet.of(Relative.X, Relative.Z, Relative.DELTA_X, Relative.Y_ROT));
				output.writeBoolean(true);
			});
			Markers markers = send(client, Server.ENTITY_TELEPORT, packet);
			movement.setVerifiedLastPosition(new Position(1, 64, 1), "In flight");
			movement.setBaseMotion(0.25, 0.2, 0.1);
			movement.setRotation(30, 20);
			movement.recordRiderPosition(new Rotation(45, -10));
			client.ack(markers.before());
			client.ack(markers.after());
			assertEquals(new Position(9, 70, -1), movement.verifiedLastPosition());
			assertEquals(new Motion(0.375, 0, 0), movement.mutableBaseMotionCopy());
			assertEquals(new Rotation(60, 0), movement.vehicleRotation());
			assertEquals(new Rotation(30, 20), movement.rotation());
			assertTrue(movement.onGround);
		}
	}

	@Test
	void onlyOneExactEchoInsideTheFeedbackPairSkipsPhysics() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(779)) {
			mount(feedback, client);
			Position target = START.add(96, 0, 0);
			var markers = teleportBoat(client, target);
			client.ack(markers.before());
			assertTrue(ignoredVehicleMove(client, target));
			assertFalse(ignoredVehicleMove(client, target));
			client.ack(markers.after());

			markers = teleportBoat(client, START);
			client.ack(markers.before());
			assertFalse(ignoredVehicleMove(client, START.add(1, 0, 0)));
			client.ack(markers.after());
			assertFalse(ignoredVehicleMove(client, START));
		}
	}

	@Test
	void cancelledTeleportAndLateFeedbackAfterDismountLeaveMovementAlone() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(777)) {
			mount(feedback, client);
			var movement = client.user.meta().movement();
			Packet packet = EntityPositionWirePacket.teleport(client.protocol, BOAT, START.add(96, 0, 0));
			assertTrue(PacketEventBus.dispatch(new PacketSendEvent(client.user, packet, true)).isEmpty());
			assertEquals(START, movement.verifiedLastPosition());
			Markers markers = send(client, Server.ENTITY_TELEPORT, packet);
			movement.dismountRidingEntity("Test", false);
			client.ack(markers.before());
			client.ack(markers.after());
			assertEquals(START, movement.verifiedLastPosition());
			assertFalse(movement.isInVehicle());
		}
	}

	@Test
	void secondPassengerDoesNotTakeOverDriving() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(777)) {
			mount(feedback, client);
			var connection = client.user.meta().connection();
			connection.noteMount(11, BOAT);
			connection.noteMount(client.user.player().getEntityId(), BOAT);
			Markers markers = teleportBoat(client, START.add(8, 0, 0));
			client.ack(markers.before());
			client.ack(markers.after());
			assertEquals(START, client.user.meta().movement().verifiedLastPosition());
		}
	}

	@Test
	void ordinaryBoatSyncAndLegacyEntityTeleportsDoNotMoveTheDriver() throws Exception {
		for (int protocol : new int[]{767, 777}) {
			try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(protocol)) {
				mount(feedback, client);
				Position other = START.add(96, 0, 0);
				Packet packet;
				if (protocol == 767) {
					packet = EntityPositionWirePacket.teleport(protocol, BOAT, other);
				} else {
					MutableEntityPositionSyncPacket sync = WirePackets.createPlayPacket(Server.ENTITY_POSITION_SYNC, protocol);
					sync.setEntityId(BOAT);
					sync.setPosition(other);
					packet = sync;
				}
				var sent = PacketEventBus.dispatch(new PacketSendEvent(client.user, packet));
				assertEquals(1, sent.size());
				assertEquals(START, client.user.meta().movement().verifiedLastPosition());
			}
		}
	}

	@Test
	void positionFirstClientCannotUseThePassengerReplyAfterAcknowledgingTheId() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(VER_1_21_2)) {
			mount(feedback, client);
			Markers passenger = teleportPassenger(client, RIDER.add(8, 0, 0));
			client.ack(passenger.before());
			MutableTeleportAcceptPacket accept = WirePackets.createPlayPacket(TELEPORT_ACCEPT, client.protocol);
			accept.setTeleportId(TELEPORT_ID);
			assertTrue(client.channel.writeInbound(client.encode(TELEPORT_ACCEPT, accept)));
			client.readInbound(TELEPORT_ACCEPT);

			// A late position must go through regular movement checks.
			MutablePlayerPositionLookPacket late = WirePackets.createPlayPacket(POSITION_LOOK, client.protocol);
			late.setPosition(START.add(1, 0, 0));
			late.setRotation(Rotation.zero());
			PacketEventBus.dispatch(new PacketReceiveEvent(client.user, late));
			assertFalse(client.user.meta().movement().ignoresMovement(late));
			client.ack(passenger.after());
		}
	}

	@Test
	void oldSeatDoesNotConfirmAnIntaveCorrectionEvenWhenMounted() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(777)) {
			mount(feedback, client);
			var movement = client.user.meta().movement();
			MutablePlayerTeleportPacket correction = WirePackets.createPlayPacket(Server.POSITION, client.protocol);
			correction.setTeleportId(-1);
			correction.setPosition(START.add(4, 0, 0));
			var pending = correction.snapshotTeleport(0);
			movement.trackTeleport(pending);
			client.controller.beforeTeleportTransactionReceive(client.user, pending);
			MutableTeleportAcceptPacket accept = WirePackets.createPlayPacket(TELEPORT_ACCEPT, client.protocol);
			accept.setTeleportId(-1);
			accept.setPositionAndRotation(new PositionAndRotation(RIDER, Rotation.zero()));
			assertFalse(client.channel.writeInbound(client.encode(TELEPORT_ACCEPT, accept)));
			assertSame(pending, client.pending());
			assertFalse(pending.wasAccepted());
			assertEquals(START, movement.verifiedLastPosition());
		}
	}

	private void verifyTeleport(int protocol, int distance) throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(protocol)) {
			Entity boat = mount(feedback, client);
			var movement = client.user.meta().movement();
			Position seat = RIDER.add(distance, 0, 0);
			Position target = START.add(distance, 0, 0);
			Markers passenger = teleportPassenger(client, seat);
			Markers teleport = teleportBoat(client, target);
			assertEquals(START, movement.verifiedLastPosition());

			acknowledgePassenger(client, passenger, seat);
			assertTrue(movement.pendingTeleports.get().isEmpty(), "The passenger reply must not cause a retry");
			assertEquals(START, movement.verifiedLastPosition());

			client.ack(teleport.before());
			if (distance > 64) {
				moveBoat(client, target);
				assertFalse(movement.inRecovery);
			}
			client.ack(teleport.after());
			assertSame(boat, movement.vehicle());
			assertEquals(target, movement.verifiedLastPosition());
			assertEquals(target, movement.verifiedPosition());
			assertEquals(target, movement.lastPosition());
			assertEquals(target, movement.position());
			assertEquals(Motion.newEmpty(), movement.mutableBaseMotionCopy());
			assertTrue(client.controller.forwardMovementPackets(client.user));
			assertTrue(client.channel.outboundMessages().isEmpty());
			moveBoat(client, target.add(0.05, 0, 0));
			assertFalse(movement.inRecovery);
		}
	}

	private Entity mount(NativeFeedbackTestSupport feedback, Client client) throws Exception {
		feedback.register(new PacketLogging());
		client.linkMovementForwarding(feedback);
		feedback.linker.linkSubscriptionsIn(new EntityTracker());
		var connection = client.user.meta().connection();
		var movement = client.user.meta().movement();
		Entity boat = new Entity(BOAT, new EntityTypeData("oak_boat", HitboxSize.of(1.375F, 0.5625F), 1, false, 0), false);
		boat.setPositionAndRotationSpawnMob(START.getX(), START.getY(), START.getZ(), START.getY());
		connection.enterEntity(boat);
		connection.noteMount(client.user.player().getEntityId(), BOAT);
		movement.setPosition(START);
		movement.setLastPosition(START);
		movement.setVerifiedLastPosition(START, "Driving");
		movement.setVerifiedPosition(START);
		movement.setVehicle(boat);
		movement.setSimulator(Simulators.selectFor(movement));
		movement.setPose(Pose.STANDING);
		movement.setBaseMotion(0.1, 0, 0);
		return boat;
	}

	private Markers teleportPassenger(Client client, Position seat) {
		MutablePlayerTeleportPacket player = WirePackets.createPlayPacket(Server.POSITION, client.protocol);
		player.setTeleportId(TELEPORT_ID);
		player.setPosition(seat);
		return send(client, Server.POSITION, player);
	}

	private Markers teleportBoat(Client client, Position target) {
		return send(client, Server.ENTITY_TELEPORT, EntityPositionWirePacket.teleport(client.protocol, BOAT, target));
	}

	private void acknowledgePassenger(Client client, Markers markers, Position seat) {
		client.ack(markers.before());
		if (client.protocol == VER_1_21_2) replyWithOldSeat(client, seat);
		MutableTeleportAcceptPacket accept = WirePackets.createPlayPacket(TELEPORT_ACCEPT, client.protocol);
		accept.setTeleportId(TELEPORT_ID);
		if (client.protocol >= VER_26_3) {
			accept.setPositionAndRotation(new PositionAndRotation(RIDER, Rotation.zero()));
		}
		assertTrue(client.channel.writeInbound(client.encode(TELEPORT_ACCEPT, accept)));
		TeleportAcceptPacket forwarded = client.readInbound(TELEPORT_ACCEPT);
		if (client.protocol >= VER_26_3) {
			assertEquals(seat, forwarded.positionAndRotation().position());
		} else if (client.protocol != VER_1_21_2) {
			replyWithOldSeat(client, seat);
		}
		client.ack(markers.after());
	}

	private void replyWithOldSeat(Client client, Position seat) {
		MutablePlayerPositionLookPacket reply = WirePackets.createPlayPacket(POSITION_LOOK, client.protocol);
		reply.setPosition(RIDER);
		reply.setRotation(Rotation.zero());
		assertTrue(client.channel.writeInbound(client.encode(POSITION_LOOK, reply)));
		PlayerPositionLookPacket forwarded = client.readInbound(POSITION_LOOK);
		assertEquals(seat, forwarded.position());
	}

	private MutableVehicleMovePacket vehicleMove(Client client, Position target) {
		MutableVehicleMovePacket move = WirePackets.createPlayPacket(VEHICLE_MOVE, client.protocol);
		move.setPosition(target);
		move.setRotation(Rotation.zero());
		return move;
	}

	private void moveBoat(Client client, Position target) {
		assertTrue(client.channel.writeInbound(client.encode(VEHICLE_MOVE, vehicleMove(client, target))));
		client.readInbound(VEHICLE_MOVE);
	}

	private boolean ignoredVehicleMove(Client client, Position target) {
		MutableVehicleMovePacket move = vehicleMove(client, target);
		var event = new PacketReceiveEvent(client.user, move);
		PacketEventBus.dispatch(event);
		assertFalse(event.isCancelled());
		return client.user.meta().movement().ignoresMovement(move);
	}

	private Markers send(Client client, Server type, Packet packet) {
		assertTrue(client.channel.writeOutbound(client.encode(type, packet)));
		client.read(Server.BUNDLE_DELIMITER);
		Packet before = client.readFeedback(true);
		client.read(type);
		Packet after = client.readFeedback(true);
		client.read(Server.BUNDLE_DELIMITER);
		return new Markers(before, after);
	}

	private record Markers(Packet before, Packet after) {}
}

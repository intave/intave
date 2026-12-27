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

import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.dispatch.NativeTeleportFeedbackTest.Client;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.ClientboundVehicleMovePacket;
import de.jpx3.intave.packet.contract.mutable.MutableVehicleMovePacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.*;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.packet.contract.PacketType.Client.VEHICLE_MOVE;
import static org.junit.jupiter.api.Assertions.*;

class HorseSetbackTest {
	private static final Position START = new Position(0.5, 64, 0.5);
	private static final Rotation HORSE_ROTATION = new Rotation(45, 10);

	@Test
	void horseCanJumpToTheCeilingWithoutEnteringIt() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(777)) {
			mount(client);
			var movement = client.user.meta().movement();
			var ceiling = BlockShapes.cubeAt(0, 66, 0);
			var contact = new Position(0.5, 66 - (double) 1.6F, 0.9);
			var box = BoundingBox.fromPosition(client.user, movement, contact);
			assertFalse(ceiling.intersectsWith(box));
			assertTrue(ceiling.intersectsWith(box.offset(0, 0.01, 0)));
			assertEquals(1.3964844F, movement.width());
			movement.dismountRidingEntity("Test", false);
			assertTrue(ceiling.intersectsWith(BoundingBox.fromPosition(client.user, movement, contact)));
		}
	}

	@Test
	void onlyTheVehicleReplyConfirmsAMountedCorrection() throws Exception {
		for (int protocol : new int[]{768, 774, 777, 779}) {
			try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(protocol)) {
				feedback.register(new PacketLogging());
				client.linkMovementForwarding(feedback);
				mount(client);
				var movement = client.user.meta().movement();
				var horse = movement.vehicle();
				var target = PositionMoveRotation.withoutRotation(START, Motion.newEmpty());
				client.controller.movementCorrection(client.user, target);
				var before = client.readFeedback(false);
				ClientboundVehicleMovePacket correction = client.read(Server.VEHICLE_MOVE);
				assertEquals(new PositionAndRotation(START, HORSE_ROTATION), correction.positionAndRotation());
				var after = client.readFeedback(false);

				assertFalse(move(client, START));
				client.ack(before);
				movement.sentTeleportIdBefore = true;
				assertFalse(client.controller.confirmTeleport(client.user, START, Rotation.zero()));
				assertFalse(move(client, START.add(0, 0.2, 0)));
				assertTrue(movement.inRecovery);
				assertTrue(move(client, START));
				client.readInbound(VEHICLE_MOVE);
				client.ack(after);
				assertFalse(movement.inRecovery);
				assertSame(horse, movement.vehicle());
				assertEquals(START, movement.position());
				assertEquals(START, movement.verifiedLastPosition());
				assertEquals(Rotation.zero(), movement.rotation());
				assertTrue(client.controller.forwardMovementPackets(client.user));
				assertTrue(client.channel.outboundMessages().isEmpty());
				assertTrue(move(client, START.add(0, 0, 0.1)));
			}
		}
	}

	@Test
	void aRetryCannotFollowTheRiderOffTheHorse() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(777)) {
			client.linkMovementForwarding(feedback);
			mount(client);
			var movement = client.user.meta().movement();
			var target = PositionMoveRotation.withoutRotation(START, Motion.newEmpty());
			client.controller.movementCorrection(client.user, target);
			client.ack(client.readFeedback(false));
			ClientboundVehicleMovePacket first = client.read(Server.VEHICLE_MOVE);
			client.ack(client.readFeedback(false));
			client.ack(client.readFeedback(false));
			ClientboundVehicleMovePacket retry = client.read(Server.VEHICLE_MOVE);
			assertEquals(first.positionAndRotation(), retry.positionAndRotation());
			var late = client.readFeedback(false);

			movement.dismountRidingEntity("Test", false);
			assertTrue(client.controller.forwardMovementPackets(client.user));
			client.controller.movementCorrection(client.user, target);
			var walking = client.pending();
			client.ack(late);
			assertSame(walking, client.pending());
			assertTrue(walking.id().isPresent());
			assertTrue(movement.inRecovery);
		}
	}

	private void mount(Client client) {
		var movement = client.user.meta().movement();
		var type = new EntityTypeData("horse", HitboxSize.of(1.3964844F, 1.6F), 1, true, 11);
		movement.setVehicle(Entity.create(10, type, false, client.user.protocolVersion()));
		assertSame(movement.vehicle(), movement.mount());
		movement.setVerifiedLastPosition(START, "riding");
		movement.setPosition(START.add(0, 0.4, 0.2));
		movement.recordRiderPosition(HORSE_ROTATION);
	}

	private boolean move(Client client, Position position) {
		MutableVehicleMovePacket move = WirePackets.createPlayPacket(VEHICLE_MOVE, client.protocol);
		move.setPosition(position);
		move.setRotation(HORSE_ROTATION);
		return client.channel.writeInbound(client.encode(VEHICLE_MOVE, move));
	}
}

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

package de.jpx3.intave.check.movement.recording;

import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.block.cache.PlaybackBlockCacheView;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.check.movement.simulator.BoatSimulator;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.entity.size.HitboxSize;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.test.PhysicsTestRecorder;
import de.jpx3.intave.module.test.record.MaterialVariantStore;
import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.module.test.record.action.ClientTickEndAction;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerPositionLookPacket;
import de.jpx3.intave.packet.contract.mutable.MutableVehicleMovePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Input;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class VehicleRecordingTest {
	private static final Position START = new Position(0.5, 65, 0.5);
	private static final Rotation RIDER = new Rotation(73, -12);
	private static final Rotation VEHICLE = new Rotation(-35, 3);
	private final PhysicsTestRecorder recorder = new PhysicsTestRecorder();
	private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
	@TempDir Path directory;

	@BeforeEach
	void link() {
		linker.linkSubscriptionsIn(recorder);
	}

	@AfterEach
	void unlink() {
		linker.disable();
	}

	@Test
	void oneDrivingFrameKeepsTheRiderViewAndVehiclePosition() throws IOException {
		User user = riding(769, "oak_boat");
		var movement = user.meta().movement();
		movement.setBaseMotion(0, 0, 0.1);
		movement.recordRiderPosition(new Rotation(-34, 3));
		movement.input = new Input(true, true, true, false, false, false, true);
		look(user);
		Position target = START.add(0, -0.04, 0.1);
		drive(user, target);
		recorder.recordClientTickEnd(user, null);

		var recording = save(user);
		assertEquals(1, recording.frameCount());
		var frame = recording.frames().getFirst();
		assertEquals(target, frame.moveTo());
		assertEquals(RIDER, frame.rotateTo());
		assertEquals(Boolean.FALSE, frame.clientOnGround());
		assertEquals("oak_boat", frame.movementState().vehicle().toEntity().entityName());
		assertEquals(VEHICLE, frame.vehicle().rotation());
		assertEquals(new Rotation(-34, 3), frame.vehicle().start().rotation());
		assertEquals(new Motion(0, 0, 0.1), frame.vehicle().start().motion());
		assertEquals(Boolean.TRUE, frame.vehicle().riderOnGround());
		assertEquals(movement.input, frame.input());
		assertEquals(List.of(new ClientTickEndAction(1)), recording.actions());
		List<Integer> observed = new ArrayList<>();
		replay(recording, (tick, simulation, actual) -> {
			observed.add(tick);
			var replay = simulation.environment().user().meta().movement();
			assertSame(Simulators.BOAT, replay.simulator());
			assertEquals(RIDER, replay.rotation());
			assertEquals(VEHICLE, replay.vehicleRotation());
			assertEquals(movement.input, replay.input);
			assertEquals(0.1, actual.motionZ, 1E-10);
			assertEquals(-0.04, actual.motionY, 1E-10);
		});
		assertEquals(List.of(0), observed);
	}

	@Test
	void boatReplaysWaterAndBlockChangesFromTheLookSnapshot() throws IOException {
		User user = riding(769, "oak_boat");
		var water = MovementRecording.loadFrom(Resources.resourceFromJarOrTestBuild(
			"physics_test_runs/blocks/honeyblock/honey_in_water.ptr"));
		Fluids.overrideFluids(water.fluids());
		int variant = water.fluids().get(Material.WATER).entrySet().stream()
			.filter(entry -> entry.getValue().isSource()).findFirst().orElseThrow().getKey();
		var cache = (PlaybackBlockCacheView) user.blockCache();
		var block = new BlockPosition(0, 65, 0);
		var source = MaterialVariantStore.of(Material.WATER, variant);
		Position surface = START.add(0, 0.5, 0);
		user.meta().movement().setPosition(surface);
		cache.updateBlocks(Map.of(block, source));
		look(user);
		drive(user, surface);
		recorder.recordClientTickEnd(user, null);
		cache.updateBlocks(Map.of(block, MaterialVariantStore.air()));
		look(user);
		drive(user, surface);

		var recording = save(user);
		assertEquals(source, recording.frames().getFirst().blocks().get(block));
		assertEquals(MaterialVariantStore.air(), recording.frames().getLast().blocks().get(block));
		assertTrue(recording.fluids().get(Material.WATER).get(variant).isSource());
		List<BoatSimulator.Status> observed = new ArrayList<>();
		replay(recording, (tick, simulation, actual) -> observed.add(simulation.environment().boatStatus()));
		assertEquals(List.of(BoatSimulator.Status.IN_WATER, BoatSimulator.Status.IN_AIR), observed);
	}

	@Test
	void analogHorseSteeringAndChargedJumpShareTheLookTick() throws IOException {
		User user = riding(767, "Horse");
		Packet jump = roundTrip(SERVERBOUND, ENTITY_ACTION_IN, 767, buffer -> {
			ByteBufStreamCodecs.VARINT.encode(buffer, user.player().getEntityId());
			ByteBufStreamCodecs.VARINT.encode(buffer, 5);
			ByteBufStreamCodecs.VARINT.encode(buffer, 83);
		});
		receive(user, jump);
		for (int tick = 0; tick < 2; tick++) {
			look(user);
			Packet steering = roundTrip(SERVERBOUND, PLAYER_INPUT, 767,
				buffer -> buffer.writeFloat(-0.98F).writeFloat(0.98F).writeByte(1));
			receive(user, steering);
			drive(user, START.add(0, 0, (tick + 1) * 0.1));
		}
		var recording = save(user);
		assertEquals(2, recording.frameCount());
		var first = recording.frames().getFirst();
		assertNull(first.clientOnGround());
		assertEquals(83, first.vehicle().jumpCharge());
		assertNull(recording.frames().getLast().vehicle().jumpCharge());
		assertEquals(-0.98F, first.vehicle().strafe());
		assertEquals(0.98F, first.vehicle().forward());
		assertTrue(first.input().jumpKey());
		List<Long> observed = new ArrayList<>();
		replay(recording, (tick, simulation, actual) -> {
			var replay = simulation.environment().user().meta().movement();
			observed.add(replay.currentTick());
			assertEquals("Horse", replay.vehicle().entityName());
			assertTrue(replay.legacyVehicleKeyInput);
			assertTrue(replay.clientPressedJump);
			assertEquals(1, simulation.configuration().forward());
			assertEquals(-1, simulation.configuration().strafe());
			assertEquals(0.1, actual.motionZ, 1E-10);
		});
		assertEquals(2, observed.size());
		assertEquals(1, observed.getLast() - observed.getFirst());
	}

	@Test
	void passengersFollowEntityUpdatesWithoutSimulatingOrConsumingAnExtraTick() throws IOException {
		User user = riding(769, "camel");
		var movement = user.meta().movement();
		var connection = user.meta().connection();
		int rider = user.player().getEntityId();
		connection.noteMount(99, 42);
		connection.noteMount(rider, 42);
		look(user);
		recorder.recordClientTickEnd(user, null);
		movement.vehicle().setPosition(1, 65, 1);
		movement.setPosition(1, 65, 1);
		look(user);
		recorder.recordClientTickEnd(user, null);
		connection.noteDismount(99);
		look(user);
		drive(user, new Position(1, 65, 1.1));
		recorder.recordClientTickEnd(user, null);
		drive(user, new Position(1, 65, 1.2));

		var recording = save(user);
		assertEquals(4, recording.frameCount());
		assertFalse(recording.frames().get(1).vehicle().driving());
		assertEquals(1, recording.frames().get(1).vehicle().seatIndex());
		assertEquals(0, recording.frames().get(2).vehicle().seatIndex());
		assertEquals(new Position(1, 65, 1), recording.frames().get(1).moveTo());
		assertNull(recording.frames().get(3).vehicle().riderOnGround());
		List<Integer> observed = new ArrayList<>();
		replay(recording, (tick, simulation, actual) -> {
			observed.add(tick);
			var replay = simulation.environment().user();
			assertEquals(List.of(replay.player().getEntityId()), replay.meta().connection().sittingOn(42));
			assertEquals("camel", replay.meta().movement().vehicle().entityName());
			assertEquals(0.1, actual.motionZ, 1E-10);
		});
		assertEquals(List.of(2, 3), observed);
	}

	@Test
	void legacyPassiveRideReplaysWithoutAnyDrivingPackets() throws IOException {
		User user = riding(47, "Minecart");
		look(user);
		look(user);
		var recording = save(user);
		assertEquals(2, recording.frameCount());
		replay(recording, (tick, simulation, actual) -> fail("Passive passenger was simulated"));
	}

	@Test
	void walkingMountSwitchAndDismountKeepSeparateMovementHistories() throws IOException {
		User user = riding(769, "oak_boat");
		var movement = user.meta().movement();
		var boat = movement.vehicle();
		movement.restoreRecordedVehicle(null);
		walk(user, START);
		movement.restoreRecordedVehicle(boat);
		look(user);
		drive(user, START.add(0, -0.04, 0));
		recorder.recordClientTickEnd(user, null);
		movement.restoreRecordedVehicle(new Entity(77,
			new EntityTypeData("strider", HitboxSize.of(0.9F, 1.7F), 10, true, 0), false));
		user.meta().connection().noteMount(user.player().getEntityId(), 77);
		look(user);
		drive(user, START.add(0.1, -0.04, 0));
		recorder.recordClientTickEnd(user, null);
		movement.restoreRecordedVehicle(null);
		walk(user, START.add(0.1, -0.04, 0));
		var recording = save(user);
		assertEquals(4, recording.frameCount());
		assertNull(recording.frames().getFirst().vehicle());
		assertNull(recording.frames().getLast().vehicle());
		List<String> observed = new ArrayList<>();
		replay(recording, (tick, simulation, actual) -> {
			var replay = simulation.environment().user();
			var current = replay.meta().movement();
			observed.add(current.isInVehicle() ? current.vehicle().entityName() : "walking");
			if (tick == 3) {
				assertSame(Simulators.PLAYER, current.simulator());
				assertNull(replay.meta().connection().vehicleOf(replay.player().getEntityId()));
				assertEquals(Rotation.zero(), current.vehicleRotation());
				assertEquals(Motion.newEmpty(), current.mutableBaseMotionCopy());
			}
		});
		assertEquals(List.of("oak_boat", "strider", "walking"), observed);
	}

	@Test
	void repeatedDrivingTicksCarryMomentumAndKeepTheTickEndBoundaries() throws IOException {
		User user = riding(769, "oak_boat");
		double y = START.getY();
		for (int i = 1; i <= 24; i++) {
			look(user);
			y -= i * (double) 0.04F;
			drive(user, new Position(START.getX(), y, START.getZ()));
			recorder.recordClientTickEnd(user, null);
		}
		var recording = save(user);
		List<Long> observed = new ArrayList<>();
		replay(recording, (tick, simulation, actual) -> {
			var current = simulation.environment().user().meta().movement();
			observed.add(current.currentTick());
			assertEquals(actual.motionY, simulation.offsetMotion().motionY, 1E-7);
		});
		assertEquals(24, observed.size());
		assertEquals(23, observed.getLast() - observed.getFirst());
	}

	@Test
	void ignoresCorrectionsAndDoesNotPairAcrossTickEnds() throws IOException {
		User user = riding(768, "bamboo_raft");
		look(user);
		MutableVehicleMovePacket echo = WirePackets.createPlayPacket(VEHICLE_MOVE, 768);
		echo.setPosition(START.add(30, 0, 20));
		echo.setRotation(VEHICLE.copy());
		user.meta().movement().ignoreMovement(echo, MovementMetadata.IgnoredMovement.FORWARD);
		receive(user, echo);
		recorder.recordClientTickEnd(user, null);
		drive(user, START);
		var recording = save(user);
		assertEquals(2, recording.frameCount());
		assertFalse(recording.frames().getFirst().vehicle().driving());
		assertTrue(recording.frames().getLast().vehicle().driving());
		assertNull(recording.frames().getLast().clientOnGround());
	}

	private void replay(MovementRecording recording, MovementRecordingPhysicsTests.MovementObserver observer) {
		MovementRecordingPhysicsTests.preparePhysicsTestRuntime(recording);
		MovementRecordingPhysicsTests.processRecording("ride.ptr", recording, recording.actionsForReplay(), observer);
	}

	private void receive(User user, Packet packet) {
		PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
	}

	private void walk(User user, Position position) {
		MutablePlayerPositionLookPacket move = WirePackets.createPlayPacket(POSITION_LOOK, user.protocolVersion());
		move.setPosition(position);
		move.setRotation(Rotation.zero());
		move.setOnGround(false);
		receive(user, move);
		recorder.recordClientTickEnd(user, null);
	}

	private User riding(int protocol, String name) {
		var source = MovementRecording.create(protocol, MinecraftVersions.VER1_21_4);
		User user = MovementRecordingPhysicsTests.createReplayUser(source, new PlaybackBlockCacheView(source), START);
		var entity = new Entity(42, new EntityTypeData(name, HitboxSize.of(1.375F, 0.5625F), 1,
			!name.endsWith("boat"), 0), false);
		entity.setPosition(START.getX(), START.getY(), START.getZ());
		user.meta().connection().noteMount(user.player().getEntityId(), entity.entityId());
		user.meta().movement().restoreRecordedVehicle(entity);
		recorder.setRecordingStatus(user, true);
		return user;
	}

	private void look(User user) {
		Packet look = roundTrip(SERVERBOUND, LOOK, user.protocolVersion(),
			buffer -> buffer.writeFloat(RIDER.yaw()).writeFloat(RIDER.pitch()).writeByte(1));
		user.meta().movement().setRotation(RIDER);
		receive(user, look);
	}

	private void drive(User user, Position position) {
		MutableVehicleMovePacket move = WirePackets.createPlayPacket(VEHICLE_MOVE, user.protocolVersion());
		move.setPosition(position);
		move.setRotation(VEHICLE.copy());
		if (move.hasOnGround()) move.setOnGround(false);
		receive(user, move);
		var movement = user.meta().movement();
		movement.setPosition(position);
		movement.setVerifiedLastPosition(position, "Driving");
		movement.recordRiderPosition(VEHICLE);
	}

	private MovementRecording save(User user) throws IOException {
		recorder.setRecordingStatus(user, false);
		var file = directory.resolve("ride.ptr").toFile();
		recorder.saveRecordingDataTo(user, file);
		return MovementRecording.loadFrom(Resources.resourceFromFile(file));
	}
}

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

import de.jpx3.intave.check.movement.update.SetOrAddMotion;
import de.jpx3.intave.module.test.record.action.MotionChange;
import de.jpx3.intave.module.tracker.entity.HorseEntity;
import de.jpx3.intave.block.cache.PlaybackBlockCacheView;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.check.movement.config.MovementConfiguration;
import de.jpx3.intave.check.movement.simulator.BoatSimulator;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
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
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.HitboxSize;
import de.jpx3.intave.share.Input;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.version.MinecraftVersions;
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
import static de.jpx3.intave.version.ProtocolVersions.*;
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
	void boatsKeepSmallVelocitiesBeforeTravelWhilePlayersClampThem() {
		for (int protocol : List.of(VER_1_9, VER_1_12_2, VER_1_16_4, VER_1_21, VER_26_2, VER_26_3, VER_26_4_1)) {
			User user = riding(protocol, "oak_boat");
			var movement = user.meta().movement();
			Motion coasting = new Motion(0.001, -0.002, 0.001);
			assertEquals(coasting, Simulators.BOAT.simulatePreTick(user, coasting, movement.mutableView()), "Boat " + protocol);
			assertEquals(Motion.newEmpty(), Simulators.PLAYER.simulatePreTick(user, coasting, movement.mutableView()));
		}
	}

	@Test
	void gravityAndIndependentPaddleKeysHaveSeparateProtocolBoundaries() {
		for (int protocol : List.of(VER_1_20_3, VER_1_20_5, VER_1_21, VER_1_21_2, VER_26_2, VER_26_3, VER_26_4)) {
			User user = riding(protocol, "oak_boat");
			var movement = user.meta().movement();
			movement.setBoatStatus(BoatSimulator.Status.IN_AIR);
			movement.recordRiderPosition(Rotation.zero());
			movement.boatInput = new Input(true, true, false, false, false, false, false);
			var tick = Simulators.BOAT.simulateTick(user, Motion.newEmpty(), movement.mutableView(), MovementConfiguration.blank());
			assertEquals(protocol >= VER_1_20_5 ? -0.04D : -0.04F, tick.offsetMotion().motionY(), "Gravity " + protocol);
			assertEquals(protocol >= VER_1_21_2 ? 0.04F - 0.005F : 0.0F, tick.offsetMotion().motionZ(), "Paddles " + protocol);
			user.meta().protocol().setInputPacketsAvailable(false);
			var analog = Simulators.BOAT.simulateTick(user, Motion.newEmpty(), movement.mutableView(), MovementConfiguration.blank());
			assertEquals(0, analog.offsetMotion().motionZ());
		}
	}

	@Test
	void tinyUnblockedTravelKeepsItsVelocityEvenWhenThePositionDoesNotChange() {
		for (int protocol : List.of(VER_1_13_2, VER_1_14, VER_1_16_4, VER_1_21, VER_1_21_2, VER_26_4)) {
			User user = riding(protocol, "oak_boat");
			var environment = user.meta().movement().mutableView();
			environment.setBoatStatus(BoatSimulator.Status.IN_AIR);
			double gravity = protocol >= VER_1_20_5 ? 0.04D : 0.04F;
			Motion velocity = new Motion(1.0 / 4096, gravity, 0);
			var config = MovementConfiguration.blank();
			var tick = Simulators.BOAT.simulateTick(user, velocity, environment, config);
			double coast = 0.9F / 4096;
			boolean skipped = protocol >= VER_1_14 && protocol < VER_1_21_2;
			assertEquals(skipped ? 0 : coast, tick.offsetMotion().motionX(), "Travel " + protocol);
			environment.setSimulationResult(tick.result());
			Motion next = Simulators.BOAT.simulateAfterTick(user, environment, config, START, tick.offsetMotion());
			assertEquals(coast, next.motionX(), "Velocity " + protocol);
		}
	}

	@Test
	void boatSteeringUsesTheClientsSineTableIndex() {
		for (int protocol : List.of(VER_1_21_9, VER_1_21_11, VER_26_2, VER_26_3, VER_26_4, VER_26_4_1)) {
			User user = riding(protocol, "oak_boat");
			var movement = user.meta().movement();
			movement.setBoatStatus(BoatSimulator.Status.IN_AIR);
			// The long turn crosses a float-index boundary and then a rounding boundary.
			movement.recordRiderPosition(new Rotation(-168.75F, 0));
			var forward = MovementConfiguration.blank().withForward(1);
			var first = Simulators.BOAT.simulateTick(user, Motion.newEmpty(), movement.mutableView(), forward);
			int index = protocol < VER_1_21_11 ? 30719 : 30720;
			assertEquals((float) Math.sin(index * Math.PI / 32768) * 0.04F, first.offsetMotion().motionX());
			movement.recordRiderPosition(new Rotation(-393.75F, 0));
			var second = Simulators.BOAT.simulateTick(user, Motion.newEmpty(), movement.mutableView(), forward);
			index = protocol >= VER_1_21_11 && protocol < VER_26_4 ? 6143 : 6144;
			assertEquals((float) Math.sin(index * Math.PI / 32768) * 0.04F, second.offsetMotion().motionX());
		}
	}

	@Test
	void predictedVehiclesNormalizeShallowCurrentsAndPlayersRetainTheAverage() {
		for (int protocol : List.of(VER_1_13, VER_1_14, VER_1_16_4, VER_1_17, VER_1_21_11, VER_26_1_1, VER_26_2, VER_26_3, VER_26_4)) {
			User user = boatInCurrent(protocol);
			var hull = new BoundingBox(0, 65.75, 0, 1, 66.3125, 1);
			for (var simulator : List.of(Simulators.BOAT, Simulators.MOUNT, Simulators.HORSE, Simulators.PLAYER)) {
				var environment = user.meta().movement().mutableView();
				environment.setSimulator(simulator);
				Motion current = Motion.newEmpty();
				assertTrue(user.fluidflow().applyWaterFlowTo(user, environment, current, hull));
				// 26.4 applies the minimum after combining fluid impulses in BaseSimulator.
				double expected = protocol >= VER_26_4 ? (8.0F / 9.0F - 0.75D) * 0.014 : 0.0045;
				if (simulator == Simulators.BOAT || simulator == Simulators.MOUNT) {
					expected = 0.014;
				}
				assertEquals(expected, current.motionX(), protocol < VER_1_17 ? 1.0E-9 : 1.0E-12, "Current " + protocol);
			}
		}
	}

	@Test
	void waterAboveFillsTheLowerBlockStartingWith1_14() {
		for (int protocol : List.of(VER_1_13_2, VER_1_14, VER_1_21_11, VER_26_4)) {
			User user = boatInCurrent(protocol);
			var cache = (PlaybackBlockCacheView) user.blockCache();
			cache.updateBlocks(Map.of(new BlockPosition(0, 66, 0), MaterialVariantStore.of(Material.WATER, 0)));
			var layer = new BoundingBox(0, 65.9, 0, 1, 66, 1);
			var current = Motion.newEmpty();
			boolean wet = user.fluidflow().applyWaterFlowTo(user, user.meta().movement().mutableView(), current, layer);
			assertEquals(protocol >= VER_1_14, wet);
			assertEquals(wet ? 0.014 : 0, current.motionX(), 1.0E-9);
		}
	}

	@Test
	void theCurrentAccumulatorIgnoresWeakFlowBeforeNormalizing() {
		for (int protocol : List.of(VER_1_21_11, VER_26_1_1, VER_26_3, VER_26_4)) {
			User user = boatInCurrent(protocol);
			for (double depth : new double[]{0.003, 0.0032}) {
				double bottom = 65.0 + Fluids.water(0).height() - depth;
				var hull = new BoundingBox(0, bottom, 0, 1, bottom + 0.5625, 1);
				var current = Motion.newEmpty();
				assertTrue(user.fluidflow().applyWaterFlowTo(user, user.meta().movement().mutableView(), current, hull));
				boolean ignored = protocol >= VER_26_1_1 && depth == 0.003;
				assertEquals(ignored ? 0 : 0.014, current.motionX(), 1.0E-12, "Current " + protocol);
			}
		}
	}

	private User boatInCurrent(int protocol) {
		var source = MovementRecording.create(protocol, MinecraftVersions.VER26_3);
		source.fluids().put(Material.WATER, Map.of(0, Fluids.water(0), 1, Fluids.water(1)));
		User user = riding(source, "oak_boat");
		var cache = (PlaybackBlockCacheView) user.blockCache();
		cache.updateBlocks(Map.of(
			new BlockPosition(0, 65, 0), MaterialVariantStore.of(Material.WATER, 0),
			new BlockPosition(1, 65, 0), MaterialVariantStore.of(Material.WATER, 1)
		));
		return user;
	}

	@Test
	void aShapeRoundsTinyBoatTravelWithoutCreatingAWallContact() {
		for (int protocol : List.of(VER_1_14, VER_1_17_1, VER_1_18, VER_1_20_5, VER_1_21, VER_26_3, VER_26_4)) {
			checkBoatContact(protocol);
		}
	}

	private void checkBoatContact(int protocol) {
		var source = MovementRecording.create(protocol, MinecraftVersions.VER26_3);
		source.collisionShapes().put(Material.STONE, Map.of(0, BlockShapes.originCube()));
		User user = riding(source, "oak_boat");
		var cache = (PlaybackBlockCacheView) user.blockCache();
		var environment = user.meta().movement().mutableView();
		environment.setBoundingBox(new BoundingBox(0, 65, 0, 1, 65.5625, 1));
		double tiny = Math.nextDown(1.0E-7);
		var free = user.collider().collide(user, environment, new Motion(tiny, -0.04, 0.1), 0.5, 65, 0.5, false);
		assertEquals(tiny, free.offsetMotion().motionX());
		cache.updateBlocks(Map.of(new BlockPosition(0, 64, 0), MaterialVariantStore.of(Material.STONE, 0)));
		for (double x : new double[]{-tiny, tiny, 1.0E-7, -1.0E-7}) {
			var grounded = user.collider().collide(user, environment, new Motion(x, -0.04, 0.1), 0.5, 65, 0.5, false);
			assertTrue(grounded.onGround());
			assertFalse(grounded.collidedHorizontally());
			assertEquals(protocol < VER_1_18 && Math.abs(x) == tiny, grounded.resetMotionX());
			assertEquals(x, grounded.actualMotion().motionX());
			assertEquals(Math.abs(x) == tiny ? 0 : x, grounded.offsetMotion().motionX());
		}
		cache.updateBlocks(Map.of(new BlockPosition(1, 65, 0), MaterialVariantStore.of(Material.STONE, 0)));
		double contact = 1.0E-5F;
		for (double x : new double[]{Math.nextDown(contact), contact}) {
			var wall = user.collider().collide(user, environment, new Motion(x, 0, 0), 0.5, 65, 0.5, false);
			assertEquals(0, wall.offsetMotion().motionX());
			assertEquals(x == contact, wall.collidedHorizontally());
			assertEquals(protocol < VER_1_18 || x == contact, wall.resetMotionX());
		}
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
	void recordingPreservesTheMountSeparatelyFromItsRider() throws IOException {
		User user = riding(VER_26_3, "Mule");
		var movement = user.meta().movement();
		var mule = assertInstanceOf(HorseEntity.class, movement.vehicle());
		assertSame(mule, movement.mount());
		mule.attributes().modifyBaseValue(AttributeType.MOVEMENT_SPEED, 0.3125D);
		mule.setNoGravity(true);
		mule.onRiderJump(45, false);
		mule.finishMove(true, true);
		var capture = recorder.beginVelocity(user, new Motion(0, 0.35, 0), SetOrAddMotion.Mode.REPLACE);
		look(user);
		drive(user, START.add(0, 0.35, 0));
		recorder.completeVelocity(capture);
		recorder.recordClientTickEnd(user, null);

		var recording = save(user);
		var restored = assertInstanceOf(HorseEntity.class, recording.frames().getFirst().movementState().vehicle().toEntity());
		assertNotSame(mule, restored);
		assertEquals(0.3125D, restored.attributes().movementSpeed());
		assertTrue(restored.noGravity());
		assertEquals(0.6F, restored.jumpCharge(true), 1.0E-6F);
		MotionChange velocity = recording.actionsForReplay().stream().filter(MotionChange.class::isInstance)
			.map(MotionChange.class::cast).findFirst().orElseThrow();
		assertTrue(velocity.ofVehicle());
		assertEquals(SetOrAddMotion.Mode.REPLACE, velocity.mode());
		assertEquals(0.35, velocity.motion().motionY());
	}

	@Test
	void legacyFramesWithoutMountStateKeepAnalogSteeringAndJumpOnTheLookTick() throws IOException {
		var type = new EntityTypeData("Horse", HitboxSize.of(1.4F, 1.6F), 1, true, 0);
		var source = MovementRecording.create(767, MinecraftVersions.VER1_21_4);
		User user = riding(source, new Entity(42, type, false));
		Packet jump = roundTrip(SERVERBOUND, ENTITY_ACTION_IN, 767, buffer -> {
			ByteBufStreamCodecs.VARINT.encode(buffer, user.entityId());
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
			assertNull(replay.mount());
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
	void recordedHorseUsesThePreviousLookTicksAnalogSteering() throws IOException {
		User user = riding(767, "Horse");
		for (int tick = 0; tick < 3; tick++) {
			look(user);
			float forward = tick == 0 ? 0.98F : -0.98F;
			receive(user, roundTrip(SERVERBOUND, PLAYER_INPUT, 767,
				buffer -> buffer.writeFloat(-forward).writeFloat(forward).writeByte(0)));
			drive(user, START.add(0, 0, (tick + 1) * 0.1));
		}

		List<Integer> forwardKeys = new ArrayList<>();
		List<Integer> strafeKeys = new ArrayList<>();
		replay(save(user), (tick, simulation, actual) -> {
			var environment = simulation.environment();
			assertInstanceOf(HorseEntity.class, environment.vehicle());
			assertSame(environment.vehicle(), environment.mount());
			assertSame(Simulators.MOUNT, environment.simulator());
			forwardKeys.add(simulation.configuration().forward());
			strafeKeys.add(simulation.configuration().strafe());
		});
		assertEquals(List.of(0, 1, -1), forwardKeys);
		assertEquals(List.of(0, -1, 1), strafeKeys);
	}

	@Test
	void passengersFollowEntityUpdatesWithoutSimulatingOrConsumingAnExtraTick() throws IOException {
		User user = riding(769, "camel");
		var movement = user.meta().movement();
		var connection = user.meta().connection();
		int rider = user.entityId();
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
			assertEquals(List.of(replay.entityId()), replay.meta().connection().sittingOn(42));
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
		user.meta().connection().noteMount(user.entityId(), 77);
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
				assertNull(replay.meta().connection().vehicleOf(replay.entityId()));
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
		return riding(MovementRecording.create(protocol, MinecraftVersions.VER1_21_4), name);
	}

	private User riding(MovementRecording source, String name) {
		var type = new EntityTypeData(name, HitboxSize.of(1.375F, 0.5625F), 1, !name.endsWith("boat"), 0);
		return riding(source, Entity.create(42, type, false, source.clientProtocolVersion()));
	}

	private User riding(MovementRecording source, Entity entity) {
		User user = MovementRecordingPhysicsTests.createReplayUser(source, new PlaybackBlockCacheView(source), START);
		entity.setPosition(START.getX(), START.getY(), START.getZ());
		user.meta().connection().noteMount(user.entityId(), entity.entityId());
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

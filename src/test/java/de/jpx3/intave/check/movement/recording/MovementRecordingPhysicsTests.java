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

import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.block.cache.PlaybackBlockCacheView;
import de.jpx3.intave.block.collision.modifier.CollisionModifiers;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.physics.BlockPhysics;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.tick.piston.PistonTick;
import de.jpx3.intave.block.shape.resolve.DenyShapeResolverPipeline;
import de.jpx3.intave.block.shape.resolve.DrillResolver;
import de.jpx3.intave.block.variant.BlockVariantRegister;
import de.jpx3.intave.check.movement.environment.MovementCharacteristics;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.environment.PostTickSimulation;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.check.movement.evaluation.DefaultSimulationEvaluator;
import de.jpx3.intave.check.movement.search.SimulationSearch;
import de.jpx3.intave.check.movement.search.ThreeTickSimulationSearch;
import de.jpx3.intave.check.movement.simulator.Simulation;
import de.jpx3.intave.check.movement.simulator.Simulator;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.check.movement.update.SetOrAddMotion;
import de.jpx3.intave.check.movement.update.PistonActionUpdate;
import de.jpx3.intave.check.movement.update.Reduce;
import de.jpx3.intave.check.movement.update.ShulkerBoxActionUpdate;
import de.jpx3.intave.item.ItemEnchantments;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.test.record.MaterialVariantStore;
import de.jpx3.intave.module.test.record.MoveFrame;
import de.jpx3.intave.module.test.record.MovementFrameState;
import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.module.test.record.TickRange;
import de.jpx3.intave.module.test.record.VehicleFrame;
import de.jpx3.intave.module.test.record.action.*;
import de.jpx3.intave.player.effect.Effect;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.player.attribute.Attribute;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.player.collider.Colliders;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.*;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.test.MockEmptyInventory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.AbilityMetadata;
import de.jpx3.intave.user.meta.InventoryMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import io.netty.buffer.Unpooled;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static de.jpx3.intave.check.movement.environment.MoveMetric.*;
import static de.jpx3.intave.check.movement.search.PostTickMotionType.SENT_OFFSET_MOTION;
import static de.jpx3.intave.math.MathHelper.formatDouble;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setOffhandItem;
import static de.jpx3.intave.version.ProtocolVersions.*;
import static org.junit.jupiter.api.Assertions.*;

final class MovementRecordingPhysicsTests {
	private static final double DIVERGED_MOTION_DISTANCE = 0.01;

	@FunctionalInterface
	interface MovementObserver {
		void observe(int tick, Simulation simulation, Motion actualMotion);
	}

	@BeforeAll
	static void setup() {
		System.out.println("--------------------------------");
		System.out.println("Movement recording physics tests");
		System.out.println("--------------------------------");
		System.out.println();
	}

	@Test
	void simulationProcessorProcessesAllRecordedMovements() throws IOException {
		List<Path> recordingPaths = findMovementRecordings();
		assertFalse(recordingPaths.isEmpty(), "No movement recordings were found");

		for (Path recordingPath : recordingPaths) {
			String fileName = recordingPath.getFileName().toString();
			if (fileName.startsWith("_")) {
				System.out.println("[SKIPPED] " + recordingPath);
				continue;
			}
			processRecordingResource(resourcePathOf(recordingPath));
		}
	}

	@Test
	void elytraFireworksWaterRecording() throws IOException {
		processRecordingResource(
			"physics_test_runs/pose/elytra/elytra_fireworks_water.ptr"
		);
	}

	@Test
	void sneakJumpKeepsForwardMotionAtTheEdge() throws IOException {
		List<Integer> checked = new ArrayList<>();
		processRecordingResource("physics_test_runs/casual/sneak_jump_from_ledge.ptr", (tick, simulation, actual) -> {
			if (tick == 24) {
				var environment = simulation.environment();
				assertTrue(environment.onGround());
				assertTrue(environment.isSneaking());
				assertTrue(simulation.configuration().isJumping());
				assertEquals(0.42F, actual.motionY(), 1.0E-7);
				assertEquals(0.215859, actual.motionZ(), 1.0E-6);
				assertFalse(simulation.result().edgeSneak());
				assertEquals(actual.motionZ(), simulation.offsetMotion().motionZ(), 1.0E-7);

				User user = environment.user();
				var walking = user.collider().collide(user, environment, new Motion(0, 0, actual.motionZ()),
					environment.verifiedLastPositionX(), environment.verifiedLastPositionY(), environment.verifiedLastPositionZ(), false);
				assertTrue(walking.edgeSneak());
				assertEquals(0.015859, walking.offsetMotion().motionZ(), 1.0E-6);
				checked.add(tick);
			} else if (tick == 25) {
				assertEquals(actual.motionZ(), simulation.offsetMotion().motionZ(), 1.0E-7);
				checked.add(tick);
			}
		});
		assertEquals(List.of(24, 25), checked);
	}

	@Test
	void minimumScaleStairs() throws IOException {
		List<Integer> checked = new ArrayList<>();
		processRecordingResource("physics_test_runs/attributes/minimum_scale_stairs_26.3.ptr", (tick, simulation, actual) -> {
			if (tick == 32 || tick == 34 || tick == 170) {
				var environment = simulation.environment();
				assertEquals(0.6F / 16, environment.width());
				assertEquals(actual.motionY(), simulation.offsetMotion().motionY(), 1.0E-6);
				if (tick == 170) {
					assertTrue(simulation.result().edgeSneak());
					assertEquals(actual.motionX(), simulation.offsetMotion().motionX(), 1.0E-6);
				}
				checked.add(tick);
			}
		});
		assertEquals(List.of(32, 34, 170), checked);
	}

	@Test
	void highSlownessKeepsForwardInputStationary() throws IOException {
		// This short 26.3 capture ends inside the aggregate replay's warm-up period.
		List<Integer> checked = new ArrayList<>();
		processRecordingResource("physics_test_runs/attributes/strong_slowness.ptr", (tick, simulation, actual) -> {
			assertEquals(1, simulation.configuration().forward());
			assertEquals(0.0, actual.horizontalLength());
			assertEquals(0.0, simulation.offsetMotion().horizontalLength(), "Horizontal motion at tick " + tick);
			checked.add(tick);
		});
		assertEquals(List.of(1, 2, 3), checked);
	}

	@Test
	void flying2Recording() throws IOException {
		processRecordingResource(
			"physics_test_runs/attributes/flying_2.ptr"
		);
	}

	@Test
	void flying3Recording() throws IOException {
		processRecordingResource(
			"physics_test_runs/attributes/flying_3.ptr"
		);
	}

	@Test
	void flying4Recording() throws IOException {
		processRecordingResource(
			"physics_test_runs/attributes/flying_4.ptr"
		);
	}

	@Test
	void woodenSwordBlockingRecording() throws IOException {
		processRecordingResource(
			"physics_test_runs/use/sword_1.8on1.8.ptr"
		);
		processRecordingResource(
			"physics_test_runs/use/sword_1.8on1.8_2.ptr"
		);
	}

	@Test
	@Disabled("The no-slow recording is marked as skipped by its leading underscore")
	void legacyEatThenSwordNoSlowRecordingIsRejected() {
		AssertionError failure = assertThrows(
			AssertionError.class,
			() -> processRecordingResource(
				"physics_test_runs/use/_no_slow_eat_then_sword_1.8on1.8.ptr"
			)
		);
		assertTrue(
			failure.getMessage().contains("tick 25"),
			"Expected the first no-slow divergence at tick 25, got: "
				+ failure.getMessage()
		);
	}

	@Test
	void recordedGlidingStateSelectsElytra() {
		MovementRecording recording = MovementRecording.create(
			VER_1_21_2,
			MinecraftVersions.VER1_21_4
		);
		Position position = new Position(0, 50, 0);
		Rotation rotation = Rotation.zero();
		recording.insertFrame(
			BoundingBox.empty(),
			Input.none(),
			position,
			rotation,
			new MockFullBlockStaticPlane(),
			true
		);
		MoveFrame frame = recording.frames().get(0);
		preparePhysicsTestRuntime(recording);

		PlaybackBlockCacheView blockCache = new PlaybackBlockCacheView(recording);
		blockCache.updateBlocks(frame.blocks());
		World world = createReplayWorld();
		AtomicReference<Location> currentLocation = new AtomicReference<>(
			locationOf(world, position, rotation)
		);
		User user = createReplayUser(recording, blockCache, world, currentLocation);
		MovementMetadata metadata = user.meta().movement();

		metadata.gliding = frame.gliding();
		seedInitialMovementState(user, metadata, position, rotation);

		assertEquals(Pose.STANDING, metadata.pose());
		assertSame(Simulators.ELYTRA, Simulators.selectFor(metadata));

		metadata.tickComplete(true, true, true);

		assertEquals(Pose.FALL_FLYING, metadata.pose());

		metadata.gliding = false;
		metadata.updateMovement(position, rotation);

		assertEquals(Pose.FALL_FLYING, metadata.pose());
		assertSame(Simulators.PLAYER, Simulators.selectFor(metadata));

		metadata.tickComplete(true, true, true);

		assertEquals(Pose.STANDING, metadata.pose());
	}

	@Test
	void clientWireReplayUsesFullInputsFromSupportedClientsOnAnyBackend() {
		for (MinecraftVersion server : new MinecraftVersion[]{
			new MinecraftVersion("1.8.8"), MinecraftVersions.VER1_21_2, MinecraftVersions.VER1_21_3
		}) {
			for (int client : new int[]{VER_1_21, VER_1_21_2, VER_26_3}) {
				assertReplayInputs(MovementRecording.create(client, server), client >= VER_1_21_2);
			}
		}
	}

	@Test
	void olderCapturesUseTheRecordedBackendToDetermineAvailableKeys() {
		MovementRecording legacyBackend = MovementRecording.loadFrom(Resources.resourceFromJarOrTestBuild(
			"physics_test_runs/use/eat_then_sword_26.3_on_1.8.ptr"));
		MovementRecording modernBackend = MovementRecording.loadFrom(Resources.resourceFromJarOrTestBuild(
			"physics_test_runs/pose/elytra/elytra_jump.ptr"));
		assertFalse(legacyBackend.clientWireMovement());
		assertFalse(modernBackend.clientWireMovement());
		assertReplayInputs(legacyBackend, false);
		assertReplayInputs(modernBackend, true);
	}

	private static void assertReplayInputs(MovementRecording recording, boolean fullInputs) {
		MinecraftVersion.setCurrent(recording.serverVersion());
		World world = createReplayWorld();
		User user = createReplayUser(recording, new PlaybackBlockCacheView(recording), world,
			new AtomicReference<>(new Location(world, 0, 64, 0)));
		try {
			Input input = new Input(true, false, true, false, true, true, true);
			applyInputsForTick(user, input);
			assertEquals(fullInputs ? input : Input.none(), user.meta().movement().input,
				"Client " + recording.clientProtocolVersion() + " on " + recording.serverVersion());
			assertTrue(user.meta().movement().sprinting);
			assertTrue(user.meta().movement().sneaking);
		} finally {
			UserRepository.unregisterUser(user.player());
		}
	}

	@Test
	void recordedFrameStateRestoresPreviouslyUnrepresentableSimulatorInputs() {
		MovementRecording recording = MovementRecording.create(
			VER_1_21_2,
			MinecraftVersions.VER1_21_4
		);
		preparePhysicsTestRuntime(recording);

		Position position = new Position(0, 64, 0);
		Rotation rotation = Rotation.zero();
		AtomicReference<Location> currentLocation = new AtomicReference<>();
		World world = createReplayWorld();
		currentLocation.set(locationOf(world, position, rotation));
		PlaybackBlockCacheView blockCache = new PlaybackBlockCacheView(recording);

		MovementFrameState.ItemState elytra = new MovementFrameState.ItemState(
			org.bukkit.Material.ELYTRA, 1, 17, Map.of()
		);
		MovementFrameState state = new MovementFrameState(
			new MovementFrameState.AbilityState(true, true, false, false, 0.08F, "CREATIVE"),
			new MovementFrameState.EffectState(2, 40, 1, 20, 3, 10,
				List.of(new MovementFrameState.EffectInstance("LEVITATION", 30, 0, true))),
			new MovementFrameState.InventoryState(
				List.of(new MovementFrameState.ItemState(org.bukkit.Material.BOW, 1, 0, Map.of())),
				Arrays.asList(null, null, elytra, null),
				null, 0, true, 5, 0, 2, false, org.bukkit.Material.BOW,
				false, false, org.bukkit.Material.AIR, true, false,
				PlayerHand.MAIN_HAND, false, 0.2F
			),
			3, 2,
			new MovementFrameState.EntityState(
				42, true, "Boat", 1, false, 10,
				1.375F, 0.5625F, false, true, 0.0, 64.0, 0.0
			),
			List.of(new MovementFrameState.EntityState(
				43, true, "Zombie", 54, true, 9,
				0.6F, 1.95F, false, true, 0.1, 64.0, 0.1, false
			)),
			"IN_WATER", "IN_AIR", 0.8F, 64.7D,
			2, 0, 4, true
		);
		ReplayPlayerState replayState = new ReplayPlayerState(state);
		User user = createReplayUser(recording, blockCache, world, currentLocation, replayState);

		replayState.apply(user, state);

		assertSame(Simulators.BOAT, Simulators.selectFor(user.meta().movement()));
		assertTrue(user.meta().movement().isAutoSpinAttack());
		assertTrue(user.meta().abilities().flying());
		assertTrue(user.meta().inventory().hasUsableGlider());
		assertEquals(2, user.meta().movement().activeFireworkRockets());
		assertEquals(1, user.meta().connection().tracedEntities().size());
		assertFalse(user.meta().connection().tracedEntities().get(0).teamAllowsPush(user));
		assertEquals(2, user.meta().abilities().potions().speed().level());
		var potions = user.meta().abilities().potions();
		assertTrue(potions.has(Effect.LEVITATION));
		var levitation = potions.levitation();
		assertEquals(0, levitation.amplifier());
		assertTrue(levitation.ambient());
		assertEquals(30, levitation.durationAt(user.meta().movement().currentTick()));
		assertTrue(user.meta().inventory().handActive());
		assertEquals(PlayerHand.MAIN_HAND, user.meta().inventory().activeHand());
		assertFalse(user.meta().inventory().activeItemAllowsSprinting());
		assertEquals(0.2F, user.meta().inventory().activeItemUseSpeedMultiplier());
		assertEquals(org.bukkit.Material.BOW, user.meta().inventory().heldItemType());
		assertEquals(2, user.meta().movement().reduceTicks());
		assertEquals(0, user.meta().movement().ticksPast(ATTACK_REDUCE));
		assertEquals(4, user.meta().movement().ticksPast(ENTITY_USE));
	}

	@Test
	void capturesAndRestoresPacketEffectsWhileRecording() {
		MovementRecording recording = MovementRecording.create(VER_1_21_2, MinecraftVersions.VER1_21_4);
		preparePhysicsTestRuntime(recording);
		World world = createReplayWorld();
		User user = createReplayUser(recording, new PlaybackBlockCacheView(recording), world,
			new AtomicReference<>(new Location(world, 0, 64, 0)));
		var effects = user.meta().abilities().potions();
		effects.put(Effect.LEVITATION, new Effect(2, 30, true, 0));
		user.meta().completeClientTick();

		var buffer = Unpooled.buffer();
		try {
			MovementFrameState.STREAM_CODEC.encode(buffer, MovementFrameState.capture(user));
			effects.clear();
			effects.put(Effect.SLOW_FALLING, new Effect(0, -1, false, 1));
			MovementFrameState.STREAM_CODEC.decode(buffer).applyTo(user, user.player().getInventory());
		} finally {
			buffer.release();
		}
		assertEquals(Set.of(Effect.LEVITATION), effects.keys());
		var levitation = effects.levitation();
		assertEquals(2, levitation.amplifier());
		assertEquals(29, levitation.durationAt(user.meta().movement().currentTick()));
		assertTrue(levitation.ambient());
	}

	@Test
	void recordedReductionsKeepTheirTickBoundaryMarkers() {
		MovementRecording recording = MovementRecording.create(
			VER_1_21_2,
			MinecraftVersions.VER1_21_4
		);
		preparePhysicsTestRuntime(recording);

		Position position = new Position(0, 64, 0);
		Rotation rotation = Rotation.zero();
		World world = createReplayWorld();
		AtomicReference<Location> currentLocation = new AtomicReference<>(
			locationOf(world, position, rotation)
		);
		User user = createReplayUser(
			recording,
			new PlaybackBlockCacheView(recording),
			world,
			currentLocation
		);
		MovementMetadata metadata = user.meta().movement();
		TickRange nextFrame = TickRange.betweenExclusive(0, 1);

		applyActionsForTick(List.of(
			new AttackReduction(true, true, nextFrame),
			new AttackReduction(true, false, nextFrame)
		), user, 0);

		assertEquals(2, metadata.allTickAmbiguousUpdates().size());
		Reduce first = assertInstanceOf(Reduce.class, metadata.allTickAmbiguousUpdates().get(0));
		Reduce second = assertInstanceOf(Reduce.class, metadata.allTickAmbiguousUpdates().get(1));
		assertTrue(first.lastActiveInTick());
		assertTrue(second.lastActiveInTick());
		assertTrue(first.mandatory());
		assertFalse(second.mandatory());
		assertFalse(first.canRunInSameTickWith(second));

		user.meta().completeClientTick();
		assertEquals(List.of(first), metadata.possibleTickAmbiguousUpdates());
	}

	@Test
	void stationaryAttacksOnSeparateClientTicksDoNotSlowSubsequentWalking() {
		var recording = MovementRecording.create(VER_26_3, MinecraftVersions.VER26_3);
		preparePhysicsTestRuntime(recording);
		recording.collisionShapes().put(Material.STONE, Map.of(0, BlockShapes.originCube()));
		var floor = Map.of(new BlockPosition(0, 63, 0), MaterialVariantStore.of(Material.STONE, 0));
		Position position = Position.of(0.5, 64, 0.5);
		recording.frames().add(new MoveFrame(
			position, Rotation.zero(), floor, Input.none(), false, Pose.STANDING, null, true
		));

		for (int tick = 0; tick < 16; tick++) {
			if (tick == 6 || tick == 14) recording.recordAttackReduction(true, true);
			recording.insertAction(new ClientTickEndAction(recording.ticks()));
		}

		// Forward displacements from a walk on stone without attacks.
		Input forward = new Input(true, false, false, false, false, false, false);
		for (double dz : new double[]{0.098000004888, 0.151508013771, 0.180723390015}) {
			position = position.add(0, 0, dz);
			recording.frames().add(new MoveFrame(
				position, null, Map.of(), forward, false, Pose.STANDING, null, true
			));
			recording.insertAction(new ClientTickEndAction(recording.ticks()));
		}

		var evaluator = new DefaultSimulationEvaluator();
		List<Integer> checked = new ArrayList<>();
		processRecording("walking after stationary attacks", recording, (frame, simulation, actual) -> {
			var predicted = simulation.offsetMotion();
			var environment = simulation.environment();
			assertEquals(0, evaluator.calculateHorizontalViolationIncrease(
				environment.user(), environment, predicted.motionX(), predicted.motionZ(),
				actual.motionX(), actual.motionZ(), false, false, new HashSet<>()
			), "Horizontal violation at frame " + frame);
			assertEquals(actual.motionZ(), predicted.motionZ(), 1.0E-9, "Walking speed at frame " + frame);
			checked.add(frame);
		});
		assertEquals(List.of(1, 2, 3), checked);
	}

	@Test
	void recordedIdleClientTicksAdvanceAtTheirOwnBoundary() {
		MovementRecording recording = MovementRecording.create(769, MinecraftVersions.VER1_21_4);
		preparePhysicsTestRuntime(recording);
		World world = createReplayWorld();
		User user = createReplayUser(recording, new PlaybackBlockCacheView(recording), world,
			new AtomicReference<>(new Location(world, 0, 64, 0)));
		var movement = user.meta().movement();
		long start = movement.currentTick();
		movement.recordTickMovement(true, false);
		List<Action> actions = List.of(new ClientTickEndAction(1), new ClientTickEndAction(1), new ClientTickEndAction(3));
		applyActionsForTick(actions, user, 1);
		assertEquals(start + 2, movement.currentTick());
		applyActionsForTick(actions, user, 2);
		assertEquals(start + 2, movement.currentTick());
		applyActionsForTick(actions, user, 3);
		assertEquals(start + 3, movement.currentTick());
	}

	@Test
	void translatedUseSyncDefersToRecordedUseAndRelease() {
		MovementRecording recording = MovementRecording.create(VER_1_20_5, MinecraftVersions.VER1_8_0);
		preparePhysicsTestRuntime(recording);
		World world = createReplayWorld();
		User user = createReplayUser(recording, new PlaybackBlockCacheView(recording), world,
			new AtomicReference<>(new Location(world, 0, 64, 0)));
		setHotbarItem(user, 0, "golden_apple");
		InventoryMetadata inventory = user.meta().inventory();
		inventory.setHeldItemSlot(0);

		LegacyItemUseReplay legacyUse = new LegacyItemUseReplay();
		ThreeTickSimulationSearch strict = new ThreeTickSimulationSearch(true);
		ItemUsePacketAction sync = new ItemUsePacketAction(ItemUsePacketAction.Packet.MOVEMENT_SYNC, -1,
			TickRange.betweenExclusive(0, 1));
		applyActionsForTick(List.of(sync, ItemUsePacketAction.releaseUseItem(0)), user, 0, legacyUse);
		assertSame(strict, legacyUse.searchForMove(inventory, strict));
		assertFalse(inventory.handActive());

		applyActionsForTick(List.of(sync), user, 0, legacyUse);
		assertNotSame(strict, legacyUse.searchForMove(inventory, strict));
		assertTrue(inventory.handActive());
		applyActionsForTick(List.of(ItemUsePacketAction.useItem(PlayerHand.MAIN_HAND, 1)), user, 1, legacyUse);
		assertSame(strict, legacyUse.searchForMove(inventory, strict));
		assertTrue(inventory.handActive());
		applyActionsForTick(List.of(ItemUsePacketAction.releaseUseItem(2)), user, 2, legacyUse);
		assertSame(strict, legacyUse.searchForMove(inventory, strict));
		assertFalse(inventory.handActive());
	}

	@Test
	void recordedMinecraft18SlotPacketStopsUseWithoutSyntheticReset() {
		MovementRecording recording = MovementRecording.create(
			47,
			MinecraftVersions.VER1_21_4
		);
		preparePhysicsTestRuntime(recording);

		Position position = new Position(0, 64, 0);
		Rotation rotation = Rotation.zero();
		World world = createReplayWorld();
		AtomicReference<Location> currentLocation = new AtomicReference<>(
			locationOf(world, position, rotation)
		);
		User user = createReplayUser(
			recording,
			new PlaybackBlockCacheView(recording),
			world,
			currentLocation
		);
		setHotbarItem(user, 0, "diamond_sword");
		setHotbarItem(user, 1, "iron_sword");
		user.meta().inventory().setHeldItemSlot(0);

		List<Action> actions = List.of(
			ItemUsePacketAction.useItem(PlayerHand.MAIN_HAND, 0),
			ItemUsePacketAction.heldItemSlot(1, 2)
		);
		applyActionsForTick(actions, user, 0);
		applyPacketDrivenItemUseBeforePhysics(user, true);

		assertTrue(user.meta().inventory().handActive());

		applyActionsForTick(actions, user, 1);
		applyPacketDrivenItemUseBeforePhysics(user, true);

		assertEquals(0, user.meta().inventory().handSlot());
		assertTrue(user.meta().inventory().handActive());

		applyActionsForTick(actions, user, 2);
		applyPacketDrivenItemUseBeforePhysics(user, false);

		assertEquals(1, user.meta().inventory().handSlot());
		assertFalse(user.meta().inventory().releaseItemNextTick);
		assertFalse(user.meta().inventory().handActive());
	}

	@Test
	void recordedMinecraft18ActiveStackReplacementEndsSwordUse() {
		MovementRecording recording = MovementRecording.create(
			47,
			MinecraftVersions.VER1_21_4
		);
		preparePhysicsTestRuntime(recording);
		World world = createReplayWorld();
		User user = createReplayUser(
			recording,
			new PlaybackBlockCacheView(recording),
			world,
			new AtomicReference<>(new Location(world, 0.0D, 64.0D, 0.0D))
		);
		setHotbarItem(user, 0, "diamond_sword");
		user.meta().inventory().setHeldItemSlot(0);
		List<Action> actions = List.of(
			ItemUsePacketAction.useItem(PlayerHand.MAIN_HAND, 0),
			ActiveItemReplacementAction.at(Material.DIAMOND_SWORD, 1)
		);

		applyActionsForTick(actions, user, 0);
		applyPacketDrivenItemUseBeforePhysics(user, true);
		assertTrue(user.meta().inventory().handActive());

		applyActionsForTick(actions, user, 1);
		applyPacketDrivenItemUseBeforePhysics(user, true);
		assertFalse(user.meta().inventory().handActive());
	}

	@Test
	void recordedMinecraft19MainHandUseEndsAtTheSlotPacket() {
		MovementRecording recording = MovementRecording.create(
			VER_1_9,
			MinecraftVersions.VER1_21_4
		);
		preparePhysicsTestRuntime(recording);
		World world = createReplayWorld();
		User user = createReplayUser(
			recording,
			new PlaybackBlockCacheView(recording),
			world,
			new AtomicReference<>(new Location(world, 0.0D, 64.0D, 0.0D))
		);
		setHotbarItem(user, 0, "bow");
		setHotbarItem(user, 1, "shield");
		setHotbarItem(user, 2, "arrow");
		user.meta().inventory().setHeldItemSlot(0);
		List<Action> actions = List.of(
			ItemUsePacketAction.useItem(PlayerHand.MAIN_HAND, 0),
			ItemUsePacketAction.heldItemSlot(1, 2)
		);

		applyActionsForTick(actions, user, 0);
		applyPacketDrivenItemUseBeforePhysics(user, true);
		assertTrue(user.meta().inventory().handActive());

		applyActionsForTick(actions, user, 2);
		applyPacketDrivenItemUseBeforePhysics(user, true);
		assertFalse(user.meta().inventory().handActive());
		assertEquals(1, user.meta().inventory().handSlot());
	}

	@Test
	void recordedMinecraft19OffhandUseSurvivesMainHandSlotPacket() {
		MovementRecording recording = MovementRecording.create(
			VER_1_9,
			MinecraftVersions.VER1_21_4
		);
		preparePhysicsTestRuntime(recording);
		World world = createReplayWorld();
		User user = createReplayUser(
			recording,
			new PlaybackBlockCacheView(recording),
			world,
			new AtomicReference<>(new Location(world, 0.0D, 64.0D, 0.0D))
		);
		setHotbarItem(user, 0, "bow");
		setHotbarItem(user, 1, "bow");
		setHotbarItem(user, 2, "arrow");
		setOffhandItem(user, "shield");
		user.meta().inventory().setHeldItemSlot(0);
		List<Action> actions = List.of(
			ItemUsePacketAction.useItem(PlayerHand.OFF_HAND, 0),
			ItemUsePacketAction.heldItemSlot(1, 2)
		);

		applyActionsForTick(actions, user, 0);
		applyPacketDrivenItemUseBeforePhysics(user, true);
		applyActionsForTick(actions, user, 2);
		applyPacketDrivenItemUseBeforePhysics(user, true);

		assertTrue(user.meta().inventory().handActive());
		assertEquals(PlayerHand.OFF_HAND, user.meta().inventory().activeHand());
		assertEquals(1, user.meta().inventory().handSlot());
	}

	@Test
	void recordedRainChangesTakeEffectInOrderWithRiptideUse() {
		MovementRecording recording = MovementRecording.create(VER_1_21_2, MinecraftVersions.VER1_21_4);
		preparePhysicsTestRuntime(recording);
		World world = createReplayWorld();
		User user = createReplayUser(recording, new PlaybackBlockCacheView(recording), world,
			new AtomicReference<>(new Location(world, 0, 64, 0)));
		var inventory = user.meta().inventory();
		var trident = new ItemStack(MinecraftKey.withDefaultNamespace("trident"), 1, user.protocolVersion());
		trident.setEnchantments(ItemEnchantments.of(Map.of(MinecraftKey.withDefaultNamespace("riptide"), 3)));
		inventory.playerInventory().update(user.protocolVersion(), 0, false, Map.of(36, trident), false, null).run();
		inventory.setHeldItemSlot(0);
		List<Action> actions = List.of(
			ItemUsePacketAction.useItem(PlayerHand.MAIN_HAND, 1),
			new RainChangeAction(true, 1),
			ItemUsePacketAction.useItem(PlayerHand.MAIN_HAND, 2),
			new RainChangeAction(false, 2)
		);
		applyActionsForTick(actions, user, 1);
		assertFalse(inventory.handActive());
		assertTrue(ItemProperties.wetForRiptide(user));
		applyActionsForTick(actions, user, 2);
		assertTrue(inventory.handActive());
		assertFalse(ItemProperties.wetForRiptide(user));
	}

	@Test
	void recordedShieldDisableKeepsUseAttemptsInPacketOrder() {
		MovementRecording recording = MovementRecording.create(VER_1_21_2, MinecraftVersions.VER1_21_4);
		preparePhysicsTestRuntime(recording);
		World world = createReplayWorld();
		User user = createReplayUser(recording, new PlaybackBlockCacheView(recording), world,
			new AtomicReference<>(new Location(world, 0, 64, 0)));
		setOffhandItem(user, "shield");
		MinecraftKey shield = MinecraftKey.withDefaultNamespace("shield");
		List<Action> actions = List.of(
			ItemUsePacketAction.useItem(PlayerHand.OFF_HAND, 0),
			new ItemCooldownAction(shield, 100, 1),
			ItemUsePacketAction.inactiveHandMetadata(1),
			ItemUsePacketAction.useItem(PlayerHand.OFF_HAND, 1),
			ItemUsePacketAction.useItem(PlayerHand.OFF_HAND, 2),
			new ItemCooldownAction(shield, 0, 2),
			ItemUsePacketAction.useItem(PlayerHand.OFF_HAND, 3)
		);
		var buffer = Unpooled.buffer();
		try {
			Action.LIST_STREAM_CODEC.encode(buffer, actions);
			actions = Action.LIST_STREAM_CODEC.decode(buffer);
		} finally {
			buffer.release();
		}
		for (int tick = 0; tick <= 3; tick++) {
			applyActionsForTick(actions, user, tick);
			assertEquals(tick == 0 || tick == 3, user.meta().inventory().handActive(), "frame " + tick);
		}
	}

	@Test
	void recordingStartingDuringShieldCooldownRestoresRemainingTicks() {
		MovementRecording recording = MovementRecording.create(VER_1_21_2, MinecraftVersions.VER1_21_4);
		preparePhysicsTestRuntime(recording);
		World world = createReplayWorld();
		User user = createReplayUser(recording, new PlaybackBlockCacheView(recording), world,
			new AtomicReference<>(new Location(world, 0, 64, 0)));
		var inventory = user.meta().inventory();
		var shield = MinecraftKey.withDefaultNamespace("shield");
		setOffhandItem(user, "shield");
		inventory.playerInventory().setCooldown(shield, 2);
		inventory.tickComplete();
		var buffer = Unpooled.buffer();
		try {
			MovementFrameState.STREAM_CODEC.encode(buffer, MovementFrameState.capture(user));
			inventory.playerInventory().setCooldown(shield, 0);
			setOffhandItem(user, null);
			MovementFrameState.STREAM_CODEC.decode(buffer).applyTo(user, user.player().getInventory());
		} finally {
			buffer.release();
		}
		assertFalse(inventory.activateHandIfUsable(PlayerHand.OFF_HAND));
		inventory.tickComplete();
		assertTrue(inventory.activateHandIfUsable(PlayerHand.OFF_HAND));
	}

	@Test
	void unresolvedLookPreservesMotionWhenReplayCannotSkipThePacket() {
		var recording = MovementRecording.create(47, MinecraftVersions.VER1_8_0);
		var user = createReplayUser(recording, new PlaybackBlockCacheView(recording), Position.of(0, 64, 0));
		try {
			var metadata = user.meta().movement();
			var previous = new Motion(0, -0.1, 0);
			metadata.setBaseMotion(previous);
			metadata.setPostTickMotionCandidates(List.of(new PostTickSimulation(previous, false)));
			metadata.updateMovement(null, Rotation.of(0, 5));
			var simulator = Simulators.selectFor(metadata);
			metadata.setSimulator(simulator);

			// When no branch fits a positionless frame, replay falls back to the full search.
			var search = new ThreeTickSimulationSearch(true);
			var simulation = search.greedyFullTickSearch(user, metadata.mutableView(), simulator).simulation();
			assertFalse(simulation.resultsInFlyingPacket(
				simulation.environment(), user.meta().protocol().flyingPacketUncertaintyRadius()
			));
			finishPositionlessTick(user, search, simulator, metadata, simulation, previous, true, false,
				false, new ReplayPlayerState(MovementFrameState.empty()));

			assertEquals(previous, metadata.mutableBaseMotionCopy());
			assertEquals(previous, metadata.postTickMotionCandidates().getFirst().motion());
		} finally {
			UserRepository.unregisterUser(user.player());
		}
	}

	@Test
	void recordedGroundStateIsAppliedAtClientTickBoundaries() {
		MovementRecording recording = MovementRecording.create(
			VER_1_21_2,
			MinecraftVersions.VER1_21_4
		);
		preparePhysicsTestRuntime(recording);

		Position position = new Position(0, 64, 0);
		Rotation rotation = Rotation.zero();
		AtomicReference<Location> currentLocation = new AtomicReference<>();
		World world = createReplayWorld();
		currentLocation.set(locationOf(world, position, rotation));
		PlaybackBlockCacheView blockCache = new PlaybackBlockCacheView(recording);
		User user = createReplayUser(recording, blockCache, world, currentLocation);
		MovementMetadata metadata = user.meta().movement();

		metadata.onGround = true;
		metadata.lastOnGround = true;
		applyRecordedGroundBeforeTick(metadata, false);

		assertFalse(metadata.onGround());
		assertFalse(metadata.lastOnGround());

		applyRecordedGroundAfterMove(metadata, true);

		assertTrue(metadata.onGround());
		assertFalse(metadata.lastOnGround());

		applyRecordedGroundBeforeTick(metadata, null);

		assertTrue(metadata.onGround());
		assertFalse(metadata.lastOnGround());
	}

	@Test
	void recordedPoseDistinguishesNormalAndRejectedElytraStops() {
		MovementRecording recording = MovementRecording.loadFrom(
			Resources.resourceFromJarOrTestBuild(
				"physics_test_runs/pose/elytra/elytra_jump.ptr"
			)
		);

		assertEquals(Pose.STANDING, recording.frames().get(47).physicalPose());
		assertEquals(Pose.FALL_FLYING, recording.frames().get(169).physicalPose());
	}

	static void processRecordingResource(String resourcePath) throws IOException {
		processRecordingResource(resourcePath, (tick, simulation, actualMotion) -> {
		});
	}

	static void processRecordingResource(
		String resourcePath,
		MovementObserver observer
	) throws IOException {
		MovementRecording recording = MovementRecording.loadFrom(
			Resources.resourceFromJarOrTestBuild(resourcePath)
		);
		preparePhysicsTestRuntime(recording);
		processRecording(resourcePath, recording, observer);
	}

	static void processRecording(
		String resourcePath,
		MovementRecording recording
	) {
		processRecording(resourcePath, recording, (tick, simulation, actualMotion) -> {
		});
	}

	private static void processRecording(
		String resourcePath,
		MovementRecording recording,
		MovementObserver observer
	) {
		processRecording(resourcePath, recording, recording.actionsForReplay(), observer);
	}

	static void processRecording(
		String resourcePath,
		MovementRecording recording,
		List<Action> actions,
		MovementObserver observer
	) {
		System.out.print("\r[START] " + resourcePath + "...");
		List<MoveFrame> frames = recording.frames();
		int firstPositionFrame = firstPositionFrame(frames);
		if (firstPositionFrame < 0) {
			fail(resourcePath + " does not contain a position frame");
		}

		PlaybackBlockCacheView blockCache = new PlaybackBlockCacheView(recording);
		for (int tick = 0; tick <= firstPositionFrame; tick++) {
			blockCache.updateBlocks(frames.get(tick).blocks());
		}

		MoveFrame firstFrame = frames.get(firstPositionFrame);
		// Versioned recordings contain authoritative state for every received movement packet.
		boolean hasPerFramePhysicalState = frames.stream()
			.allMatch(frame -> frame.physicalPose() != null);
		// Mounted frames include the pre-move origin, so even the first drive can be replayed.
		boolean mountedStart = firstFrame.vehicle() != null;
		Position initialPosition = mountedStart ? firstFrame.vehicle().start().position()
			: Objects.requireNonNull(firstFrame.moveTo(), "initial position cannot be null");
		Rotation initialRotation = firstFrame.rotateTo() == null ? Rotation.zero() : firstFrame.rotateTo();
		AtomicReference<Location> currentLocation = new AtomicReference<>();
		World world = createReplayWorld();
		currentLocation.set(locationOf(world, initialPosition, initialRotation));

		MovementFrameState initialFrameState = firstFrame.movementState();
		boolean packetDrivenItemUse = recording.packetDrivenItemUse();
		boolean recordsActiveItemReplacements = recording.actions().stream()
			.anyMatch(ActiveItemReplacementAction.class::isInstance);
		ReplayPlayerState replayPlayerState = new ReplayPlayerState(
			initialFrameState == null ? MovementFrameState.empty() : initialFrameState,
			packetDrivenItemUse,
			packetDrivenItemUse && !recording.clientWireMovement() && !recordsActiveItemReplacements,
			recording.clientProtocolVersion() >= VER_1_21_2 && (recording.clientWireMovement()
				|| actions.stream().anyMatch(ClientTickEndAction.class::isInstance))
		);
		User user = createReplayUser(recording, blockCache, world, currentLocation, replayPlayerState);
		MovementMetadata metadata = user.meta().movement();
		if (initialFrameState != null) {
			replayPlayerState.applyInitial(user, initialFrameState);
		}
		Map<Long, List<TeleportAction>> teleports = new HashMap<>();
		for (Action action : actions) {
			if (action instanceof TeleportAction teleport) {
				teleports.computeIfAbsent(teleport.frameIndex(), ignored -> new ArrayList<>()).add(teleport);
			}
			if (action instanceof RainChangeAction rain && rain.frameIndex <= firstPositionFrame) {
				metadata.raining = rain.raining;
			}
		}
		applyAttributesForTick(recording, user, firstPositionFrame);
		metadata.gliding = firstFrame.gliding();
		seedInitialMovementState(user, metadata, initialPosition, initialRotation);
		if (!mountedStart && replayPlayerState.explicitTickEnds) {
			metadata.recordTickMovement(true, firstFrame.rotateTo() != null);
		}
		if (!mountedStart) {
			applyRecordedGroundBeforeTick(metadata, firstFrame.clientOnGround());
			if (hasPerFramePhysicalState && user.protocolVersion() == VER_1_8) {
				seedInitialGroundCoast(metadata, frames, firstPositionFrame);
			}
		}
		if (firstFrame.physicalPose() != null) {
			metadata.setPose(firstFrame.physicalPose());
		}

		boolean translatedUseSyncs = packetDrivenItemUse && !recording.clientWireMovement()
			&& user.protocolVersion() >= VER_1_17
			&& user.protocolVersion() < VER_1_21_5
			&& !recording.serverVersion().isAtLeast(MinecraftVersions.VER1_9_0);
		LegacyItemUseReplay legacyUse = translatedUseSyncs ? new LegacyItemUseReplay() : null;
		ThreeTickSimulationSearch strictSearch = new ThreeTickSimulationSearch(true);
		List<String> lastMessages = new LinkedList<>();

		int skippedPositionlessFrames = 0;
		for (int tick = mountedStart ? firstPositionFrame : firstPositionFrame + 1; tick < frames.size(); tick++) {
			MoveFrame frame = frames.get(tick);
			VehicleFrame ride = frame.vehicle();
			MoveFrame previous = tick == firstPositionFrame ? null : frames.get(tick - 1);
			VehicleFrame previousRide = previous == null ? null : previous.vehicle();
			// A block entity can change ground contact after the previous packet.
			if (previous != null) applyRecordedGroundBeforeTick(metadata, previous.clientOnGround());
			boolean tickingPiston = metadata.pistonTick() != PistonTick.EMPTY;
			MovementFrameState frameState = frame.movementState();
			if (recording.clientWireMovement()) {
				boolean spinEnded = metadata.isAutoSpinAttack() && frameState != null && !frameState.autoSpinAttack();
				applyActionsForTick(actions, user, tick, null, spinEnded);
			}
			Input input = frame.input();

			var previousVehicle = previousRide == null ? null : metadata.vehicle();
			var lastBoatStatus = metadata.boatStatus();
			if (previousVehicle != null) {
				var connection = user.meta().connection();
				for (int passenger : connection.sittingOn(previousVehicle.entityId())) connection.noteDismount(passenger);
			}
			if (frameState != null && previous != null) {
				replayPlayerState.apply(user, frameState);
			}
			applyAttributesForTick(recording, user, tick);
			applyInputsForTick(user, input);
			if (!recording.clientWireMovement()) applyActionsForTick(actions, user, tick, legacyUse);
			if (tickingPiston || metadata.pistonTick() != PistonTick.EMPTY) skippedPositionlessFrames = 0;
			blockCache.updateBlocks(frame.blocks());
			if (!recording.clientWireMovement() && isLegacyItemUseSync(user, metadata, frame)) {
				if (legacyUse != null) legacyUse.pendingSync = true;
				Rotation rotation = frame.rotateTo();
				metadata.setRotation(rotation.yaw(), rotation.pitch());
				continue;
			}

			ThreeTickSimulationSearch processor = legacyUse == null ? strictSearch
				: legacyUse.searchForMove(user.meta().inventory(), strictSearch);
			Position position = frame.moveTo();
			Rotation rotation = frame.rotateTo();
			Location location = locationOf(
				world,
				position == null ? metadata.position() : position,
				rotation == null ? metadata.rotation() : rotation
			);
			currentLocation.set(location);

			boolean hasMovement = position != null;
			boolean hasRotation = rotation != null && ride == null;
			metadata.gliding = frame.gliding();
			applyRecordedPoseBeforeTick(user, metadata, frame.physicalPose());
			if (ride != null) {
				skippedPositionlessFrames = 0;
				boolean newMount = previousVehicle == null || previousVehicle.entityId() != metadata.vehicle().entityId();
				if (newMount) metadata.activeTick(VEHICLE_ATTACHMENT);
				boolean takeControl = newMount || !previousRide.driving();
				// During continuous driving, floatBoat needs the status computed on the preceding tick.
				if (metadata.isInBoat() && !takeControl && ride.driving()
					&& ride.start().position().equals(metadata.verifiedLastPosition())) {
					metadata.setBoatStatus(lastBoatStatus);
				}
				prepareMountedFrame(user, frame, takeControl, replayPlayerState.explicitTickEnds);
				if (!ride.driving()) continue;
			} else if (previousRide != null) {
				skippedPositionlessFrames = 0;
				metadata.activeTick(VEHICLE_DETACHMENT);
				metadata.setBaseMotion(Motion.newEmpty());
				metadata.clearPostTickMotionCandidates();
				metadata.legacyVehicleKeyInput = false;
			}
			// A driving frame carries its own origin. A confirmed teleport on foot has no movement frame.
			if (ride == null && !teleports.isEmpty()) {
				for (TeleportAction teleport : teleports.getOrDefault((long) tick, List.of())) {
					metadata.applyTeleportMovement(teleport.target(), teleport.onGround());
				}
			}
			metadata.updateMovement(
				location.getX(), location.getY(), location.getZ(),
				location.getYaw(), location.getPitch(),
				hasMovement, hasRotation
			);
			if (ride != null) metadata.recordRiderPosition(ride.rotation());
			if (packetDrivenItemUse) {
				applyPacketDrivenItemUseBeforePhysics(user, hasMovement);
			}
			Simulator simulator = Simulators.selectFor(metadata);
			metadata.setSimulator(simulator);
			metadata.stepHeight = simulator.stepHeight(user);
			metadata.treatThisFlyPacketAsMovePacket = false;
			if (!hasMovement && metadata.pistonTick() == PistonTick.EMPTY && (!hasPerFramePhysicalState
				|| framesUntilNextPosition(frames, tick) <= 2)) {
				skippedPositionlessFrames++;
				if (replayPlayerState.explicitTickEnds) {
					metadata.recordTickMovement(hasMovement, hasRotation);
				} else if (packetDrivenItemUse) {
					replayPlayerState.applyInferredActiveItemReplacement(user);
					user.meta().inventory().tickComplete();
				}
				continue;
			}

			Motion previousBaseMotion = metadata.mutableBaseMotionCopy();

			int precedingFlyingPackets = hasMovement && hasPerFramePhysicalState
				? Math.min(2, skippedPositionlessFrames)
				: 0;
			skippedPositionlessFrames = 0;
			if (precedingFlyingPackets > 0) {
				// An exact replay starts before the first omitted-position tick. Its
				// ground bit is the result of that tick, not the state entering it.
				applyRecordedGroundBeforeTick(
					metadata,
					frames.get(tick - precedingFlyingPackets - 1).clientOnGround()
				);
			}
			SimulationEnvironment searchEnvironment = metadata.mutableView();
			if (!hasMovement) {
				searchEnvironment.updateMovement(metadata.position(), metadata.rotation());
			}
			Simulation simulation;
			if (!hasPerFramePhysicalState) {
				simulation = processor.greedyFullTickSearch(user, searchEnvironment, simulator).simulation();
			} else if (hasMovement) {
				simulation = processor.exactFlyingPacketSearch(
					user, searchEnvironment, simulator, precedingFlyingPackets
				);
			} else {
				simulation = processor.positionlessFlyingPacketSearch(
					user, searchEnvironment, simulator
				);
			}
			if (hasPerFramePhysicalState && hasMovement && (simulation == Simulation.invalid()
				|| simulation.positionDifference(metadata.position()) > DIVERGED_MOTION_DISTANCE)) {
				Simulation genericSimulation = processor.greedyFullTickSearch(
					user, searchEnvironment, simulator
				).simulation();
				if (simulation == Simulation.invalid()
					|| genericSimulation.positionDifference(metadata.position())
					< simulation.positionDifference(metadata.position())) {
					simulation = genericSimulation;
					simulation.appendBlue("exact-fallback:" + precedingFlyingPackets + "f");
				}
			} else if (simulation == Simulation.invalid()) {
				simulation = processor.greedyFullTickSearch(
					user, searchEnvironment, simulator
				).simulation();
			}
			if (!hasMovement) {
				finishPositionlessTick(
					user, processor, simulator, metadata, simulation,
					previousBaseMotion, hasRotation, frame.clientOnGround(),
					packetDrivenItemUse, replayPlayerState
				);
				continue;
			}

			double loss = simulation.positionDifference(metadata.position());
			double allowedLoss = DIVERGED_MOTION_DISTANCE;
			observer.observe(tick, simulation, metadata.sentOffsetMotion());
			String output = formatDouble(loss, 4) + " " + simulation.offsetMotion() + " [actual: " + metadata.sentOffsetMotion() + "] " + simulation.configuration() + (!simulation.blueDetails().isEmpty() ? " [" + simulation.blueDetails() + "]" : "");
			lastMessages.add(formatSearchHistoryRow(tick, loss, simulation, metadata.sentOffsetMotion()));

//			System.out.println(loss);

			if (loss > allowedLoss && tick > 16) {
				System.out.println("\r" + "[FAILED] " + resourcePath + " (tick " + tick + ")");
				String failureReportLink = null;
				try {
					Path report = PtrBranchingVisualizationTest.writeFailureReport(
						resourcePath,
						recording,
						tick,
						simulation,
						metadata.sentOffsetMotion()
					);
					failureReportLink = PtrBranchingVisualizationTest.printReportLink(report, tick);
				} catch (Exception | AssertionError reportFailure) {
					System.out.println(
						"[REPORT] Unable to write tick " + tick + " report: "
							+ reportFailure.getMessage()
					);
				}
				printFailureReport(
					resourcePath, recording, frames, tick, loss, allowedLoss,
					lastMessages, blockCache, user, metadata, simulation, processor, simulator
				);
				fail("Movement diverged at tick " + tick + ": loss "
					+ formatDiagnosticDouble(loss) + " exceeds "
					+ formatDiagnosticDouble(allowedLoss)
					+ (failureReportLink == null ? "" : "\nPTR report: " + failureReportLink));
			}

			System.out.print("\r" + output);
			simulation.environment().commitTo(metadata);
			metadata.assumeOccurred(simulation);
			if (legacyUse != null) legacyUse.observeMovement(user.meta().inventory(), simulation);
			// Apply this packet's post-move state before deriving after-tick motion.
			applyRecordedGroundAfterMove(metadata, frame.clientOnGround());
			finishTick(
				user, processor, simulator, metadata,
				hasMovement, hasRotation, packetDrivenItemUse, replayPlayerState, ride != null
			);

			if (lastMessages.size() > 16) {
				lastMessages.removeFirst();
			}
		}

		System.out.println("\r[SUCCESS] " + resourcePath + "...");
	}

	private static int framesUntilNextPosition(List<MoveFrame> frames, int tick) {
		for (int nextTick = tick + 1; nextTick < frames.size(); nextTick++) {
			if (frames.get(nextTick).moveTo() != null) {
				return nextTick - tick;
			}
		}
		return 0;
	}

	private static void finishPositionlessTick(
		User user,
		SimulationSearch processor,
		Simulator simulator,
		MovementMetadata metadata,
		Simulation simulation,
		Motion previousBaseMotion,
		boolean hasRotation,
		Boolean clientOnGround,
		boolean packetDrivenItemUse,
		ReplayPlayerState replayPlayerState
	) {
		boolean reinterpretedAsMove = simulation.environment().tryMoveReinterpretation(
			simulation,
			user.meta().protocol().flyingPacketUncertaintyRadius()
		);
		if (reinterpretedAsMove) {
			// Keep the inferred client position for the next tick. recordTickMovement(false, ...)
			// leaves the last reported position unchanged for the client's send threshold.
			simulation.environment().commitTo(metadata);
			metadata.assumeOccurred(simulation);
		} else {
			metadata.setSwimming(simulation.environment().isSwimming());
			metadata.setLastMovementConfiguration(simulation.configuration());
			List<PostTickSimulation> advancedCandidates = new ArrayList<>();
			for (PostTickSimulation candidate : metadata.postTickMotionCandidates()) {
				advancedCandidates.add(new PostTickSimulation(
					candidate.motion(), simulation.configuration().isSprinting()
				));
			}
			metadata.setPostTickMotionCandidates(advancedCandidates);
			metadata.setBaseMotion(previousBaseMotion);
			updateOnGroundIfFlying(user, metadata);
		}
		applyRecordedGroundAfterMove(metadata, clientOnGround);
		finishTick(
			user, processor, simulator, metadata,
			false, hasRotation, packetDrivenItemUse, replayPlayerState, false
		);
	}

	private static void updateOnGroundIfFlying(User user, MovementMetadata metadata) {
		double physicsMotionX = Math.abs(metadata.baseMotionX) < metadata.resetMotion()
			? 0.0D : metadata.baseMotionX;
		double physicsMotionY = Math.abs(metadata.baseMotionY) < metadata.resetMotion()
			? 0.0D : metadata.baseMotionY;
		double physicsMotionZ = Math.abs(metadata.baseMotionZ) < metadata.resetMotion()
			? 0.0D : metadata.baseMotionZ;
		metadata.onGround = Colliders.simplifiedCollision(
			user, metadata,
			metadata.verifiedLastPositionX,
			metadata.verifiedLastPositionY,
			metadata.verifiedLastPositionZ,
			physicsMotionX * 0.91F,
			(physicsMotionY - 0.08D) * 0.98F,
			physicsMotionZ * 0.91F
		).onGround();
	}

	private static void printFailureReport(
		String resourcePath,
		MovementRecording recording,
		List<MoveFrame> frames,
		int tick,
		double loss,
		double allowedLoss,
		List<String> recentSearchHistory,
		PlaybackBlockCacheView blockCache,
		User user,
		MovementMetadata metadata,
		Simulation simulation,
		SimulationSearch processor,
		Simulator simulator
	) {
		System.err.println();
		System.err.println("================================================================================");
		System.err.println("MOVEMENT PHYSICS FAILURE");
		diagnosticLine("Recording", resourcePath);
		diagnosticLine("Tick", tick + " / " + (frames.size() - 1));
		diagnosticLine("Versions", "client protocol " + recording.clientProtocolVersion()
			+ ", server " + recording.serverVersion());
		diagnosticLine("Position loss", formatDiagnosticDouble(loss));
		diagnosticLine("Allowed loss", formatDiagnosticDouble(allowedLoss));
		diagnosticLine("Excess", formatDiagnosticDouble(loss - allowedLoss));
		System.err.println("================================================================================");

		Position predictedPosition = simulation.predictedPosition();
		Position recordedPosition = metadata.position();
		Motion predictedMotion = simulation.offsetMotion();
		Motion recordedMotion = metadata.sentOffsetMotion();

		printSection("Mismatch summary");
		diagnosticLine("Predicted position", formatPosition(predictedPosition));
		diagnosticLine("Recorded position", formatPosition(recordedPosition));
		diagnosticLine("Position delta", formatMotion(predictedPosition.motionTo(recordedPosition))
			+ "  (recorded - predicted)");
		diagnosticLine("Predicted motion", formatMotion(predictedMotion));
		diagnosticLine("Recorded motion", formatMotion(recordedMotion));
		diagnosticLine("Motion delta", formatMotion(motionDifference(recordedMotion, predictedMotion))
			+ "  (recorded - predicted)");

		printSection("Tick state");
		diagnosticLine("Pressed inputs", formatInput(metadata.input));
		diagnosticLine("Rotation", formatRotation(metadata.rotation()));
		diagnosticLine("Previous position", formatPosition(metadata.lastPosition()));
		diagnosticLine("Verified position", formatPosition(metadata.verifiedLastPosition()));
		Position nextPosition = nextRecordedPosition(frames, tick);
		if (nextPosition != null) {
			diagnosticLine("Next position", formatPosition(nextPosition));
			diagnosticLine("Next Y delta", formatDiagnosticDouble(
				nextPosition.getY() - recordedPosition.getY()
			));
		}
		diagnosticLine("Base motion", formatMotion(metadata.mutableBaseMotionCopy()));
		diagnosticLine("Ground state", "current=" + metadata.onGround()
			+ ", previous=" + metadata.lastOnGround());
		diagnosticLine(
			"Recorded ground",
			"previous=" + formatRecordedGround(tick > 0
				? frames.get(tick - 1).clientOnGround()
				: null)
				+ ", current=" + formatRecordedGround(frames.get(tick).clientOnGround())
		);
		diagnosticLine("Gliding", metadata.gliding);
		diagnosticLine("Pose", metadata.pose());
		diagnosticLine(
			"Swimming state",
			"stored=" + metadata.isSwimming()
				+ ", selected=" + simulation.environment().isSwimming()
				+ ", eyesInWater=" + metadata.areEyesInWater()
		);
		diagnosticLine("Simulator", simulator.getClass().getSimpleName());
		diagnosticLine("Sneaking", metadata.isSneaking());
		diagnosticLine(
			"Block movement state",
			"collide=" + metadata.collideMaterial()
				+ ", friction=" + metadata.frictionMaterial()
				+ ", speedFactor=" + formatDiagnosticDouble(metadata.blockSpeedFactor())
				+ ", supporting=" + metadata.mainSupportingBlockPos()
		);
		diagnosticLine("Motion multiplier", String.valueOf(metadata.motionMultiplier()));
		diagnosticLine("Ability scale", formatDiagnosticDouble(user.meta().abilities().scale()));
		diagnosticLine("Player bounds", formatBoundingBox(metadata.boundingBox()));

		printSection("Selected simulation");
		printSimulationDetails(simulation, recordedPosition);
		printMotionCandidates(metadata.postTickMotionCandidates());

		printAttributes(recording.attributesForFrame(tick));
		printSearchHistory(recentSearchHistory);
		printFrameTimeline(frames, tick);
		printClosestSimulations(processor, user, metadata, simulator);

		if (metadata.input.jumpKey()) {
			Simulation forcedJump = simulator.simulateTick(
				user,
				metadata.mutableBaseMotionCopy(),
				metadata.mutableView(),
				simulation.configuration().withJump()
			);
			printSection("Forced-jump comparison");
			printSimulationDetails(forcedJump, recordedPosition);
		}

		printCollisionSweep(blockCache, metadata, simulation);
		System.err.println();
		System.err.println("================================================================================");
		System.err.println("END MOVEMENT PHYSICS FAILURE");
		System.err.println("================================================================================");
	}

	private static String formatSearchHistoryRow(
		int tick,
		double loss,
		Simulation simulation,
		Motion recordedMotion
	) {
		return String.format(
			Locale.ROOT,
			"  tick %d  loss=%s  config=%s%s%n"
				+ "    predicted=%s%n"
				+ "    recorded =%s",
			tick,
			formatDiagnosticDouble(loss),
			simulation.configuration(),
			simulation.blueDetails().isEmpty() ? "" : "  details=" + simulation.blueDetails(),
			formatMotion(simulation.offsetMotion()),
			formatMotion(recordedMotion)
		);
	}

	private static void printSearchHistory(List<String> recentSearchHistory) {
		printSection("Recent search history (oldest to newest)");
		for (String row : recentSearchHistory) {
			System.err.println(row);
		}
	}

	private static Position nextRecordedPosition(List<MoveFrame> frames, int tick) {
		if (tick + 1 >= frames.size()) {
			return null;
		}
		return frames.get(tick + 1).moveTo();
	}

	private static void printSimulationDetails(Simulation simulation, Position recordedPosition) {
		var result = simulation.result();
		diagnosticLine("Loss", formatDiagnosticDouble(simulation.positionDifference(recordedPosition)));
		diagnosticLine("Configuration", simulation.configuration());
		diagnosticLine("Resolved motion", formatMotion(result.offsetMotion()));
		diagnosticLine("Attempted motion", formatNullableMotion(result.actualMotion()));
		diagnosticLine("Intermediate motion", formatNullableMotion(result.intermittentResult()));
		diagnosticLine("Collision", "horizontal=" + result.collidedHorizontally()
			+ ", vertical=" + result.collidedVertically()
			+ ", onGround=" + result.onGround());
		diagnosticLine("Motion reset", "x=" + result.resetMotionX() + ", z=" + result.resetMotionZ());
		diagnosticLine("Special handling", "step=" + result.step()
			+ ", edgeSneak=" + result.edgeSneak()
			+ ", stepHeight=" + formatDiagnosticDouble(result.stepHeightThisMove()));
		if (!simulation.blueDetails().isEmpty()) {
			diagnosticLine("Search details", simulation.blueDetails());
		}
	}

	private static void printMotionCandidates(List<PostTickSimulation> candidates) {
		diagnosticLine("Base candidates", candidates.size());
		for (int index = 0; index < candidates.size(); index++) {
			PostTickSimulation candidate = candidates.get(index);
			diagnosticLine(
				"  candidate " + (index + 1),
				formatMotion(candidate.motion()) + (candidate.priorSprinting() ? " _SPR" : "")
			);
		}
	}

	private static void printAttributes(Map<String, Attribute> attributes) {
		printSection("Attributes");
		if (attributes.isEmpty()) {
			System.err.println("  <none recorded>");
			return;
		}
		attributes.entrySet().stream()
			.sorted(Map.Entry.comparingByKey())
			.forEach(entry -> diagnosticLine(
				entry.getKey(),
				formatDiagnosticDouble(entry.getValue().baseValue())
					+ (entry.getValue().modifiers().isEmpty()
					? ""
					: "  modifiers=" + entry.getValue().modifiers().size())
			));
	}

	private static void applyRecordedGroundBeforeTick(
		MovementMetadata metadata, Boolean clientOnGround
	) {
		if (clientOnGround == null) {
			return;
		}
		metadata.onGround = clientOnGround;
		metadata.lastOnGround = clientOnGround;
	}

	private static void applyRecordedGroundAfterMove(
		MovementMetadata metadata, Boolean clientOnGround
	) {
		if (clientOnGround != null) {
			metadata.onGround = clientOnGround;
		}
	}

	private static String formatRecordedGround(Boolean clientOnGround) {
		return clientOnGround == null ? "not recorded" : clientOnGround.toString();
	}

	static void preparePhysicsTestRuntime(MovementRecording recording) {
		MinecraftVersion serverVersion = recording.serverVersion();
		MinecraftVersion.setCurrent(serverVersion);
		ItemProperties.setup();
		CollisionModifiers.setup();
		DrillResolver.manualInit(DenyShapeResolverPipeline.create());
		Fluids.overrideFluids(recording.fluids());
		BlockVariantRegister.overrideVariants(recording.blockVariants());
		BlockPhysics.setup(serverVersion);
	}

	static User createReplayUser(MovementRecording recording, PlaybackBlockCacheView blockCache, Position position) {
		preparePhysicsTestRuntime(recording);
		World world = createReplayWorld();
		User user = createReplayUser(recording, blockCache, world,
			new AtomicReference<>(locationOf(world, position, Rotation.zero())));
		seedInitialMovementState(user, user.meta().movement(), position, Rotation.zero());
		return user;
	}

	private static User createReplayUser(
		MovementRecording recording,
		PlaybackBlockCacheView blockCache, World world,
		AtomicReference<Location> currentLocation
	) {
		return createReplayUser(
			recording, blockCache, world, currentLocation,
			new ReplayPlayerState(MovementFrameState.empty())
		);
	}

	private static User createReplayUser(
		MovementRecording recording,
		PlaybackBlockCacheView blockCache, World world,
		AtomicReference<Location> currentLocation,
		ReplayPlayerState replayPlayerState
	) {
		UUID replayUserId = UUID.randomUUID();
		Player player = FakePlayerFactory.createPlayer(
			(methodName, _) -> switch (methodName) {
				case "getWorld" -> world;
				case "getLocation" -> currentLocation.get().clone();
				case "getUniqueId" -> replayUserId;
				case "getInventory" -> replayPlayerState.inventory();
				case "getActivePotionEffects" -> throw new AssertionError("Replay must use recorded packet effects");
				case "isFlying" -> replayPlayerState.state().abilities().flying();
				case "getAllowFlight" -> replayPlayerState.state().abilities().allowFlying();
				case "getFlySpeed" -> replayPlayerState.state().abilities().flySpeed() * 2.0F;
				case "getGameMode" -> org.bukkit.GameMode.valueOf(replayPlayerState.state().abilities().gameMode().name());
				case "isOnGround", "isDead" -> false;
				default -> null;
			}
		);

		int protocolVersion = recording.clientProtocolVersion();
		User user = UserFactory.createTestUserFor(player, (usr, key) -> switch (key) {
			case "blockCache" -> blockCache;
			case "trustFactor" -> TrustFactor.RED;
			case "justJoined" -> false;
			case "joined" -> 0L;
			case "latency", "latencyJitter" -> 0;
			case "protocolVersion" -> protocolVersion;
			default -> null;
		});
		// Before client-wire capture, the recorder could read full keys only on 1.21.3+ backends.
		user.meta().protocol().setInputPacketsAvailable(
			recording.clientWireMovement() || recording.serverVersion().isAtLeast(MinecraftVersions.VER1_21_3)
		);
		UserRepository.manuallyRegisterUser(player, user);
		return user;
	}

	private static final class ReplayPlayerState {
		private final AtomicReference<MovementFrameState> state;
		private final MockEmptyInventory inventory = new MockEmptyInventory();
		private final boolean packetDrivenItemUse;
		private final boolean inferActiveItemReplacements;
		private final boolean explicitTickEnds;
		private Material inferredActiveItemReplacement;
		private boolean initialStateApplied;

		private ReplayPlayerState(MovementFrameState initialState) {
			this(initialState, false, false, false);
		}

		private ReplayPlayerState(
			MovementFrameState initialState, boolean packetDrivenItemUse
		) {
			this(initialState, packetDrivenItemUse, false, false);
		}

		private ReplayPlayerState(
			MovementFrameState initialState,
			boolean packetDrivenItemUse,
			boolean inferActiveItemReplacements,
			boolean explicitTickEnds
		) {
			this.state = new AtomicReference<>(initialState);
			this.packetDrivenItemUse = packetDrivenItemUse;
			this.inferActiveItemReplacements = inferActiveItemReplacements;
			this.explicitTickEnds = explicitTickEnds;
		}

		private MovementFrameState state() {
			return state.get();
		}

		private MockEmptyInventory inventory() {
			return inventory;
		}

		private void apply(User user, MovementFrameState nextState) {
			MovementFrameState previousState = state.get();
			if (inferActiveItemReplacements && initialStateApplied
				&& nextState.inventory().selectedMainHandItemChangedFrom(
					previousState.inventory()
				)) {
				MovementFrameState.ItemState replacement = nextState.inventory().heldItem();
				inferredActiveItemReplacement = replacement == null
					? Material.AIR : replacement.material();
			}
			state.set(nextState);
			// Old backend captures lost the client-side use hand and item components during translation.
			// Restore its captured start profile. Release and hotbar packets still run in tick order.
			boolean recordedSwordStart = user.protocolVersion() >= VER_1_9
				&& MinecraftVersions.VER1_9_0.below()
				&& !previousState.inventory().recordedSwordUseWithoutClientStack()
				&& nextState.inventory().recordedSwordUseWithoutClientStack();
			if (packetDrivenItemUse && initialStateApplied && !recordedSwordStart) {
				nextState.applyToPreservingItemUsePackets(user, inventory);
			} else {
				nextState.applyTo(user, inventory);
			}
			initialStateApplied = true;
		}

		private void applyInferredActiveItemReplacement(User user) {
			Material replacementType = inferredActiveItemReplacement;
			inferredActiveItemReplacement = null;
			InventoryMetadata inventoryMetadata = user.meta().inventory();
			if (replacementType == null || !inventoryMetadata.handActive()
				|| inventoryMetadata.activeHand() != PlayerHand.MAIN_HAND) {
				return;
			}
			inventoryMetadata.applyClientActiveItemReplacement(
				inventoryMetadata.activeItemUseSequence(), replacementType
			);
		}

		private void applyInitial(User user, MovementFrameState nextState) {
			state.set(nextState);
			nextState.applyTo(user, inventory);
			initialStateApplied = true;
		}

		private boolean packetDrivenItemUse() {
			return packetDrivenItemUse;
		}
	}

	private static World createReplayWorld() {
		return FakeWorldFactory.createWorld(
			(methodName, _) -> switch (methodName) {
				case "isChunkLoaded", "isChunkInUse" -> true;
				default -> null;
			}
		);
	}

	private static void seedInitialGroundCoast(MovementMetadata movement, List<MoveFrame> frames, int start) {
		// Recordings can start mid-stride without the velocity from the preceding tick.
		// With one omitted position, a coast on level ground reports v + v * drag.
		if (start + 2 >= frames.size() || !movement.onGround() || movement.flying()
			|| movement.inWater() || movement.inLava() || movement.inWeb()) {
			return;
		}
		MoveFrame omitted = frames.get(start + 1);
		MoveFrame reported = frames.get(start + 2);
		if (omitted.moveTo() != null || omitted.vehicle() != null || reported.vehicle() != null
			|| Boolean.FALSE.equals(omitted.clientOnGround()) || Boolean.FALSE.equals(reported.clientOnGround())) {
			return;
		}
		Position from = frames.get(start).moveTo();
		Position to = reported.moveTo();
		if (to == null || !from.toBlockPosition().equals(to.toBlockPosition()) || from.getY() != to.getY()) {
			return;
		}
		User user = movement.user();
		float drag = MovementCharacteristics.currentBlockFriction(
			user, movement, user.player().getWorld(), from.getX(), from.getY() - movement.frictionPosSubtraction(), from.getZ()
		) * 0.91F;
		double limit = user.meta().protocol().flyingPacketUncertaintyRadius();
		Motion displacement = from.motionTo(to);
		double distance = displacement.horizontalLength();
		if (distance <= limit || distance / (1.0D + drag) > limit) {
			return;
		}
		double x = displacement.motionX() / (1.0D + drag);
		double z = displacement.motionZ() / (1.0D + drag);
		// Both nonzero components must survive the client's second-tick velocity clamp.
		if ((x != 0 && Math.abs(x * drag) < movement.resetMotion())
			|| (z != 0 && Math.abs(z * drag) < movement.resetMotion())) {
			return;
		}
		movement.setBaseMotion(x, -movement.gravity() * 0.98F, z);
	}

	private static void seedInitialMovementState(
		User user,
		MovementMetadata metadata,
		Position initialPosition,
		Rotation initialRotation
	) {
		metadata.updateMovement(initialPosition, initialRotation);
		metadata.setVerifiedLastPosition(initialPosition, "recording seed");
		metadata.setLastPosition(initialPosition);
		metadata.setBaseMotion(Motion.newEmpty());
		metadata.setBoundingBox(BoundingBox.fromPosition(user, metadata, initialPosition));
		metadata.compileSpecialBlocks();
		metadata.onGround = Colliders.simplifiedCollision(
			user, metadata,
			initialPosition.getX(), initialPosition.getY(), initialPosition.getZ(),
			0.0D, -0.01D, 0.0D
		).onGround();
		metadata.lastOnGround = metadata.onGround;
	}

	private static void prepareMountedFrame(User user, MoveFrame frame, boolean takeControl, boolean explicitTickEnds) {
		MovementMetadata movement = user.meta().movement();
		VehicleFrame ride = frame.vehicle();
		ride.restorePassengers(user, movement.vehicle().entityId());
		movement.setLastRotation(movement.rotation());
		movement.setRotation(frame.rotateTo());
		// A mount change or server correction can change the origin between packets.
		// Keep simulated motion across ordinary consecutive driving ticks.
		if (!ride.driving()) {
			// Server-controlled motion is observed, never searched as a walking displacement.
			PositionMoveRotation.withoutMotion(frame.moveTo(), ride.start().rotation()).applyPositionAndMotionTo(movement);
			movement.setVerifiedPosition(frame.moveTo());
		} else if (takeControl || !ride.start().position().equals(movement.verifiedLastPosition())) {
			ride.start().applyPositionAndMotionTo(movement);
			applyRecordedGroundBeforeTick(movement, ride.onGround());
		}
		if (ride.riderOnGround() != null) {
			movement.recordTickMovement(false, true);
			// Before CLIENT_TICK_END, LOOK completes the tick before steering and VEHICLE_MOVE.
			if (!explicitTickEnds) user.meta().completeClientTick();
		}
		if (movement.mount() != null && ride.forward() != null) {
			movement.steerMount(ride.strafe(), ride.forward());
			movement.clientPressedJump = frame.input().jumpKey();
		} else if (!user.meta().protocol().sendsInputs()) {
			movement.legacyVehicleKeyInput = ride.forward() != null || ride.driving();
			movement.legacyVehicleForwardKey = ride.forward() == null ? frame.input().forward() : (int) (ride.forward() / 0.98F);
			movement.legacyVehicleStrafeKey = ride.strafe() == null ? frame.input().strafe() : (int) (ride.strafe() / 0.98F);
			movement.clientPressedJump = frame.input().jumpKey();
		}
	}

	private static void finishTick(
		User user,
		SimulationSearch processor,
		Simulator simulator,
		MovementMetadata metadata,
		boolean hasMovement,
		boolean hasRotation,
		boolean packetDrivenItemUse,
		ReplayPlayerState replayPlayerState,
		boolean vehicleMove
	) {
		if (hasMovement) {
			metadata.setPostTickMotionCandidates(
				processor.afterTickMotionCandidates(
					user, metadata, simulator,
					metadata.position(),
					SENT_OFFSET_MOTION
				)
			);
			metadata.inactiveTick(
				FLYING_PACKET_ACCURATE,
				FLYING_PACKET_CLIENT,
				NEARBY_COLLISION_INACCURACY,
				ENTITY_USE
			);
		} else if (metadata.treatThisFlyPacketAsMovePacket) {
			metadata.setPostTickMotionCandidates(
				processor.afterTickMotionCandidates(
					user, metadata, simulator,
					metadata.lastPosition().mutable().add(metadata.sentOffsetMotion()),
					SENT_OFFSET_MOTION
				)
			);
		}

		metadata.recordTickMovement(hasMovement, hasRotation);
		if (!replayPlayerState.explicitTickEnds && !vehicleMove) {
			metadata.completeClientTick();
			if (packetDrivenItemUse) {
				replayPlayerState.applyInferredActiveItemReplacement(user);
				user.meta().inventory().tickComplete();
			}
		}

		metadata.lastKeyStrafe = metadata.keyStrafe;
		metadata.lastKeyForward = metadata.keyForward;
		metadata.lastOnGround = metadata.onGround;
		metadata.setVerifiedLastPosition(metadata.position(), "recording replay");
	}

	private static void printCollisionSweep(
		PlaybackBlockCacheView blockCache,
		MovementMetadata metadata,
		Simulation simulation
	) {
		Motion attemptedMotion = simulation.result().actualMotion();
		if (attemptedMotion == null) {
			attemptedMotion = simulation.offsetMotion();
		}
		Motion diagnosticMotion = attemptedMotion.copy();
		diagnosticMotion.motionY = Math.max(diagnosticMotion.motionY, metadata.jumpMotion());
		BoundingBox sweep = metadata.boundingBox().expand(diagnosticMotion);
		printSection("Collision sweep");
		diagnosticLine("Swept bounds", formatBoundingBox(sweep));
		int minX = (int) Math.floor(sweep.minX);
		int maxX = (int) Math.floor(sweep.maxX);
		int minY = (int) Math.floor(sweep.minY) - 1;
		int maxY = (int) Math.floor(sweep.maxY);
		int minZ = (int) Math.floor(sweep.minZ);
		int maxZ = (int) Math.floor(sweep.maxZ);
		int printLimit = 128;
		List<String> blocks = new ArrayList<>();
		boolean truncated = false;
		scan:
		for (int x = minX; x <= maxX; x++) {
			for (int z = minZ; z <= maxZ; z++) {
				for (int y = minY; y <= maxY; y++) {
					BlockCacheEntry state = blockCache.stateAt(x, y, z);
					if (state.type() == org.bukkit.Material.AIR) {
						continue;
					}
					if (blocks.size() >= printLimit) {
						truncated = true;
						break scan;
					}
					blocks.add("  (" + x + ", " + y + ", " + z + ") "
						+ state.type() + "#" + state.variantIndex()
						+ " properties=" + state.properties()
						+ System.lineSeparator()
						+ "      shape=" + formatBoundingBoxes(state.collisionShape().elementaryBoxes()));
				}
			}
		}
		diagnosticLine("Non-air blocks", blocks.size() + (truncated ? "+" : ""));
		for (String block : blocks) {
			System.err.println(block);
		}
		if (blocks.isEmpty()) {
			System.err.println("  <no non-air blocks>");
		} else if (truncated) {
			System.err.println("  ... output truncated after " + printLimit + " blocks");
		}
	}

	private static void printFrameTimeline(List<MoveFrame> frames, int failingTick) {
		printSection("Recorded frame timeline");
		System.err.println("  \"-\" means the packet did not contain that field");
		int from = Math.max(0, failingTick - 5);
		int to = Math.min(frames.size() - 1, failingTick + 2);
		for (int tick = from; tick <= to; tick++) {
			MoveFrame frame = frames.get(tick);
			System.err.println(String.format(
				Locale.ROOT,
				"  %s tick %d  position=%s  input=%s%n"
					+ "      rotation=%s  gliding=%s  physicalPose=%s  clientOnGround=%s  blockChanges=%d",
				tick == failingTick ? ">" : " ",
				tick,
				frame.moveTo() == null ? "-" : formatPosition(frame.moveTo()),
				formatInput(frame.input()),
				frame.rotateTo() == null ? "-" : formatRotation(frame.rotateTo()),
				frame.gliding(),
				frame.physicalPose() == null ? "-" : frame.physicalPose(),
				formatRecordedGround(frame.clientOnGround()),
				frame.blocks().size()
			));
			VehicleFrame ride = frame.vehicle();
			if (ride != null) {
				var entity = frame.movementState().vehicle().toEntity();
				System.err.printf(Locale.ROOT,
					"      vehicle=%s#%d  seat=%d  %s  vehicleRotation=%s  riderOnGround=%s  jumpCharge=%s%n",
					entity.entityName(), entity.entityId(), ride.seatIndex(), ride.driving() ? "driving" : "passenger",
					ride.driving() ? formatRotation(ride.rotation()) : "-", formatRecordedGround(ride.riderOnGround()),
					ride.jumpCharge() == null ? "-" : ride.jumpCharge());
			}
		}
	}

	private static void printClosestSimulations(
		SimulationSearch processor,
		User user,
		MovementMetadata metadata,
		Simulator simulator
	) {
		printSection("Closest exhaustive simulations");
		List<Simulation> candidates = processor.exhaustiveTickSearch(
				user, metadata.mutableView(), simulator
			).stream()
			.sorted(Comparator.comparingDouble(simulation -> simulation.positionDifference(metadata.position())))
			.limit(10)
			.collect(Collectors.toList());
		if (candidates.isEmpty()) {
			System.err.println("  <no simulations>");
			return;
		}
		for (int index = 0; index < candidates.size(); index++) {
			Simulation candidate = candidates.get(index);
			System.err.println(String.format(
				Locale.ROOT,
				"  #%02d  loss=%s  config=%s%n"
					+ "       motion=%s  flags=%s",
				index + 1,
				formatDiagnosticDouble(candidate.positionDifference(metadata.position())),
				candidate.configuration(),
				formatMotion(candidate.offsetMotion()),
				formatResultFlags(candidate)
			));
		}
	}

	private static String formatResultFlags(Simulation simulation) {
		var result = simulation.result();
		List<String> flags = new ArrayList<>();
		if (result.onGround()) flags.add("ground");
		if (result.collidedHorizontally()) flags.add("collision-horizontal");
		if (result.collidedVertically()) flags.add("collision-vertical");
		if (result.resetMotionX()) flags.add("reset-x");
		if (result.resetMotionZ()) flags.add("reset-z");
		if (result.step()) flags.add("step");
		if (result.edgeSneak()) flags.add("edge-sneak");
		return flags.isEmpty() ? "none" : String.join(",", flags);
	}

	private static String formatInput(Input input) {
		List<String> keys = new ArrayList<>();
		if (input.forwardKey()) keys.add("forward");
		if (input.backwardKey()) keys.add("backward");
		if (input.leftKey()) keys.add("left");
		if (input.rightKey()) keys.add("right");
		if (input.jumpKey()) keys.add("jump");
		if (input.sneakKey()) keys.add("sneak");
		if (input.sprintKey()) keys.add("sprint");
		return keys.isEmpty() ? "<none>" : String.join("+", keys);
	}

	private static String formatPosition(Position position) {
		return String.format(
			Locale.ROOT,
			"(%.6f, %.6f, %.6f)",
			position.getX(), position.getY(), position.getZ()
		);
	}

	private static String formatMotion(Motion motion) {
		return String.format(
			Locale.ROOT,
			"(%.6f, %.6f, %.6f)",
			motion.motionX(), motion.motionY(), motion.motionZ()
		);
	}

	private static String formatNullableMotion(Motion motion) {
		return motion == null ? "<not recorded>" : formatMotion(motion);
	}

	private static String formatRotation(Rotation rotation) {
		return String.format(
			Locale.ROOT,
			"yaw=%.6f, pitch=%.6f",
			rotation.yaw(), rotation.pitch()
		);
	}

	private static String formatBoundingBox(BoundingBox box) {
		return String.format(
			Locale.ROOT,
			"min=(%.6f, %.6f, %.6f), max=(%.6f, %.6f, %.6f)",
			box.minX, box.minY, box.minZ,
			box.maxX, box.maxY, box.maxZ
		);
	}

	private static String formatBoundingBoxes(List<BoundingBox> boxes) {
		if (boxes.isEmpty()) {
			return "<empty>";
		}
		return boxes.stream()
			.map(MovementRecordingPhysicsTests::formatBoundingBox)
			.collect(Collectors.joining("; "));
	}

	private static Motion motionDifference(Motion first, Motion second) {
		return new Motion(
			first.motionX() - second.motionX(),
			first.motionY() - second.motionY(),
			first.motionZ() - second.motionZ()
		);
	}

	private static String formatDiagnosticDouble(double value) {
		return String.format(Locale.ROOT, "%.9f", value);
	}

	private static void printSection(String title) {
		System.err.println();
		System.err.println("[ " + title.toUpperCase(Locale.ROOT) + " ]");
	}

	private static void diagnosticLine(String label, Object value) {
		System.err.println(String.format(Locale.ROOT, "  %-22s %s", label + ":", value));
	}

	private static void applyActionsForTick(
		List<Action> actions,
		User user,
		int tick
	) {
		applyActionsForTick(actions, user, tick, null);
	}

	private static void applyActionsForTick(
		List<Action> actions, User user, int tick, LegacyItemUseReplay legacyUse
	) {
		applyActionsForTick(actions, user, tick, legacyUse, false);
	}

	private static void applyActionsForTick(
		List<Action> actions, User user, int tick, LegacyItemUseReplay legacyUse, boolean spinEnded
	) {
		MovementMetadata metadata = user.meta().movement();
		int recordedAttackReductions = 0;
		for (Action action : actions) {
			if (action instanceof MotionChange change && change.tickRange().start() == tick) {
				if (change.ofVehicle() && metadata.vehicle() == null) {
					continue;
				}
				SetOrAddMotion update = change.ofVehicle()
					? SetOrAddMotion.pendingForVehicle(change.motion(), change.mode(), metadata.vehicle().entityId())
					: SetOrAddMotion.pendingForPlayer(change.motion(), change.mode());
				update.activate(metadata);
				update.setRunNotAfter(metadata.currentTick() + change.tickRange().end() - change.tickRange().start() - 1);
			} else if (action instanceof ReceiveVelocity velocity) {
				if (velocity.tickRange().start() == tick) {
					Motion motion = velocity.motion();
					long duration = velocity.tickRange().end() - velocity.tickRange().start();
					if (duration <= 0) {
						throw new IllegalStateException("Invalid velocity tick range: " + velocity.tickRange());
					}
					// Live velocity packets are applied by UpdateBrancher after
					// retained post-tick motion candidates have been selected.
					SetOrAddMotion update = SetOrAddMotion.replacement(motion, metadata);
					update.setRunNotAfter(metadata.currentTick() + duration - 1);
					metadata.queueTickAmbiguousUpdate(update);
					metadata.baseMotionXBeforeVelocity = metadata.baseMotionX;
					metadata.baseMotionYBeforeVelocity = metadata.baseMotionY;
					metadata.baseMotionZBeforeVelocity = metadata.baseMotionZ;
					metadata.lastVelocity = motion.copy();
					metadata.activeTick(EXTERNAL_VELOCITY);
					metadata.activeTick(RECEIVED_VELOCITY_PACKET);
					metadata.activeTick(VELOCITY);
				}
			} else if (action instanceof PistonAction piston && piston.frameIndex() == tick) {
				if (user.protocolVersion() >= VER_1_21_2) {
					metadata.pistonTick = metadata.pistonTick.start(piston.movement());
				}
			} else if (action instanceof PistonSlimeAction piston) {
				if (piston.tickRange().start() == tick) {
					long duration = piston.tickRange().end() - piston.tickRange().start();
					if (duration <= 0) {
						throw new IllegalStateException("Invalid piston tick range: " + piston.tickRange());
					}
					PistonActionUpdate update = PistonActionUpdate.openEnded(
						piston.direction(), piston.slimeSources(), metadata
					);
					update.setRunNotAfter(metadata.currentTick() + duration - 1);
					metadata.queueTickAmbiguousUpdate(update);
				}
			} else if (action instanceof ShulkerBoxAction shulker) {
				if (shulker.tickRange().start() == tick) {
					long duration = shulker.tickRange().end() - shulker.tickRange().start();
					if (duration <= 0) {
						throw new IllegalStateException("Invalid shulker-box tick range: " + shulker.tickRange());
					}
					ShulkerBoxActionUpdate update = ShulkerBoxActionUpdate.openEnded(
						shulker.position(), shulker.direction(), shulker.opening(), metadata
					);
					update.setRunNotAfter(metadata.currentTick() + duration - 1);
					metadata.queueTickAmbiguousUpdate(update);
				}
			} else if (action instanceof AttackReduction reduction) {
				if (reduction.tickRange().start() == tick) {
					long duration = reduction.tickRange().end() - reduction.tickRange().start();
					if (duration != 1) {
						throw new IllegalStateException(
							"Invalid attack-reduction tick range: " + reduction.tickRange()
						);
					}
					metadata.queueTickAmbiguousUpdate(Reduce.openEnded(
						reduction.lastActiveInTick(), reduction.mandatory(), metadata
					));
					metadata.activeTick(ATTACK_REDUCE);
					recordedAttackReductions++;
				}
			} else if (action instanceof RainChangeAction rain && rain.frameIndex == tick) {
				metadata.raining = rain.raining;
			} else if (action instanceof ItemCooldownAction cooldown && cooldown.frameIndex == tick) {
				user.meta().inventory().playerInventory().setCooldown(cooldown.group, cooldown.duration);
			} else if (action instanceof ClientTickEndAction end && end.frameIndex() == tick) {
				metadata.inactiveTick(ATTACK_REDUCE);
				user.meta().completeClientTick();
				recordedAttackReductions = 0;
			} else if (action instanceof ItemUsePacketAction itemUse
				&& itemUse.tickRange().start() == tick) {
				// Earlier recorders missed the inactive hand bit when a spin ended. Minecraft
				// only sends a fresh use after the previous use has stopped.
				if (spinEnded && (itemUse.packet() == ItemUsePacketAction.Packet.USE_MAIN_HAND
					|| itemUse.packet() == ItemUsePacketAction.Packet.USE_OFF_HAND)) {
					InventoryMetadata inventory = user.meta().inventory();
					inventory.applyClientItemUseFlags(inventory.activeItemUseSequence(), false, true);
				}
				spinEnded = false;
				if (legacyUse != null) legacyUse.observePacket(user.meta().inventory(), itemUse);
				applyItemUsePacket(user, itemUse);
			} else if (action instanceof ActiveItemReplacementAction replacement
				&& replacement.tickRange().start() == tick) {
				InventoryMetadata inventory = user.meta().inventory();
				inventory.applyClientActiveItemReplacement(
					inventory.activeItemUseSequence(), replacement.replacementType(), replacement.replacementKey()
				);
			}
		}
		if (recordedAttackReductions > 0) {
			metadata.restoreRecordedCombatState(
				Math.max(metadata.reduceTicks(), recordedAttackReductions),
				0,
				metadata.ticksPast(ENTITY_USE)
			);
		}
	}

	private static void applyInputsForTick(
		User user, Input input
	) {
		MovementMetadata movement = user.meta().movement();
		if (user.meta().protocol().sendsInputs()) {
			movement.lastInput = movement.input;
			movement.input = input;
		}
		boolean sprinting = user.meta().protocol().sendsInputs()
			? input.sprintKey() || movement.sprinting && input.forwardKey()
			: input.sprintKey();
		if (movement.sprinting != sprinting) {
			movement.activeTick(SPRINT_CHANGE);
		}
		movement.lastSneaking = movement.sneaking;
		movement.sneaking = input.sneakKey();
		movement.sprinting = sprinting;
	}

	private static boolean isLegacyItemUseSync(
		User user,
		MovementMetadata metadata,
		MoveFrame frame
	) {
		Position position = frame.moveTo();
		// Server-side captures also include position/rotation syncs forwarded by ViaVersion.
		return user.protocolVersion() >= VER_1_17 && user.protocolVersion() <= VER_1_21_5
			&& position != null
			&& frame.rotateTo() != null
			&& position.distance(metadata.verifiedLastPosition()) < 0.00001D;
	}

	private static void applyItemUsePacket(
		User user, ItemUsePacketAction action
	) {
		InventoryMetadata inventory = user.meta().inventory();
		switch (action.packet()) {
			case MOVEMENT_SYNC:
				// Older recordings stored the position/rotation sync preceding use-item.
				break;
			case USE_MAIN_HAND:
				inventory.activateHandIfUsable(PlayerHand.MAIN_HAND);
				break;
			case USE_OFF_HAND:
				inventory.activateHandIfUsable(PlayerHand.OFF_HAND);
				break;
			case RELEASE_USE_ITEM:
				inventory.releaseActiveItem();
				break;
			case CANCEL_USE_ITEM:
				inventory.deactivateHand();
				break;
			case INACTIVE_HAND_METADATA:
			case COMPLETE_ITEM_USE:
				inventory.deactivateHandFromServer();
				break;
			case HELD_ITEM_SLOT:
				int slot = action.slot();
				inventory.receiveHeldItemSlot(slot);
				break;
		}
	}

	// Older captures saw the 1.8 server side of ViaVersion. A pre-use position/rotation
	// sync can survive translation even when the hand request and release are missing.
	private static final class LegacyItemUseReplay {
		// Both normal and slowed movement are possible until the recording establishes use or release.
		private final ThreeTickSimulationSearch unconfirmedSearch = new ThreeTickSimulationSearch(false);
		private boolean pendingSync;
		private long inferredSequence = -1;

		private void observePacket(InventoryMetadata inventory, ItemUsePacketAction action) {
			pendingSync = action.packet() == ItemUsePacketAction.Packet.MOVEMENT_SYNC;
			if ((action.packet() == ItemUsePacketAction.Packet.USE_MAIN_HAND
				|| action.packet() == ItemUsePacketAction.Packet.USE_OFF_HAND) && isInferred(inventory)) {
				// The captured packet supplies the actual hand and starts a confirmed use.
				inventory.deactivateHand();
			}
		}

		private ThreeTickSimulationSearch searchForMove(
			InventoryMetadata inventory, ThreeTickSimulationSearch strictSearch
		) {
			if (pendingSync && !inventory.handActive() && inventory.activateHandIfUsable(PlayerHand.MAIN_HAND)) {
				inferredSequence = inventory.activeItemUseSequence();
			}
			pendingSync = false;
			// This adapter only handles server-side captures with ambiguous translated hand packets.
			boolean serverSwordUse = inventory.handActive() && inventory.activeItemType().name().endsWith("_SWORD");
			return isInferred(inventory) || serverSwordUse ? unconfirmedSearch : strictSearch;
		}

		private void observeMovement(InventoryMetadata inventory, Simulation simulation) {
			var input = simulation.configuration();
			if (isInferred(inventory) && !input.isHandActive() && (input.forward() != 0 || input.strafe() != 0)) {
				inventory.deactivateHand();
			}
		}

		private boolean isInferred(InventoryMetadata inventory) {
			return inventory.handActive() && inferredSequence == inventory.activeItemUseSequence();
		}
	}

	private static void applyPacketDrivenItemUseBeforePhysics(
		User user, boolean hasMovement
	) {
		InventoryMetadata inventory = user.meta().inventory();
		inventory.updateSlotSwitch();
		inventory.deferScheduledItemReleaseUntilTickEnd(hasMovement);
		inventory.clearItemUseTickTransitions();
	}

	private static void applyRecordedPoseBeforeTick(
		User user,
		MovementMetadata metadata,
		Pose recordedPose
	) {
		if (recordedPose == null) {
			return;
		}
		// Older recordings store Intave's derived pose. Keep the client's end-of-tick pose
		// when the recorder missed a swim start just above the surface or crouched in flight.
		if (metadata.isSwimming() && !metadata.inWater() && metadata.pose() == Pose.SWIMMING) {
			return;
		}
		if (user.protocolVersion() >= VER_1_14
			&& metadata.flying()
			&& recordedPose == Pose.CROUCHING) {
			return;
		}
		metadata.setPose(recordedPose);
	}

	private static void applyAttributesForTick(
		MovementRecording recording,
		User user,
		int tick
	) {
		var attributes = recording.attributesForFrame(tick);
		if (!attributes.isEmpty()) {
			var abilities = user.meta().abilities();
			abilities.replaceAttributeSnapshot(attributes);
			var movementSpeed = abilities.findAttribute(AttributeType.MOVEMENT_SPEED);
			user.meta().movement().hasSprintSpeed = movementSpeed != null
				&& AbilityMetadata.hasSprintModifier(abilities.modifiersOf(movementSpeed));
		}
	}

	private static int firstPositionFrame(List<MoveFrame> frames) {
		for (int i = 0; i < frames.size(); i++) {
			if (frames.get(i).moveTo() != null) {
				return i;
			}
		}
		return -1;
	}

	private static Location locationOf(
		World world,
		Position position,
		Rotation rotation
	) {
		Location location = position.toLocation(world);
		location.setYaw(rotation.yaw());
		location.setPitch(rotation.pitch());
		return location;
	}

	static List<Path> findMovementRecordings() throws IOException {
		return findMovementRecordings(Paths.get("src", "test", "resources", "physics_test_runs"));
	}

	static List<Path> findMovementRecordings(Path recordingRoot) throws IOException {
		try (Stream<Path> paths = Files.walk(recordingRoot)) {
			return paths
				.filter(Files::isRegularFile)
				.filter(path -> path.getFileName().toString().endsWith(".ptr"))
				.sorted()
				.collect(Collectors.toList());
		} catch (NoSuchFileException ignored) {
			return List.of();
		}
	}

	static String resourcePathOf(Path recordingPath) {
		Path resourcesRoot = Paths.get("src", "test", "resources");
		return resourcesRoot.relativize(recordingPath).toString().replace('\\', '/');
	}
}

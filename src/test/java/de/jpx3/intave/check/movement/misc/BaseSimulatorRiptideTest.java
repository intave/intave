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

package de.jpx3.intave.check.movement.misc;

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.block.cache.PlaybackBlockCacheView;
import de.jpx3.intave.block.physics.BlockPhysics;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.evaluation.DefaultSimulationEvaluator;
import de.jpx3.intave.check.movement.search.PostTickMotionType;
import de.jpx3.intave.check.movement.search.RedoSimulationSearch;
import de.jpx3.intave.check.movement.search.ThreeTickSimulationSearch;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.entity.size.HitboxSize;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemEnchantments;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.test.record.MaterialVariantStore;
import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.player.PlayerHandTracker;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.*;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static de.jpx3.intave.check.movement.environment.MoveMetric.RIPTIDE_SPIN;
import static de.jpx3.intave.packet.contract.PacketType.Client.BLOCK_DIG;
import static de.jpx3.intave.share.PlayerDigAction.*;
import static de.jpx3.intave.share.PlayerHand.*;
import static de.jpx3.intave.user.meta.ProtocolMetadata.*;
import static org.junit.jupiter.api.Assertions.*;

final class BaseSimulatorRiptideTest {
  private static final double LIFT = 1.1999999F;
  private static final double REST = -0.08D * 0.98F;
  private static final double LAUNCH = 3.0D + REST;
  private static final double NEXT = (LAUNCH - 0.08D) * 0.98F;
  private static final double EPSILON = 1.0E-8;
  private final DefaultSimulationEvaluator evaluator = new DefaultSimulationEvaluator();
  private final PlayerHandTracker hands = new PlayerHandTracker();
  private User user;
  private MovementMetadata movement;
  private PlaybackBlockCacheView blocks;

  @AfterEach
  void reset() {
    if (user != null) UserRepository.unregisterUser(user.player());
    user = null;
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
    BlockPhysics.setup(MinecraftVersions.VER1_21_4);
  }

  @TestFactory
  List<DynamicTest> launches() {
    List<DynamicTest> tests = new ArrayList<>();
    for (int protocol : new int[]{VER_1_21_2, VER_1_21_9, VER_1_21_11, VER_26_2, VER_26_3, VER_26_4}) {
      tests.add(scenario(protocol, "unobstructed", 0.5, this::launchIncludesLiftOnceAndCarriesOnlyTravelVelocity));
      tests.add(scenario(protocol, "airborne", 0.5, this::airborneLaunchAddsImpulseWithoutGroundLift));
      tests.add(scenario(protocol, "entity hit", 0.5, this::spinReversesVelocityAfterGravity));
      tests.add(scenario(protocol, "overhang", 0.85, this::angledLaunchClipsOverhangBeforeClearingItsEdge));
    }
    return tests;
  }

  private DynamicTest scenario(int protocol, String name, double x, Runnable test) {
    return DynamicTest.dynamicTest(protocol + " " + name, () -> {
      try {
        setup(protocol, x);
        test.run();
      } finally {
        reset();
      }
    });
  }

  private void launchIncludesLiftOnceAndCarriesOnlyTravelVelocity() {
    release(MAIN_HAND, 10, RELEASE_USE_ITEM);
    tick(0, LIFT + LAUNCH);
    assertFalse(movement.onGround);
    assertEquals(NEXT, movement.baseMotionY(), EPSILON);
    tick(0, NEXT);
    assertEquals((NEXT - 0.08D) * 0.98F, movement.baseMotionY(), EPSILON);
  }

  private void airborneLaunchAddsImpulseWithoutGroundLift() {
    movement.setOnGround(false);
    movement.setLastOnGround(false);
    release(MAIN_HAND, 10, RELEASE_USE_ITEM);
    assertFalse(movement.onGroundWithRiptide());
    tick(0, LAUNCH);
    assertEquals(NEXT, movement.baseMotionY(), EPSILON);
    tick(0, NEXT);
  }

  private void spinReversesVelocityAfterGravity() {
    entity(83.5, true);
    release(MAIN_HAND, 10, RELEASE_USE_ITEM);
    tick(0, LIFT + LAUNCH);
    assertEquals(-0.2D * NEXT, movement.baseMotionY(), EPSILON);
    tick(0, -0.2D * NEXT);
    assertEquals((-0.2D * NEXT - 0.08D) * 0.98F, movement.baseMotionY(), EPSILON);
  }

  private void angledLaunchClipsOverhangBeforeClearingItsEdge() {
    blocks.updateBlocks(Map.of(new BlockPosition(1, 85, 0), MaterialVariantStore.of(Material.OAK_TRAPDOOR, 0)));
    release(MAIN_HAND, 10, RELEASE_USE_ITEM);
    // The release uses the rotation sent with this movement. Y clips before X clears the trapdoor.
    movement.setRotation(90, -80);
    // At -80 degrees Mth.sin uses index -14563 before 26.4 and rounds to -14564 thereafter.
    double x = user.protocolVersion() >= VER_26_4 ? -0.52081865F : -0.5208272F;
    tick(x, 85.8125D - 1.8F - 80.0D);
    assertTrue(movement.collidedVertically);
    assertFalse(movement.onGround);
    assertEquals(REST, movement.baseMotionY(), EPSILON);
    assertEquals(x * 0.91F, movement.baseMotionX(), EPSILON);
    tick(x * 0.91F, REST);
  }

  @Test
  void speculativeLaunchDoesNotConsumeTheReleaseOrMoveThePlayer() {
    setup(VER_1_21_11, 0.5);
    release(MAIN_HAND, 10, RELEASE_USE_ITEM);
    var snapshot = movement.immutableCopy();
    var branch = snapshot.mutableView();
    var velocity = Simulators.PLAYER.simulatePreTick(user, branch.mutableBaseMotionCopy(), branch);
    assertEquals(LAUNCH, velocity.motionY, EPSILON);
    assertEquals(80 + LIFT, branch.travelStartY(), EPSILON);
    assertFalse(branch.onGround());
    assertFalse(branch.riptideSpin().pending());
    assertTrue(snapshot.riptideSpin().pending());
    assertTrue(movement.riptideSpin().pending());
    assertTrue(movement.onGround());
    assertEquals(80, movement.travelStartY(), EPSILON);
    tick(0, LIFT + LAUNCH);
    assertEquals(LAUNCH, movement.simulationResult().travelOffset().motionY, EPSILON);
  }

  @Test
  void predictedLaunchCannotAlsoClaimTheRiptideAllowance() {
    setup(VER_1_21_11, 0.5);
    release(MAIN_HAND, 10, RELEASE_USE_ITEM);
    double predicted = LIFT + LAUNCH;
    movement.updateMovement(movement.position().add(1, predicted + 1, 0), null);
    var branch = movement.mutableView();
    Simulators.PLAYER.simulatePreTick(user, branch.mutableBaseMotionCopy(), branch);
    assertTrue(evaluator.calculateVerticalViolationIncrease(user, branch, predicted, false, false, new HashSet<>()) > 0);
    assertTrue(evaluator.calculateHorizontalViolationIncrease(user, branch, 0, 0, false, false, new HashSet<>()) > 0);
  }

  @Test
  void ceilingClipsTheLiftAndCancelsTheUpwardImpulseBeforeTravel() {
    setup(VER_26_2, 0.85);
    blocks.updateBlocks(Map.of(new BlockPosition(1, 82, 0), MaterialVariantStore.of(Material.STONE, 0)));
    release(MAIN_HAND, 10, RELEASE_USE_ITEM);
    tick(0, 2.0D - 1.8F);
    assertEquals(REST, movement.baseMotionY(), EPSILON);
    tick(0, REST);
  }

  @Test
  void leavingShallowWaterUsesAirTravelEvenWithoutRain() {
    setup(VER_1_21_11, 0.5);
    movement.raining = false;
    blocks.updateBlocks(Map.of(new BlockPosition(0, 80, 0), MaterialVariantStore.of(Material.WATER, 0)));
    movement.setInWater(true);
    release(MAIN_HAND, 10, RELEASE_USE_ITEM);
    tick(0, LIFT + LAUNCH);
    assertFalse(movement.inWater());
    assertEquals(NEXT, movement.baseMotionY(), EPSILON);
  }

  @Test
  void clippedLiftAppliesSoulSandSlowingBeforeHorizontalTravel() {
    setup(VER_1_21_11, 0.85, Material.SOUL_SAND, 79.875D);
    blocks.updateBlocks(Map.of(new BlockPosition(1, 82, 0), MaterialVariantStore.of(Material.STONE, 0)));
    release(MAIN_HAND, 10, RELEASE_USE_ITEM);
    movement.setRotation(90, 0);
    double dx = -3.0D * 0.4F;
    tick(dx, 82.0D - 1.8F - 79.875D);
    assertEquals(dx * 0.91F, movement.baseMotionX(), EPSILON);
    assertEquals(REST, movement.baseMotionY(), EPSILON);
  }

  @Test
  void aClientWithoutTickEndsKeepsTheLegacyAllowance() {
    setup(VER_1_21, 0.5);
    release(MAIN_HAND, 2, RELEASE_USE_ITEM);
    assertNull(movement.riptideSpin());
    assertEquals(0, movement.ticksPast(RIPTIDE_SPIN));
    movement.updateMovement(movement.position().add(0, LIFT + LAUNCH, 0), null);
    assertEquals(0, evaluator.calculateVerticalViolationIncrease(user, movement, 0, false, false, new HashSet<>()));
  }

  @Test
  void spinExpiresAfterTwentyRealClientTicks() {
    setup(VER_1_21_11, 0.5);
    release(MAIN_HAND, 10, RELEASE_USE_ITEM);
    tick(0, LIFT + LAUNCH);
    assertEquals(Pose.STANDING, movement.pose());
    movement.autoSpinAttack = true;
    for (int i = 1; i < 19; i++) user.meta().completeClientTick();
    assertNotNull(movement.riptideSpin());
    user.meta().completeClientTick();
    assertNull(movement.riptideSpin());
    assertEquals(Pose.SPIN_ATTACK, movement.pose());
    movement.autoSpinAttack = false;
    user.meta().completeClientTick();
    assertEquals(Pose.STANDING, movement.pose());
  }

  @Test
  void webSlowsOnlyTheLiftAndClearsTheImpulse() {
    setup(VER_1_21_11, 0.5);
    movement.setMotionMultiplier(new org.bukkit.util.Vector(0.25, 0.05F, 0.25));
    movement.setInWeb(true);
    release(MAIN_HAND, 10, RELEASE_USE_ITEM);
    tick(0, LIFT * 0.05F);
    assertEquals(REST, movement.baseMotionY(), EPSILON);
    assertNull(movement.motionMultiplier());
    tick(0, -LIFT * 0.05F);
    assertTrue(movement.onGround);
  }

  @Test
  void spinIgnoresItemsAndCanHitALivingEntityOnTheNextTick() {
    setup(VER_1_21_11, 0.5);
    entity(83.5, false);
    release(MAIN_HAND, 10, RELEASE_USE_ITEM);
    tick(0, LIFT + LAUNCH);
    assertEquals(NEXT, movement.baseMotionY(), EPSILON);
    entity(86.5, true);
    tick(0, NEXT);
    assertEquals(-0.2D * (NEXT - 0.08D) * 0.98F, movement.baseMotionY(), EPSILON);
  }

  @Test
  void aTridentOnItsLastPointOfDurabilityCannotLaunch() {
    setup(VER_1_21_11, 0.5);
    var stack = trident(3);
    stack.setComponents(stack.components().with(MinecraftKey.withDefaultNamespace("damage"), ItemComponentValue.of(249)));
    equip(stack, item("stone"));
    assertFalse(user.meta().inventory().activateHandIfUsable(MAIN_HAND));
    finish(RELEASE_USE_ITEM);
    assertTrue(movement.ticksPast(RIPTIDE_SPIN) >= 4);
  }

  @Test
  void aShieldReleaseDoesNotAuthorizeAnOffhandTridentLaunch() {
    setup(VER_1_21_11, 0.5);
    equip(item("shield"), trident(3));
    release(MAIN_HAND, 12, RELEASE_USE_ITEM);
    assertFalse(movement.onGroundWithRiptide());
    assertTrue(movement.ticksPast(RIPTIDE_SPIN) >= 4);
    movement.updateMovement(movement.position().add(0, LIFT + LAUNCH, 0), null);
    assertTrue(evaluator.calculateVerticalViolationIncrease(user, movement, 0, false, false, new HashSet<>()) > 0);
  }

  @Test
  void onlyTheReleasedTridentsLevelCounts() {
    setup(VER_1_21_11, 0.5);
    equip(trident(3), trident(1));
    release(OFF_HAND, 10, RELEASE_USE_ITEM);
    assertEquals(1, movement.highestLocalRiptideLevel());
    tick(0, LIFT + 1.5D + REST);
  }

  @Test
  void shortChargeDropCancelAndServerResetDoNotLaunch() {
    setup(VER_26_4, 0.5);
    release(MAIN_HAND, 9, RELEASE_USE_ITEM);
    assertTrue(movement.ticksPast(RIPTIDE_SPIN) >= 4);
    release(MAIN_HAND, 10, DROP_ITEM);
    assertTrue(movement.ticksPast(RIPTIDE_SPIN) >= 4);
    release(MAIN_HAND, 10, CANCEL_USE_ITEM);
    assertTrue(movement.ticksPast(RIPTIDE_SPIN) >= 4);
    charge(MAIN_HAND, 10);
    user.meta().inventory().deactivateHandFromServer();
    assertTrue(movement.ticksPast(RIPTIDE_SPIN) >= 4);
  }

  @Test
  void spinEndStopsAnUnconfirmedChargeBeforeTheNextTridentUse() {
    setup(VER_26_3, 0.5);
    movement.setInWater(true);
    var inventory = user.meta().inventory();
    charge(MAIN_HAND, 17);
    long oldUse = inventory.activeItemUseSequence();
    assertTrue(inventory.applyClientItemUseFlags(oldUse, false, true));
    assertNull(movement.riptideSpin());
    charge(MAIN_HAND, 9);
    assertFalse(inventory.applyClientItemUseFlags(oldUse, false, true));
    assertTrue(inventory.handActive());
    finish(RELEASE_USE_ITEM);
    assertNull(movement.riptideSpin());
    assertTrue(movement.ticksPast(RIPTIDE_SPIN) >= 4);
  }

  @Test
  void dryPlayerDoesNotStartChargingBeforeWaterEntry() {
    setup(VER_26_3, 0.5);
    movement.raining = false;
    var inventory = user.meta().inventory();
    for (int tick = 0; tick < 8; tick++) {
      if (tick % 4 == 0) assertFalse(inventory.activateHandIfUsable(MAIN_HAND));
      inventory.tickComplete();
    }
    assertFalse(inventory.handActive());
    movement.setInWater(true);
    release(MAIN_HAND, 6, RELEASE_USE_ITEM);
    assertNull(movement.riptideSpin());
    assertTrue(movement.ticksPast(RIPTIDE_SPIN) >= 4);
    release(MAIN_HAND, 10, RELEASE_USE_ITEM);
    assertNotNull(movement.riptideSpin());
  }

  @Test
  void rainMustStillBePresentAtRelease() {
    setup(VER_1_21_11, 0.5);
    charge(MAIN_HAND, 10);
    movement.raining = false;
    finish(RELEASE_USE_ITEM);
    assertTrue(movement.ticksPast(RIPTIDE_SPIN) >= 4);
  }

  private void tick(double dx, double dy) {
    var search = RedoSimulationSearch.of(new ThreeTickSimulationSearch(true), evaluator);
    var sent = movement.position().add(dx, dy, 0);
    movement.updateMovement(sent, movement.rotation());
    var simulator = Simulators.PLAYER;
    var simulation = search.greedyFuzzyTickSearch(user, movement.mutableView(), simulator).simulation();
    assertEquals(dx, simulation.offsetMotion().motionX, EPSILON);
    assertEquals(dy, simulation.offsetMotion().motionY, EPSILON);
    assertEquals(0.0, simulation.offsetMotion().motionZ, EPSILON);
    simulation.environment().commitTo(movement);
    movement.assumeOccurred(simulation);
    assertEquals(0.0, evaluator.calculateVerticalViolationIncrease(user, movement,
      simulation.offsetMotion().motionY, false, movement.collidedWithEntity(), new HashSet<>()));
    movement.inactiveTick(RIPTIDE_SPIN);
    movement.setPostTickMotionCandidates(search.afterTickMotionCandidates(
      user, movement, simulator, sent, PostTickMotionType.SENT_OFFSET_MOTION
    ));
    movement.setLastOnGround(movement.onGround());
    movement.setVerifiedLastPosition(sent, "Riptide movement");
    movement.recordTickMovement(true, true);
    user.meta().completeClientTick();
  }

  private void entity(double y, boolean living) {
    var type = new EntityTypeData(living ? "Zombie" : "Item", HitboxSize.playerDefault(), 1, living, 1);
    var entity = new Entity(living ? 42 : 43, type, false);
    entity.setPosition(0.5, y, 0.5);
    entity.setResponseTracingEnabled(true);
    user.meta().connection().tracedEntities().add(entity);
  }

  private void release(PlayerHand hand, int ticks, PlayerDigAction action) {
    charge(hand, ticks);
    finish(action);
  }

  private void charge(PlayerHand hand, int ticks) {
    var inventory = user.meta().inventory();
    assertTrue(inventory.activateHandIfUsable(hand));
    for (int i = 0; i < ticks; i++) inventory.tickComplete();
  }

  private void finish(PlayerDigAction action) {
    MutableBlockDigPacket dig = WirePackets.createPlayPacket(BLOCK_DIG, user.protocolVersion());
    dig.setAction(action);
    dig.setBlockPosition(BlockPosition.ORIGIN);
    dig.setDirection(Direction.DOWN);
    hands.receiveBlockDigging(user, dig);
    assertFalse(user.meta().inventory().handActive());
  }

  private ItemStack item(String name) {
    return new ItemStack(MinecraftKey.withDefaultNamespace(name), 1, user.protocolVersion());
  }

  private ItemStack trident(int level) {
    var stack = item("trident");
    stack.setEnchantments(ItemEnchantments.of(Map.of(MinecraftKey.withDefaultNamespace("riptide"), level)));
    return stack;
  }

  private void equip(ItemStack main, ItemStack offhand) {
    var inventory = user.meta().inventory();
    inventory.playerInventory().update(user.protocolVersion(), 0, false, Map.of(36, main, 45, offhand), false, null).run();
    inventory.setHeldItemSlot(0);
  }

  private void setup(int protocol, double x) {
    setup(protocol, x, Material.STONE, 80.0D);
  }

  private void setup(int protocol, double x, Material floor, double y) {
    MinecraftVersion version = Map.of(
      VER_1_21, MinecraftVersions.VER1_21_1,
      VER_1_21_2, MinecraftVersions.VER1_21_2,
      VER_1_21_9, new MinecraftVersion("1.21.10"),
      VER_1_21_11, new MinecraftVersion("1.21.11"),
      VER_26_2, MinecraftVersions.VER26_2,
      VER_26_3, MinecraftVersions.VER26_3,
      VER_26_4, MinecraftVersions.VER26_4
    ).get(protocol);
    MinecraftVersion.setCurrent(version);
    BlockPhysics.setup(version);
    var recording = MovementRecording.create(protocol, version);
    recording.collisionShapes().put(Material.STONE, Map.of(0, BlockShapes.originCube()));
    recording.collisionShapes().put(Material.SOUL_SAND, Map.of(0, BoundingBox.originFromX16(0, 0, 0, 16, 14, 16)));
    recording.collisionShapes().put(Material.OAK_TRAPDOOR, Map.of(0, BoundingBox.originFromX16(0, 13, 0, 16, 16, 16)));
    blocks = new PlaybackBlockCacheView(recording);
    blocks.updateBlocks(Map.of(new BlockPosition(0, 79, 0), MaterialVariantStore.of(floor, 0)));
    var start = Position.of(x, y, 0.5);
    var world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
      case "isChunkLoaded", "isChunkInUse" -> true;
      case "hasStorm", "isThundering" -> throw new AssertionError("Unexpected Bukkit weather query");
      default -> null;
    });
    UUID id = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "isDead" -> false;
      case "getLocation" -> start.toLocation(world);
      case "getUniqueId" -> id;
      default -> null;
    });
    user = UserFactory.createTestUserFor(player, (ignored, key) -> switch (key) {
      case "blockCache" -> blocks;
      case "protocolVersion" -> protocol;
      default -> null;
    });
    UserRepository.manuallyRegisterUser(player, user);
    movement = user.meta().movement();
    movement.raining = true;
    movement.updateMovement(start, new Rotation(90F, -90F));
    movement.setVerifiedLastPosition(start, "standing on launch block");
    movement.setLastPosition(start);
    movement.setLastOnGround(true);
    movement.onGround = true;
    movement.setBaseMotion(0, REST, 0);
    movement.setFrictionMaterial(floor);
    movement.setCollideMaterial(floor);
    movement.setSimulator(Simulators.PLAYER);
    movement.setStepHeight(Simulators.PLAYER.stepHeight(user));
    equip(trident(3), item("stone"));
  }
}

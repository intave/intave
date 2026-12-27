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

package de.jpx3.intave.check.interaction;

import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.check.interaction.interaction.BlockInteraction;
import de.jpx3.intave.check.interaction.interaction.BlockRaytraceCheck;
import de.jpx3.intave.check.interaction.interaction.BlockRaytraceCheck.PreprocessResult;
import de.jpx3.intave.check.interaction.interaction.InteractionType;
import de.jpx3.intave.check.interaction.interaction.RaytraceEvaluation;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.PositionAndRotation;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.ProtocolVersions;
import de.jpx3.intave.world.raytrace.Raytracing;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.*;

final class InteractionShapeBreakTest {
  private User user;
  private BlockRaytraceCheck check;
  private Material tool = Material.DIAMOND_AXE;

  @AfterEach
  void close() {
    if (user != null) UserRepository.unregisterUser(user.player());
  }

  @Test
  void minimumScaleKeepsTheRayAboveTheBottomEdgeOfTheBlock() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 64, 2);
    setup(target, Material.STONE, BlockShapes.originCube());
    var movement = user.meta().movement();
    for (double base : new double[]{0, 0.05, 0.0625}) {
      user.meta().abilities().modifyBaseValue(AttributeType.SCALE, base);
      movement.setPose(Pose.STANDING);
      assertEquals(1.62F / 16, movement.eyeHeight());
      assertTrue(evaluate(target, 3.4F, Direction.NORTH).isValid());
      assertEquals(PreprocessResult.OK, click(target, 0.5, 0.5, 0, 3.4F, InteractionType.PLACE));
      assertEquals(PreprocessResult.FAILED_CRITICAL, click(target, 0.5, 0.5, 0, 5.0F, InteractionType.PLACE));
      movement.setPose(Pose.CROUCHING);
      assertEquals(1.27F / 16, movement.eyeHeight());
      assertTrue(evaluate(target, 2.7F, Direction.NORTH).isValid());
      assertEquals(PreprocessResult.OK, click(target, 0.5, 0.5, 0, 2.7F, InteractionType.PLACE));
    }
  }

  @Test
  void miningThroughComposterOpeningUsesTopFaceAtInnerWall() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 64, 2);
    setup(target, Material.COMPOSTER, BlockShapes.optimizedMerge(
      BoundingBox.originFrom(0, 0, 0, 1, 0.125, 1),
      BoundingBox.originFrom(0, 0.125, 0, 1, 1, 0.125),
      BoundingBox.originFrom(0, 0.125, 0.875, 1, 1, 1),
      BoundingBox.originFrom(0, 0.125, 0.125, 0.125, 1, 0.875),
      BoundingBox.originFrom(0.875, 0.125, 0.125, 1, 1, 0.875)
    ));

    assertOpeningAndOuterWall(target);
  }

  @Test
  void miningThroughCauldronOpeningUsesTopFaceAtInnerWall() throws ReflectiveOperationException {
    tool = Material.DIAMOND_PICKAXE;
    var target = new BlockPosition(0, 64, 2);
    // At x = 0.5 the ray crosses the two walls and the floor between the feet.
    setup(target, Material.CAULDRON, BlockShapes.optimizedMerge(
      BoundingBox.originFrom(0, 3 / 16.0, 0, 1, 0.25, 1),
      BoundingBox.originFrom(0, 0.25, 0, 1, 1, 0.125),
      BoundingBox.originFrom(0, 0.25, 0.875, 1, 1, 1)
    ));

    assertOpeningAndOuterWall(target);

    // A full-cube override would change this underside hit between the feet to NORTH.
    var underside = Raytracing.blockRayTrace(user,
      new RawVector3d(0.5, 63.8, 0.5), new RawVector3d(0.5, 64.4, 4));
    assertEquals(Direction.DOWN, underside.sideHit);
    assertEquals(64.1875, underside.hitVec.y(), 1e-6);
  }

  @Test
  void miningThroughHopperBowlKeepsTheInnerWallHit() throws ReflectiveOperationException {
    tool = Material.DIAMOND_PICKAXE;
    var target = new BlockPosition(0, 64, 2);
    setup(target, Material.HOPPER, hopper(false));
    assertOpeningAndOuterWall(target);

    // A downward outlet leaves the north side open below the rim.
    var underside = Raytracing.blockRayTrace(user,
      new RawVector3d(0.5, 64.35, 0.5), new RawVector3d(0.5, 64.95, 4));
    assertEquals(Direction.DOWN, underside.sideHit);
    assertEquals(64.625, underside.hitVec.y(), 1e-6);
  }

  @Test
  void miningTheNorthOutletFromAboveUsesTheNorthFace() throws ReflectiveOperationException {
    tool = Material.DIAMOND_PICKAXE;
    var target = new BlockPosition(0, 65, 2);
    setup(target, Material.HOPPER, hopper(true));
    var result = evaluate(target, 4.25f, Direction.NORTH);
    assertEquals(Direction.NORTH, result.raycastResult().sideHit);
    assertTrue(result.isValid());
    assertEquals(65.5, result.raycastResult().hitVec.y(), 1e-6);
    assertTrue(evaluate(target, 4.25f, Direction.UP).wrongBlockFace());
  }

  private BlockShape hopper(boolean north) {
    return BlockShapes.optimizedMerge(
      BoundingBox.originFrom(0, 0.625, 0, 1, 0.6875, 1),
      BoundingBox.originFrom(0, 0.6875, 0, 1, 1, 0.125),
      BoundingBox.originFrom(0, 0.6875, 0.875, 1, 1, 1),
      BoundingBox.originFrom(0.25, 0.25, 0.25, 0.75, 0.625, 0.75),
      north ? BoundingBox.originFrom(0.375, 0.25, 0, 0.625, 0.5, 0.25)
        : BoundingBox.originFrom(0.375, 0, 0.375, 0.625, 0.25, 0.625)
    );
  }

  private void assertOpeningAndOuterWall(BlockPosition target) {
    // The 26.3 client sends UP for both dig actions while aiming at the far inside wall.
    var result = evaluate(target, 17.22f, Direction.UP);
    assertEquals(Direction.UP, result.raycastResult().sideHit);
    assertTrue(result.isValid());
    assertEquals(target, result.raycastResult().getBlockPos());
    assertEquals(2.875, result.raycastResult().hitVec.z(), 1e-6);
    assertTrue(evaluate(target, 17.22f, Direction.NORTH).wrongBlockFace());
    assertTrue(evaluate(target, 30, Direction.NORTH).isValid());
    assertTrue(evaluate(target, 30, Direction.UP).wrongBlockFace());
  }

  @Test
  void breakingScaffoldingFromBelowUsesEntryFaceOnlyWhenTheOutlineWasHit() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 2);
    // At x = 0.5 both rays pass between the corner posts.
    setup(target, Material.SCAFFOLDING, BoundingBox.originFrom(0, 0.875, 0, 1, 1, 1));

    var result = evaluate(target, -7.3f, Direction.NORTH, PlayerDigAction.START_DESTROY_BLOCK);
    assertEquals(Direction.NORTH, result.raycastResult().sideHit);
    assertTrue(result.isValid());
    assertEquals(65.875, result.raycastResult().hitVec.y(), 1e-6);
    assertTrue(evaluate(target, -7.3f, Direction.DOWN, PlayerDigAction.START_DESTROY_BLOCK).wrongBlockFace());
    assertTrue(evaluate(target, 0, Direction.NORTH, PlayerDigAction.START_DESTROY_BLOCK).hitMiss());
  }

  @Test
  void hittingUndersideOfTopTrapdoorKeepsOutlineFace() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 2);
    setup(target, Material.OAK_TRAPDOOR, BoundingBox.originFrom(0, 0.8125, 0, 1, 1, 1));
    assertTrue(evaluate(target, -5.5f, Direction.DOWN).isValid());
    assertTrue(evaluate(target, -5.5f, Direction.NORTH).wrongBlockFace());
  }

  @Test
  void speculativeRaysRespectTheBlockRangeAttributeAtTheChestOutline() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 6);
    setup(target, Material.CHEST, BlockShapes.column(14, 0, 14));
    user.meta().abilities().modifyBaseValue(AttributeType.BLOCK_INTERACTION_RANGE, 5.25);
    double surface = target.getZ() + 1.0 / 16;
    assertEquals(PreprocessResult.OK, click(target, 0.5, surface - 5.25));
    assertEquals(PreprocessResult.FAILED_CRITICAL, click(target, 0.5, surface - 5.26));
  }

  @Test
  void legacyPlacementsRespectSurvivalAndCreativeReach() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 6);
    setup(target, Material.STONE, BlockShapes.originCube(), ProtocolVersions.VER_1_8);
    user.meta().abilities().setGameMode(de.jpx3.intave.share.GameMode.SURVIVAL);
    assertEquals(PreprocessResult.OK, click(target, 0.5, 1.5, InteractionType.PLACE));
    assertEquals(PreprocessResult.FAILED_CRITICAL, click(target, 0.5, 1.49, InteractionType.PLACE));
    user.meta().abilities().setGameMode(de.jpx3.intave.share.GameMode.CREATIVE);
    assertEquals(PreprocessResult.OK, click(target, 0.5, 1.0, InteractionType.PLACE));
    assertEquals(PreprocessResult.FAILED_CRITICAL, click(target, 0.5, 0.99, InteractionType.PLACE));
  }

  @Test
  void omittedPositionExtendsPlacementReachIn1_18_1() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 6);
    setup(target, Material.STONE, BlockShapes.originCube(), ProtocolVersions.VER_1_18);
    user.meta().movement().lastPositionUpdate = 1;
    assertEquals(PreprocessResult.OK, click(target, 0.5, 6 - 4.529, InteractionType.PLACE));
    assertEquals(PreprocessResult.FAILED_CRITICAL, click(target, 0.5, 6 - 4.531, InteractionType.PLACE));
  }

  @Test
  void finalRaytraceAcceptsTheExactUncertaintyLimitForMining() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 6);
    setup(target, Material.STONE, BlockShapes.originCube(), ProtocolVersions.VER_1_18);
    user.meta().movement().lastPositionUpdate = 1;
    var start = new BlockInteraction(1, null, user.player().getWorld(), user.player(), target, Direction.NORTH.getIndex(),
      InteractionType.START_BREAK, tool, null, PlayerHand.MAIN_HAND, PlayerDigAction.START_DESTROY_BLOCK,
      Float.NaN, Float.NaN, Float.NaN, 1);
    start.capturePositionUncertainty(user);
    // At 4.53 the initial 0.03 offset ends exactly on the face. The final pass can trace through it.
    var origin = new PositionAndRotation(0.5, 64, 6 - 4.53, 0, 0);
    assertEquals(BlockRaytraceCheck.Decision.ALLOW, check.check(user, start, origin, origin));
    assertEquals(target, start.raytraceResult().getBlockPos());
  }

  @Test
  void omittedPositionDoesNotExtendPlacementReachIn1_18_2() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 6);
    setup(target, Material.STONE, BlockShapes.originCube(), ProtocolVersions.VER_1_18_2);
    user.meta().movement().lastPositionUpdate = 1;
    assertEquals(PreprocessResult.OK, click(target, 0.5, 6 - 4.5, InteractionType.PLACE));
    // Even the tiny threshold still used by movement simulation must not extend block reach.
    assertEquals(PreprocessResult.FAILED_CRITICAL, click(target, 0.5, 6 - 4.50000001, InteractionType.PLACE));
  }

  @Test
  void omittedPositionsDoNotExtendModernCustomBlockRange() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 6);
    setup(target, Material.STONE, BlockShapes.originCube());
    user.meta().abilities().modifyBaseValue(AttributeType.BLOCK_INTERACTION_RANGE, 5.25);
    user.meta().movement().lastPositionUpdate = 3;
    assertEquals(PreprocessResult.OK, click(target, 0.5, 6 - 5.25));
    assertEquals(PreprocessResult.FAILED_CRITICAL, click(target, 0.5, 6 - 5.251));
  }

  @Test
  void diagonalOffsetsCannotCombineTwoLegacyMovementAllowances() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 6);
    setup(target, Material.STONE, BlockShapes.originCube(), ProtocolVersions.VER_1_8);
    user.meta().movement().lastPositionUpdate = 1;
    // Aim just inside the north-west corner. Moving both axes by 0.03 would add over 0.04 of reach.
    double inside = 4.52 / Math.sqrt(2);
    double outside = 4.536 / Math.sqrt(2);
    assertEquals(PreprocessResult.OK, click(target, 0.002 - inside, 6 - inside, -45, InteractionType.INTERACT));
    assertEquals(PreprocessResult.FAILED_CRITICAL, click(target, 0.002 - outside, 6 - outside, -45, InteractionType.INTERACT));
  }

  @Test
  void nearbyEdgesAndUnreportedLegacyMovementStillAllowSpeculativeHits() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 6);
    setup(target, Material.STONE, BlockShapes.originCube(), ProtocolVersions.VER_1_8);
    assertEquals(PreprocessResult.OK, click(target, -0.005, 2.0), "lateral offset within reach");
    assertEquals(PreprocessResult.FAILED_CRITICAL, click(target, 0.5, 1.48), "known position");
    user.meta().movement().lastPositionUpdate = 1;
    assertEquals(PreprocessResult.OK, click(target, 0.5, 1.48), "last movement omitted its position");
  }

  private PreprocessResult click(BlockPosition target, double x, double z) {
    return click(target, x, z, InteractionType.INTERACT);
  }

  private PreprocessResult click(BlockPosition target, double x, double z, InteractionType type) {
    return click(target, x, z, 0, type);
  }

  private PreprocessResult click(BlockPosition target, double x, double z, float yaw, InteractionType type) {
    return click(target, x, z, yaw, 0, type);
  }

  private PreprocessResult click(BlockPosition target, double x, double z, float yaw, float pitch, InteractionType type) {
    var movement = user.meta().movement();
    movement.setPosition(x, 64, z);
    movement.setLastPosition(movement.position());
    movement.setVerifiedLastPosition(movement.position(), "facing north face");
    movement.setRotation(yaw, pitch);
    movement.setLastRotation(yaw, pitch);
    // Start after placement classification, which requires the live Bukkit material registry.
    var click = new BlockInteraction(1, null, user.player().getWorld(), user.player(), target, Direction.NORTH.getIndex(),
      type, type == InteractionType.PLACE ? Material.STONE : Material.AIR, null, PlayerHand.MAIN_HAND, null,
      Float.NaN, Float.NaN, Float.NaN, 1);
    click.capturePositionUncertainty(user);
    return check.preprocess(user, click);
  }

  private void setup(BlockPosition target, Material material, BlockShape outline) throws ReflectiveOperationException {
    setup(target, material, outline, ProtocolVersions.VER_26_3);
  }

  private void setup(BlockPosition target, Material material, BlockShape outline, int protocol) throws ReflectiveOperationException {
    MinecraftVersion.setCurrent(new MinecraftVersion("26.3"));
    var world = FakeWorldFactory.createWorld((method, args) -> null);
    var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getWorld" -> world;
      case "getGameMode" -> GameMode.SURVIVAL;
      case "getLocation" -> new Location(world, 0.5, 64, 0.5);
      default -> null;
    });
    var shape = outline.contextualized(target);
    var blocks = (BlockCache) Proxy.newProxyInstance(BlockCache.class.getClassLoader(), new Class<?>[]{BlockCache.class},
      (proxy, method, args) -> {
        boolean matches = target.equals(new BlockPosition((int) args[0], (int) args[1], (int) args[2]));
        return switch (method.getName()) {
          case "outlineShapeAt" -> matches ? shape : BlockShapes.emptyShape();
          case "typeAt" -> matches ? material : Material.AIR;
          default -> throw new AssertionError(method);
        };
      });
    user = UserFactory.createTestUserFor(player, (ignored, key) -> switch (key) {
      case "protocolVersion" -> protocol;
      case "blockCache" -> blocks;
      default -> null;
    });
    UserRepository.manuallyRegisterUser(player, user);
    // The production constructor registers Bukkit listeners.
    check = new InteractionTestSupport().raytrace;
  }

  private RaytraceEvaluation evaluate(BlockPosition target, float pitch, Direction face) {
    return evaluate(target, pitch, face, PlayerDigAction.STOP_DESTROY_BLOCK);
  }

  private RaytraceEvaluation evaluate(BlockPosition target, float pitch, Direction face, PlayerDigAction action) {
    var world = user.player().getWorld();
    var dig = new BlockInteraction(1, null, world, user.player(), target, face.getIndex(),
      InteractionType.BREAK, tool, null, PlayerHand.MAIN_HAND, action,
      Float.NaN, Float.NaN, Float.NaN, 1);
    return check.singleRaytrace(user, dig, new PositionAndRotation(0.5, 64, 0.5, 0, pitch));
  }
}

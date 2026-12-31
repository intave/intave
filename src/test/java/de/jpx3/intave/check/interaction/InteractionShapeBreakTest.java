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

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.property.BlockStateProperties;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.interaction.interaction.BlockInteraction;
import de.jpx3.intave.check.interaction.interaction.BlockRaytraceCheck;
import de.jpx3.intave.check.interaction.interaction.BlockRaytraceDecision;
import de.jpx3.intave.check.interaction.interaction.InteractionType;
import de.jpx3.intave.check.interaction.interaction.RaytraceEvaluation;
import de.jpx3.intave.check.interaction.interaction.RaytracePreprocessResult;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Half;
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
import de.jpx3.intave.world.PacketTerrain;
import de.jpx3.intave.world.raytrace.Raytracing;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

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
    setup(target, Material.STONE);
    var movement = user.meta().movement();
    for (double base : new double[]{0, 0.05, 0.0625}) {
      user.meta().abilities().modifyBaseValue(AttributeType.SCALE, base);
      movement.setPose(Pose.STANDING);
      assertEquals(1.62F / 16, movement.eyeHeight());
      assertTrue(evaluate(target, 3.4F, Direction.NORTH).isValid());
      assertEquals(RaytracePreprocessResult.OK, click(target, 0.5, 0.5, 0, 3.4F, InteractionType.PLACE));
      assertEquals(RaytracePreprocessResult.FAILED_CRITICAL, click(target, 0.5, 0.5, 0, 5.0F, InteractionType.PLACE));
      movement.setPose(Pose.CROUCHING);
      assertEquals(1.27F / 16, movement.eyeHeight());
      assertTrue(evaluate(target, 2.7F, Direction.NORTH).isValid());
      assertEquals(RaytracePreprocessResult.OK, click(target, 0.5, 0.5, 0, 2.7F, InteractionType.PLACE));
    }
  }

  @Test
  void miningThroughComposterOpeningUsesTopFaceAtInnerWall() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 64, 2);
    setup(target, Material.COMPOSTER);

    assertOpeningAndOuterWall(target);
  }

  @Test
  void miningThroughCauldronOpeningUsesTopFaceAtInnerWall() throws ReflectiveOperationException {
    tool = Material.DIAMOND_PICKAXE;
    var target = new BlockPosition(0, 64, 2);
    // At x = 0.5 the ray crosses the two walls and the floor between the feet.
    setup(target, Material.CAULDRON);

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
    setup(target, Material.HOPPER);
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
    setup(target, Material.HOPPER);
    PacketTerrain.put(user, target, user.world().stateAt(target).withProperty(BlockStateProperties.FACING_HOPPER, Direction.NORTH));
    var result = evaluate(target, 4.25f, Direction.NORTH);
    assertEquals(Direction.NORTH, result.raycastResult().sideHit);
    assertTrue(result.isValid());
    assertEquals(65.5, result.raycastResult().hitVec.y(), 1e-6);
    assertTrue(evaluate(target, 4.25f, Direction.UP).wrongBlockFace());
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
    setup(target, Material.SCAFFOLDING);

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
    setup(target, Material.OAK_TRAPDOOR);
    assertTrue(evaluate(target, -5.5f, Direction.DOWN).isValid());
    assertTrue(evaluate(target, -5.5f, Direction.NORTH).wrongBlockFace());
  }

  @Test
  void speculativeRaysRespectTheBlockRangeAttributeAtTheChestOutline() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 6);
    setup(target, Material.CHEST);
    user.meta().abilities().modifyBaseValue(AttributeType.BLOCK_INTERACTION_RANGE, 5.25);
    double surface = target.getZ() + 1.0 / 16;
    assertEquals(RaytracePreprocessResult.OK, click(target, 0.5, surface - 5.25));
    assertEquals(RaytracePreprocessResult.FAILED_CRITICAL, click(target, 0.5, surface - 5.26));
  }

  @Test
  void legacyPlacementHitsTheSouthFaceOfDirtThroughWater() throws ReflectiveOperationException {
    var target = new BlockPosition(-236, 63, 322);
    var obstruction = new BlockPosition(-235, 63, 323);
    setup(target, Material.DIRT, ProtocolVersions.VER_1_8);
    PacketTerrain.put(user, obstruction, Material.WATER);
    var origin = new PositionAndRotation(-233.125, 64, 325.125, 135, 35);
    var placement = new BlockInteraction(1, null, user, target, Direction.SOUTH.getIndex(),
      InteractionType.PLACE, Material.STONE, null, PlayerHand.MAIN_HAND, null,
      Float.NaN, Float.NaN, Float.NaN, 1);

    var hit = check.singleRaytrace(user, placement, origin);
    assertEquals(target, hit.raycastBlock());
    assertEquals(Direction.SOUTH, hit.raycastResult().sideHit);
    assertTrue(hit.isValid());

    PacketTerrain.put(user, obstruction, Material.STONE);
    var blocked = check.singleRaytrace(user, placement, origin);
    assertEquals(obstruction, blocked.raycastBlock());
    assertEquals(Direction.UP, blocked.raycastResult().sideHit);
    assertTrue(blocked.isInvalid());
  }

  @Test
  void placementThroughFlowingLavaStillHitsAWaterloggedSlab() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 3);
    setup(target, Material.OAK_SLAB, ProtocolVersions.VER_1_13_2);
    PacketTerrain.put(user, target, user.blocks().stateAt(target).withProperty(BlockStateProperties.WATERLOGGED, true));
    var lava = Blocks.forProtocol(user.protocolVersion()).get(Material.LAVA).defaultBlockState();
    PacketTerrain.put(user, target.north(), lava.withProperty(BlockStateProperties.LEVEL, 1));

    assertEquals(RaytracePreprocessResult.OK, click(target, 0.5, 0.5, 0, 7, InteractionType.PLACE));
  }

  @Test
  void legacyPlacementsRespectSurvivalAndCreativeReach() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 6);
    setup(target, Material.STONE, ProtocolVersions.VER_1_8);
    user.meta().abilities().setGameMode(de.jpx3.intave.share.GameMode.SURVIVAL);
    assertEquals(RaytracePreprocessResult.OK, click(target, 0.5, 1.5, InteractionType.PLACE));
    assertEquals(RaytracePreprocessResult.FAILED_CRITICAL, click(target, 0.5, 1.49, InteractionType.PLACE));
    user.meta().abilities().setGameMode(de.jpx3.intave.share.GameMode.CREATIVE);
    assertEquals(RaytracePreprocessResult.OK, click(target, 0.5, 1.0, InteractionType.PLACE));
    assertEquals(RaytracePreprocessResult.FAILED_CRITICAL, click(target, 0.5, 0.99, InteractionType.PLACE));
  }

  @Test
  void omittedPositionExtendsPlacementReachIn1_18_1() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 6);
    setup(target, Material.STONE, ProtocolVersions.VER_1_18);
    user.meta().movement().lastPositionUpdate = 1;
    assertEquals(RaytracePreprocessResult.OK, click(target, 0.5, 6 - 4.529, InteractionType.PLACE));
    assertEquals(RaytracePreprocessResult.FAILED_CRITICAL, click(target, 0.5, 6 - 4.531, InteractionType.PLACE));
  }

  @Test
  void finalRaytraceAcceptsTheExactUncertaintyLimitForMining() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 6);
    setup(target, Material.STONE, ProtocolVersions.VER_1_18);
    user.meta().movement().lastPositionUpdate = 1;
    var start = new BlockInteraction(1, null, user, target, Direction.NORTH.getIndex(),
      InteractionType.START_BREAK, tool, null, PlayerHand.MAIN_HAND, PlayerDigAction.START_DESTROY_BLOCK,
      Float.NaN, Float.NaN, Float.NaN, 1);
    start.capturePositionUncertainty(user);
    // At 4.53 the initial 0.03 offset ends exactly on the face. The final pass can trace through it.
    var origin = new PositionAndRotation(0.5, 64, 6 - 4.53, 0, 0);
    assertEquals(BlockRaytraceDecision.ALLOW, check.check(user, start, origin, origin));
    assertEquals(target, start.raytraceResult().getBlockPos());
  }

  @Test
  void omittedPositionDoesNotExtendPlacementReachIn1_18_2() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 6);
    setup(target, Material.STONE, ProtocolVersions.VER_1_18_2);
    user.meta().movement().lastPositionUpdate = 1;
    assertEquals(RaytracePreprocessResult.OK, click(target, 0.5, 6 - 4.5, InteractionType.PLACE));
    // Even the tiny threshold still used by movement simulation must not extend block reach.
    assertEquals(RaytracePreprocessResult.FAILED_CRITICAL, click(target, 0.5, 6 - 4.50000001, InteractionType.PLACE));
  }

  @Test
  void omittedPositionsDoNotExtendModernCustomBlockRange() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 6);
    setup(target, Material.STONE);
    user.meta().abilities().modifyBaseValue(AttributeType.BLOCK_INTERACTION_RANGE, 5.25);
    user.meta().movement().lastPositionUpdate = 3;
    assertEquals(RaytracePreprocessResult.OK, click(target, 0.5, 6 - 5.25));
    assertEquals(RaytracePreprocessResult.FAILED_CRITICAL, click(target, 0.5, 6 - 5.251));
  }

  @Test
  void diagonalOffsetsCannotCombineTwoLegacyMovementAllowances() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 6);
    setup(target, Material.STONE, ProtocolVersions.VER_1_8);
    user.meta().movement().lastPositionUpdate = 1;
    // Aim just inside the north-west corner. Moving both axes by 0.03 would add over 0.04 of reach.
    double inside = 4.52 / Math.sqrt(2);
    double outside = 4.536 / Math.sqrt(2);
    assertEquals(RaytracePreprocessResult.OK, click(target, 0.002 - inside, 6 - inside, -45, InteractionType.INTERACT));
    assertEquals(RaytracePreprocessResult.FAILED_CRITICAL, click(target, 0.002 - outside, 6 - outside, -45, InteractionType.INTERACT));
  }

  @Test
  void nearbyEdgesAndUnreportedLegacyMovementStillAllowSpeculativeHits() throws ReflectiveOperationException {
    var target = new BlockPosition(0, 65, 6);
    setup(target, Material.STONE, ProtocolVersions.VER_1_8);
    assertEquals(RaytracePreprocessResult.OK, click(target, -0.005, 2.0), "lateral offset within reach");
    assertEquals(RaytracePreprocessResult.FAILED_CRITICAL, click(target, 0.5, 1.48), "known position");
    user.meta().movement().lastPositionUpdate = 1;
    assertEquals(RaytracePreprocessResult.OK, click(target, 0.5, 1.48), "last movement omitted its position");
  }

  private RaytracePreprocessResult click(BlockPosition target, double x, double z) {
    return click(target, x, z, InteractionType.INTERACT);
  }

  private RaytracePreprocessResult click(BlockPosition target, double x, double z, InteractionType type) {
    return click(target, x, z, 0, type);
  }

  private RaytracePreprocessResult click(BlockPosition target, double x, double z, float yaw, InteractionType type) {
    return click(target, x, z, yaw, 0, type);
  }

  private RaytracePreprocessResult click(BlockPosition target, double x, double z, float yaw, float pitch, InteractionType type) {
    var movement = user.meta().movement();
    movement.setPosition(x, 64, z);
    movement.setLastPosition(movement.position());
    movement.setVerifiedLastPosition(movement.position(), "facing north face");
    movement.setRotation(yaw, pitch);
    movement.setLastRotation(yaw, pitch);
    // Start after placement classification, which requires the live Bukkit material registry.
    var click = new BlockInteraction(1, null, user, target, Direction.NORTH.getIndex(),
      type, type == InteractionType.PLACE ? Material.STONE : Material.AIR, null, PlayerHand.MAIN_HAND, null,
      Float.NaN, Float.NaN, Float.NaN, 1);
    click.capturePositionUncertainty(user);
    return check.preprocess(user, click);
  }

  private void setup(BlockPosition target, Material material) throws ReflectiveOperationException {
    setup(target, material, ProtocolVersions.VER_26_3);
  }

  private void setup(BlockPosition target, Material material, int protocol) throws ReflectiveOperationException {
    MinecraftVersion.setCurrent(new MinecraftVersion("26.3"));
    var world = FakeWorldFactory.createWorld((method, args) -> null);
    var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getWorld" -> world;
      case "getGameMode" -> GameMode.SURVIVAL;
      case "getLocation" -> new Location(world, 0.5, 64, 0.5);
      default -> null;
    });
    user = UserFactory.createTestUserFor(player, protocol);
    for (int x = -1; x <= 0; x++) {
      for (int z = -1; z <= 0; z++) {
        PacketTerrain.put(user, new BlockPosition(x, 64, z), Material.AIR);
      }
    }
    var state = Blocks.forProtocol(protocol).get(material).defaultBlockState();
    if (material == Material.OAK_TRAPDOOR) {
      state = state.withProperty(BlockStateProperties.HALF, Half.TOP);
    }
    PacketTerrain.put(user, target, state);
    UserRepository.manuallyRegisterUser(player, user);
    // The production constructor registers Bukkit listeners.
    check = new InteractionTestSupport().raytrace;
  }

  private RaytraceEvaluation evaluate(BlockPosition target, float pitch, Direction face) {
    return evaluate(target, pitch, face, PlayerDigAction.STOP_DESTROY_BLOCK);
  }

  private RaytraceEvaluation evaluate(BlockPosition target, float pitch, Direction face, PlayerDigAction action) {
    var dig = new BlockInteraction(1, null, user, target, face.getIndex(),
      InteractionType.BREAK, tool, null, PlayerHand.MAIN_HAND, action,
      Float.NaN, Float.NaN, Float.NaN, 1);
    return check.singleRaytrace(user, dig, new PositionAndRotation(0.5, 64, 0.5, 0, pitch));
  }
}

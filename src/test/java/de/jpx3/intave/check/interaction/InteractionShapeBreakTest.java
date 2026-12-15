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

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.check.interaction.raytrace.BlockInteraction;
import de.jpx3.intave.check.interaction.raytrace.InteractionType;
import de.jpx3.intave.check.interaction.raytrace.RaytraceEvaluation;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import de.jpx3.intave.world.raytrace.Raytracing;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.*;

final class InteractionShapeBreakTest {
  private User user;
  private Interaction check;
  private Material tool = Material.DIAMOND_AXE;

  @AfterEach
  void close() {
    if (user != null) UserRepository.unregisterUser(user.player());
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
    var underside = Raytracing.blockRayTrace(user.player().getWorld(), user.player(),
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
    var underside = Raytracing.blockRayTrace(user.player().getWorld(), user.player(),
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

  private void setup(BlockPosition target, Material material, BlockShape outline) throws ReflectiveOperationException {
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
      case "protocolVersion" -> ProtocolMetadata.VER_26_3;
      case "blockCache" -> blocks;
      default -> null;
    });
    UserRepository.manuallyRegisterUser(player, user);
    // The production constructor registers Bukkit listeners.
    check = (Interaction) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(Interaction.class, Object.class.getConstructor()).newInstance();
  }

  private RaytraceEvaluation evaluate(BlockPosition target, float pitch, Direction face) {
    return evaluate(target, pitch, face, PlayerDigAction.STOP_DESTROY_BLOCK);
  }

  private RaytraceEvaluation evaluate(BlockPosition target, float pitch, Direction face, PlayerDigAction action) {
    var world = user.player().getWorld();
    var dig = new BlockInteraction(1, null, world, user.player(), target, face.getIndex(),
      InteractionType.BREAK, tool, null, PlayerHand.MAIN_HAND, action,
      Float.NaN, Float.NaN, Float.NaN, 1);
    return check.singleRaytrace(user, dig, new Location(world, 0.5, 64, 0.5, 0, pitch));
  }
}

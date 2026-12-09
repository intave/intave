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
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.check.interaction.raytrace.BlockInteraction;
import de.jpx3.intave.check.interaction.raytrace.InteractionType;
import de.jpx3.intave.check.interaction.raytrace.RaytraceEvaluation;
import de.jpx3.intave.share.BlockCacheEntry;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Proxy;

import static de.jpx3.intave.user.meta.ProtocolMetadata.*;
import static org.junit.jupiter.api.Assertions.*;

final class CobwebBreakRaytraceTest {
  private static final BlockPosition WEB = new BlockPosition(-3, 65, 7);
  private World world;
  private User user;
  private Interaction check;

  @BeforeEach
  void setUp() throws ReflectiveOperationException {
    MinecraftVersion.setCurrent(new MinecraftVersion("1.21.11"));
    world = FakeWorldFactory.createWorld((method, args) -> null);
    var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getWorld" -> world;
      case "getGameMode" -> GameMode.SURVIVAL;
      case "getLocation" -> new Location(world, -2.5, 64, 7.5);
      default -> null;
    });
    var cobweb = new BlockCacheEntry(BlockShapes.originCube().contextualized(WEB), BlockShapes.emptyShape(), Material.COBWEB, 0);
    var blocks = (BlockCache) Proxy.newProxyInstance(BlockCache.class.getClassLoader(), new Class<?>[]{BlockCache.class},
      (proxy, method, args) -> {
        assertEquals("outlineShapeAt", method.getName());
        var pos = new BlockPosition((int) args[0], (int) args[1], (int) args[2]);
        return pos.equals(WEB) ? cobweb.outlineShape() : BlockShapes.emptyShape();
      });
    user = UserFactory.createTestUserFor(player, (ignored, key) -> switch (key) {
      case "protocolVersion" -> VER_1_21_11;
      case "blockCache" -> blocks;
      default -> null;
    });
    UserRepository.manuallyRegisterUser(player, user);
    // The production constructor registers Bukkit listeners.
    check = (Interaction) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(Interaction.class, Object.class.getConstructor()).newInstance();
  }

  @AfterEach
  void close() {
    UserRepository.unregisterUser(user.player());
  }

  @Test
  void breaksCobwebFromInsideLookingSouth() {
    var hit = assertValidBreak(-2.5, 7.5, 0, Direction.NORTH);
    assertEquals(7.5 + 4.5 * 0.001, hit.raycastResult().hitVec.z(), 1e-7);
    assertTrue(evaluateBreak(-2.5, 7.5, 0, Direction.SOUTH).wrongBlockFace());
  }

  @Test
  void breaksCobwebLookingMostlySouthEvenWhenTheRayExitsEast() {
    assertValidBreak(-2.02, 7.2, -20, Direction.NORTH);
    assertTrue(evaluateBreak(-2.02, 7.2, -20, Direction.EAST).wrongBlockFace());
  }

  @Test
  void clipsTheEntryFaceWhenLookingAtTheWebFromOutside() {
    var hit = assertValidBreak(-3.2, 7.2, -30, Direction.WEST);
    assertEquals(-3.0, hit.raycastResult().hitVec.x(), 1e-7);
  }

  @Test
  void usesTheNudgedEyePointOnEitherSideOfTheWebBoundary() {
    // The sample crosses the west face into the web.
    assertValidBreak(-3.0005, 7.2, -20, Direction.NORTH);
    // The same ray near the east face has already left the web at the sample point.
    assertTrue(evaluateBreak(-2.0005, 7.2, -20, Direction.NORTH).hitMiss());
  }

  @Test
  void usesTheForwardLookFaceOn113AndTheExitFaceOn112() {
    user.meta().protocol().setProtocolVersion(VER_1_13_2);
    assertValidBreak(-2.02, 7.2, -20, Direction.SOUTH);
    user.meta().protocol().setProtocolVersion(VER_1_12);
    assertValidBreak(-2.02, 7.2, -20, Direction.EAST);
  }

  private RaytraceEvaluation assertValidBreak(double x, double z, float yaw, Direction face) {
    var evaluation = evaluateBreak(x, z, yaw, face);
    assertEquals(WEB, evaluation.raycastResult().getBlockPos());
    assertEquals(face, evaluation.raycastResult().sideHit);
    assertTrue(evaluation.isValid());
    return evaluation;
  }

  private RaytraceEvaluation evaluateBreak(double x, double z, float yaw, Direction face) {
    var dig = new BlockInteraction(1, null, world, user.player(), WEB, face.getIndex(),
      InteractionType.BREAK, Material.SHEARS, null, PlayerHand.MAIN_HAND, PlayerDigAction.STOP_DESTROY_BLOCK,
      Float.NaN, Float.NaN, Float.NaN, 1);
    return check.singleRaytrace(user, dig, new Location(world, x, 64, z, yaw, 0));
  }
}

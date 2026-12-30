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

import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.tick.piston.PistonMovement;
import de.jpx3.intave.block.tick.piston.PistonTick;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.PlaybackBlockView;
import de.jpx3.intave.check.movement.environment.PostTickSimulation;
import de.jpx3.intave.check.movement.search.PostTickMotionType;
import de.jpx3.intave.check.movement.search.ThreeTickSimulationSearch;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.module.test.record.BlockStateKey;
import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

final class PistonTickTest {
  private static final BlockPosition BASE = new BlockPosition(0, 64, 0);
  private static final double HALF = 0.6F / 2.0;
  private static final double EPSILON = 1.0E-12;

  @Test
  void positionIncludesTheHeadPushStartingIn26_3() {
    for (int protocol : new int[]{776, 777, 778}) {
      double start = 1 + HALF;
      var player = player(protocol, MinecraftVersions.VER26_4, start, 64, 0.5, BASE.east().down(), BASE.east(2).down());
      player.pistonTick = PistonTick.EMPTY.start(head(BASE, Direction.EAST));
      var initial = player.pistonTick;
      double sent = protocol == 776 ? start : start + 0.51;
      simulatePosition(player, sent, 64, 0.5);
      assertEquals(0, player.baseMotionX, EPSILON);
      assertSame(initial, player.pistonTick);
      player.completeClientTick();
      assertPosition(player, start, 64, 0.5, Direction.EAST, 0.51);
      assertNotSame(initial, player.pistonTick);
      simulatePosition(player, protocol == 776 ? start + 0.51 : start + 1.01, 64, 0.5);
      player.completeClientTick();
      assertPosition(player, start, 64, 0.5, Direction.EAST, 1.01);
      assertSame(PistonTick.EMPTY, player.pistonTick);
      assertEquals(0, player.baseMotionX, EPSILON);
    }
  }

  @Test
  void aNormalPushPreservesThePlayersOwnTravelVelocity() {
    var player = player(777, MinecraftVersions.VER26_3, 1 + HALF, 64, 0.5);
    player.setBaseMotion(0.125, 0, 0);
    player.pistonTick = PistonTick.EMPTY.start(head(BASE, Direction.EAST));
    simulatePosition(player, 1.51 + HALF, 64, 0.5);
    assertEquals(0.125 * 0.91F, player.baseMotionX, EPSILON);
    player.completeClientTick();
    assertEquals(0.125 * 0.91F, player.baseMotionX, EPSILON);
  }

  @Test
  void aClippedSlimePushReportsTheWallCollisionBeforeTickEnd() {
    var player = player(778, MinecraftVersions.VER26_4, 2 + HALF, 64, 0.5, BASE.east(3));
    player.pistonTick = PistonTick.EMPTY.start(slime());
    simulatePosition(player, 3 - HALF, 64, 0.5);
    assertTrue(player.collidedHorizontally);
    assertEquals(0, player.baseMotionX, EPSILON);
    player.completeClientTick();
    assertEquals(3 - HALF, player.positionX(), EPSILON);
    assertEquals(0, player.baseMotionX, EPSILON);
  }

  @Test
  void slimePushFollowsTravelAndOverridesVelocityAfterDrag() {
    for (int protocol : new int[]{777, 778}) {
      double start = 2 + HALF;
      var player = player(protocol, MinecraftVersions.VER26_3, start, 64, 0.5);
      player.setBaseMotion(0.125, 0, 0);
      player.pistonTick = PistonTick.EMPTY.start(slime());
      // Travel covers 0.125 before the slime sweeps the remaining 0.375 plus its separation margin.
      simulatePosition(player, start + 0.51, 64, 0.5);
      assertEquals(1, player.baseMotionX, EPSILON);
      assertFalse(player.postTickMotionCandidates().isEmpty());
      for (var candidate : player.postTickMotionCandidates()) {
        assertEquals(1, candidate.motion().motionX, EPSILON);
      }
      player.completeClientTick();
      assertPosition(player, start, 64, 0.5, Direction.EAST, 0.51);
      assertEquals(1, player.baseMotionX, EPSILON);
    }
  }

  private static void simulatePosition(MovementMetadata player, double x, double y, double z) {
    var user = player.user();
    var search = new ThreeTickSimulationSearch(true);
    var sent = new Position(x, y, z);
    var previous = player.verifiedLastPosition();
    player.updateMovement(sent, null);
    var simulator = Simulators.selectFor(player);
    player.setSimulator(simulator);
    var simulation = search.exactFlyingPacketSearch(user, player.mutableView(), simulator, 0);
    assertEquals(previous, player.verifiedLastPosition());
    assertEquals(sent, player.position());
    assertEquals(0, simulation.positionDifference(sent), EPSILON, "protocol " + user.protocolVersion());
    simulation.environment().commitTo(player);
    player.assumeOccurred(simulation);
    player.setPostTickMotionCandidates(search.afterTickMotionCandidates(
      user, player, simulator, sent, PostTickMotionType.SENT_OFFSET_MOTION
    ));
    player.recordTickMovement(true, false);
    player.lastOnGround = player.onGround;
    player.setVerifiedLastPosition(sent, "position packet");
  }

  @Test
  void aHeadAdvancesExactlyOncePerExplicitTickInEveryDirection() {
    for (Direction direction : Direction.values()) {
      double x = 0.5 + direction.normalX() * (0.5 + HALF);
      double y = direction == Direction.UP ? 65 : direction == Direction.DOWN ? 64 - (double) 1.8F : 64;
      double z = 0.5 + direction.normalZ() * (0.5 + HALF);
      var player = player(x, y, z);
      player.pistonTick = PistonTick.EMPTY.start(head(BASE, direction));
      player.recordTickMovement(true, true);
      player.recordTickMovement(false, true);
      var snapshot = player.immutableCopy();
      assertEquals(new Position(x, y, z), player.position());
      player.completeClientTick();
      assertPosition(player, x, y, z, direction, 0.51);
      assertNotSame(snapshot.pistonTick(), player.pistonTick());
      assertSame(snapshot.pistonTick(), snapshot.mutableView().pistonTick());
      player.completeClientTick();
      assertPosition(player, x, y, z, direction, 1.01);
      assertSame(PistonTick.EMPTY, player.pistonTick());
      player.completeClientTick();
      assertPosition(player, x, y, z, direction, 1.01);
      assertEquals(Motion.newEmpty(), player.mutableBaseMotionCopy());
    }
  }

  @Test
  void overlappingHeadsShareTheSignedAxisLimit() {
    var player = player(0.9, 64, 0.5);
    player.pistonTick = PistonTick.EMPTY.start(head(BASE, Direction.EAST)).start(head(BASE.up(), Direction.EAST));
    player.completeClientTick();
    assertEquals(1.41, player.positionX(), EPSILON);
    player.completeClientTick();
    assertEquals(1.92, player.positionX(), EPSILON);
  }

  @Test
  void horizontalAndVerticalPistonsHaveIndependentBudgets() {
    var player = player(1 + HALF, 64, 0.5);
    player.pistonTick = PistonTick.EMPTY.start(head(BASE, Direction.EAST))
      .start(head(BASE.east().down(), Direction.UP));
    player.completeClientTick();
    assertEquals(1.51 + HALF, player.positionX(), EPSILON);
    assertEquals(64.51, player.positionY(), EPSILON);
    assertEquals(Motion.newEmpty(), player.mutableBaseMotionCopy());
  }

  @Test
  void aLaterPistonCollidesWithTheEarlierHeadsUpdatedShape() {
    var player = player(1.65, 64, 1.35);
    player.pistonTick = PistonTick.EMPTY.start(head(BASE, Direction.EAST))
      .start(head(BASE.east().south(2), Direction.NORTH));
    player.completeClientTick();
    assertEquals(1.65, player.positionX(), EPSILON);
    assertEquals(1 + HALF, player.positionZ(), EPSILON);
    assertTrue(player.collidedHorizontally);
  }

  @Test
  void touchingTheOuterSweepBoundaryIsNotContact() {
    var player = player(1.5 + HALF, 64, 0.5);
    player.pistonTick = PistonTick.EMPTY.start(head(BASE, Direction.EAST));
    player.completeClientTick();
    assertEquals(1.5 + HALF, player.positionX(), EPSILON);
    player.completeClientTick();
    assertEquals(2.01 + HALF, player.positionX(), EPSILON);
  }

  @Test
  void slimeOverridesOnlyItsOwnVelocityAxisAndClearsGroundAfterThePacket() {
    var player = player(2 + HALF, 64, 0.5);
    player.onGround = player.lastOnGround = true;
    player.setBaseMotion(-0.2, -0.07, 0.1);
    player.setPostTickMotionCandidates(List.of(new PostTickSimulation(new Motion(-0.1, 0.2, 0.3), true)));
    player.pistonTick = PistonTick.EMPTY.start(slime());
    player.completeClientTick();
    assertEquals(2.51 + HALF, player.positionX(), EPSILON);
    assertFalse(player.onGround);
    assertFalse(player.lastOnGround);
    assertEquals(new Motion(1, -0.07, 0.1), player.mutableBaseMotionCopy());
    var candidate = player.postTickMotionCandidates().get(0);
    assertEquals(new Motion(1, 0.2, 0.3), candidate.motion());
    assertTrue(candidate.priorSprinting());
  }

  @Test
  void wallClipsThePushAndStopsSlimeVelocity() {
    var player = player(2 + HALF, 64, 0.5, BASE.east(3));
    player.pistonTick = PistonTick.EMPTY.start(slime());
    player.completeClientTick();
    assertEquals(3 - HALF, player.positionX(), EPSILON);
    assertTrue(player.collidedHorizontally);
    assertEquals(0, player.baseMotionX);
  }

  @Test
  void collisionUsesMovingGeometryInsteadOfTheCachedDestination() {
    var player = player(3.5, 64, 0.5, BASE.east(2));
    var query = new BoundingBox(2.1, 64.1, 0.1, 2.4, 64.9, 0.9);
    player.pistonTick = PistonTick.EMPTY.start(slime());
    var initial = player.immutableCopy();
    assertFalse(Collision.present(player.user(), initial, query));
    player.completeClientTick();
    assertTrue(Collision.present(player.user(), player, query));
    assertFalse(Collision.present(player.user(), initial, query));
    assertTrue(Collision.shape(player.user(), player, query, Direction.EAST).isEmpty());
  }

  @Test
  void aMovingSupportBelongsToItsDestinationAndHoneyCarriesOnlyGroundedPlayers() {
    var shape = new BoundingBox(0.0625, 0, 0.0625, 0.9375, 0.9375, 0.9375);
    var honey = new PistonMovement.MovedBlock(BASE.east(), List.of(shape), false, true);
    var piston = new PistonMovement(BASE, Direction.EAST, true, List.of(honey));
    for (boolean grounded : new boolean[]{true, false}) {
      // Stand beyond the head sweep, which is slightly taller than the honey.
      var player = player(1.85, 64.9375, 0.5);
      player.pistonTick = PistonTick.EMPTY.start(piston);
      player.onGround = grounded;
      player.checkSupportingBlock(grounded, Motion.newEmpty());
      if (grounded) assertEquals(BASE.east(2), player.mainSupportingBlockPos());
      player.completeClientTick();
      assertEquals(grounded ? 2.35 : 1.85, player.positionX(), EPSILON);
      assertEquals(0, player.baseMotionX);
    }
  }

  @Test
  void aRetractingHeadMovesThePlayerBackOutOfTheBase() {
    var player = player(1.75 - HALF, 64, 0.5);
    player.pistonTick = PistonTick.EMPTY.start(new PistonMovement(BASE, Direction.EAST, false, List.of()));
    player.completeClientTick();
    assertEquals(1.02 + HALF, player.positionX(), EPSILON);
  }

  @Test
  void reversingAPistonReplacesThePreviousSweep() {
    var player = player(2 + HALF, 64, 0.5);
    player.pistonTick = PistonTick.EMPTY.start(slime())
      .start(new PistonMovement(BASE, Direction.EAST, false, List.of()));
    assertFalse(player.pistonTick().replaces(2, 64, 0));
    player.completeClientTick();
    assertEquals(2 + HALF, player.positionX(), EPSILON);
    assertEquals(0, player.baseMotionX);
  }

  private static PistonMovement head(BlockPosition base, Direction direction) {
    return new PistonMovement(base, direction, true, List.of());
  }

  private static PistonMovement slime() {
    var block = new PistonMovement.MovedBlock(BASE.east(), BlockShapes.originCube().elementaryBoxes(), true, false);
    return new PistonMovement(BASE, Direction.EAST, true, List.of(block));
  }

  private static void assertPosition(MovementMetadata player, double x, double y, double z, Direction direction, double offset) {
    assertEquals(x + direction.normalX() * offset, player.positionX(), EPSILON);
    assertEquals(y + direction.normalY() * offset, player.positionY(), EPSILON);
    assertEquals(z + direction.normalZ() * offset, player.positionZ(), EPSILON);
    assertEquals(player.position(), player.verifiedLastPosition());
  }

  private static MovementMetadata player(double x, double y, double z, BlockPosition... stone) {
    return player(768, MinecraftVersions.VER1_21_2, x, y, z, stone);
  }

  private static MovementMetadata player(int protocol, MinecraftVersion server, double x, double y, double z, BlockPosition... stone) {
    var recording = MovementRecording.create(protocol, server);
    recording.collisionShapes().put(Material.STONE, Map.of(0, BlockShapes.originCube()));
    var cache = new PlaybackBlockView(recording);
    for (BlockPosition pos : stone) {
      cache.updateBlocks(Map.of(pos, BlockStateKey.of(Material.STONE, 0)));
    }
    return MovementRecordingPhysicsTests.createReplayUser(recording, cache, new Position(x, y, z)).meta().movement();
  }
}

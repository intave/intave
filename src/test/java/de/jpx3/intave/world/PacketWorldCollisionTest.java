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

package de.jpx3.intave.world;

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.collision.entity.StaticEntityCollisions;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.state.property.BlockStateProperties;
import de.jpx3.intave.block.tick.ShulkerBox;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.check.movement.config.MovementConfiguration;
import de.jpx3.intave.check.movement.environment.MockSimulationEnvironment;
import de.jpx3.intave.check.movement.environment.MovementCharacteristics;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.player.collider.complex.SimulationResult;
import de.jpx3.intave.share.Axis;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.HitboxSize;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import de.jpx3.intave.world.border.WorldBorder;
import de.jpx3.intave.world.section.SectionView;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class PacketWorldCollisionTest {
  @BeforeEach
  void setupVersion() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
  }

  @Test
  void collisionScanHonorsPredictionsInANegativeChunk() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var movement = user.meta().movement();
    var position = new BlockPosition(-3, 69, -2);
    PacketTerrain.put(user, position, Material.STONE);
    var stone = user.blocks().stateAt(position);
    var box = BoundingBox.fromBounds(-2.8, 69.2, -1.8, -2.2, 70.99, -1.2);
    var neighbor = box.offset(1, 0, 0);

    assertTrue(Collision.present(user, movement, box));
    assertTrue(Collision.nonePresent(user, movement, neighbor));
    assertTrue(user.world().predictBlockState(position, Blocks.AIR.defaultBlockState(), 1));
    assertTrue(user.world().predictBlockState(position.east(), stone, 1));
    assertTrue(Collision.nonePresent(user, movement, box));
    assertTrue(Collision.present(user, movement, neighbor));
    user.world().acknowledgeBlockPredictions(user.world().epoch(), 1);
    assertTrue(Collision.present(user, movement, box));
    assertTrue(Collision.nonePresent(user, movement, neighbor));
  }

  @Test
  void collisionScanFinishesEachSectionBeforeLoadingTheNext() {
    var client = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var stone = new BlockPosition(0, 64, 0);
    PacketTerrain.put(client, stone, Material.STONE);
    assertTrue(client.world().predictBlockState(stone, Blocks.AIR.defaultBlockState(), 1));
    var sections = new HashSet<BlockPosition>();
    var reads = new ArrayList<BlockPosition>();
    var blocks = new BlockView() {
      @Override
      public SectionView sectionViewAt(int sx, int sy, int sz) {
        assertEquals(sections.size() * 8, reads.size(), "Each section contains eight queried blocks");
        assertTrue(sections.add(new BlockPosition(sx, sy, sz)), "Repeated section lookup");
        SectionView section = client.blocks().sectionViewAt(sx, sy, sz);
        return (x, y, z) -> {
          reads.add(new BlockPosition((sx << 4) + x, (sy << 4) + y, (sz << 4) + z));
          return section.stateAt(x, y, z);
        };
      }

      @Override
      public BlockState stateAt(int x, int y, int z) {
        return fail("Unexpected individual lookup");
      }
    };
    var user = UserFactory.createTestUserFor(client.player(), (ignored, key) -> switch (key) {
      case "blocks" -> blocks;
      case "protocolVersion" -> Blocks.LATEST_PROTOCOL;
      default -> null;
    });
    var box = BoundingBox.fromBounds(-1.5, 63.5, -1.5, 1.5, 65.5, 1.5);
    assertTrue(Collision.nonePresent(user, user.meta().movement(), box));
    assertEquals(8, sections.size());
    var expected = new ArrayList<BlockPosition>();
    for (int x = -2; x <= 1; x++) {
      for (int z = -2; z <= 1; z++) {
        for (int y = 62; y <= 65; y++) {
          expected.add(new BlockPosition(x, y, z));
        }
      }
    }
    expected.sort(Comparator.comparingInt((BlockPosition pos) -> pos.getX() >> 4)
      .thenComparingInt(pos -> pos.getZ() >> 4)
      .thenComparingInt(pos -> pos.getY() >> 4));
    assertEquals(expected, reads);
  }

  @Test
  void airSectionsStillCollideWithTheWorldBorder() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var movement = user.meta().movement();
    movement.setWorldBorder(WorldBorder.createDefault().withSize(32));
    movement.setVerifiedLastPosition(new Position(15.5, 64, 0.5), "inside border");
    var box = BoundingBox.fromBounds(15.8, 64.1, 0.1, 16.2, 65.9, 0.9);
    assertTrue(Collision.nonePresent(user, movement, box.offset(-1, 0, 0)));
    assertTrue(Collision.present(user, movement, box));
    movement.setVerifiedLastPosition(new Position(16.5, 64, 0.5), "outside border");
    assertTrue(Collision.nonePresent(user, movement, box));
  }

  @Test
  void airSectionsStillCollideWithShulkers() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var type = new EntityTypeData("SHULKER", HitboxSize.of(1.0F, 1.0F), 1, true, 0);
    var shulker = Entity.create(162, type, false, user.protocolVersion());
    shulker.setPosition(1.7, 64, 1.7);
    var box = BoundingBox.fromBounds(1.1, 63.8, 1.1, 1.8, 64.8, 1.8);
    StaticEntityCollisions.enterEntitySpawn(user, shulker);
    try {
      assertTrue(Collision.present(user, user.meta().movement(), box));
    } finally {
      StaticEntityCollisions.enterEntityDespawn(user, shulker);
    }
    assertTrue(Collision.nonePresent(user, user.meta().movement(), box));
  }

  @Test
  void shulkerLidsCollideInTheNeighboringBlockOnEveryFace() {
    var position = new BlockPosition(0, 64, 0);
    var cube = BoundingBox.fromBounds(0, 64, 0, 1, 65, 1);
    for (int protocol : new int[]{ProtocolVersions.VER_1_11, Blocks.LATEST_PROTOCOL}) {
      var user = PacketTerrain.client(protocol);
      var movement = user.meta().movement();
      var state = Blocks.forProtocol(protocol).get(Material.PURPLE_SHULKER_BOX).defaultBlockState();
      for (Direction facing : Direction.values()) {
        PacketTerrain.put(user, position, state.withProperty(BlockStateProperties.FACING, facing));
        int x = facing.offsetX();
        int y = facing.offsetY();
        int z = facing.offsetZ();
        var pastHalfway = cube.offset(1.25 * x, 1.25 * y, 1.25 * z);
        var beyond = cube.offset(1.5 * x, 1.5 * y, 1.5 * z);
        String context = protocol + " " + facing;

        assertEquals(List.of(cube), user.blocks().outlineShapeAt(position).elementaryBoxes(), context);
        assertTrue(Collision.nonePresent(user, movement, pastHalfway), context);
        var animation = ShulkerBox.opening(facing);
        for (int tick = 1; tick <= 20; tick++) {
          if (tick == 11) {
            animation = animation.close();
          }
          animation = animation.tick();
          movement.setShulkerBoxes(Map.of(position, animation));
          int steps = Math.min(tick, 20 - tick);
          double extension = 0.5 * animation.progress();
          assertEquals(0.05 * steps, extension, 1E-7, context);
          var expected = List.of(cube.expand(extension * x, extension * y, extension * z));
          assertEquals(expected, user.blocks().outlineShapeAt(position).elementaryBoxes(), context);
          assertEquals(expected, Collision.shape(user, movement, cube.grow(0.5)).elementaryBoxes(), context);
          assertEquals(steps > 5, Collision.present(user, movement, pastHalfway), context);
          assertTrue(Collision.nonePresent(user, movement, beyond), context);
        }
        movement.setShulkerBoxes(Map.of());
      }
    }
  }

  @Test
  void supportingBlockUsesTheSimulatedShulkerLid() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var position = new BlockPosition(0, 64, 0);
    PacketTerrain.put(user, position, Material.SHULKER_BOX);
    var simulation = new MockSimulationEnvironment(user);
    simulation.setShulkerBoxes(Map.of(position, ShulkerBox.closing(Direction.UP)));
    var feet = BoundingBox.fromBounds(0.2, 65.499999, 0.2, 0.8, 65.5, 0.8);
    assertEquals(position, simulation.findSupportingBlock(user, feet));
    assertNull(user.meta().movement().findSupportingBlock(user, feet));
  }

  @Test
  void skippedAirSectionsStillCountTowardTheBlockLimit() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    user.world().enterDimension("test", new WorldHeight.Bounds(-64, 320), true);
    var movement = user.meta().movement();
    var box = BoundingBox.fromBounds(0.1, 0.1, 0.1, 0.9, 257.9, 0.9);
    // The scan includes the block below the box, so the first 256 positions run from -1 through 254.
    PacketTerrain.put(user, new BlockPosition(0, 255, 0), Material.STONE);
    assertTrue(Collision.nonePresent(user, movement, box));
    PacketTerrain.put(user, new BlockPosition(0, 254, 0), Material.STONE);
    assertTrue(Collision.present(user, movement, box));
  }

  @Test
  void scanLimitIsSpentOnTheFirstSectionBeforeTheNextOne() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var movement = user.meta().movement();
    var box = BoundingBox.fromBounds(0.1, 1.1, 0.1, 15.9, 16.9, 0.9);
    // The lower section contributes 16 X columns of 16 blocks each, including the row below the box.
    PacketTerrain.put(user, new BlockPosition(0, 16, 0), Material.STONE);
    assertTrue(Collision.nonePresent(user, movement, box));
    PacketTerrain.put(user, new BlockPosition(15, 15, 0), Material.STONE);
    assertTrue(Collision.present(user, movement, box));
  }

  @Test
  void crossingAChunkWithPredictionsStillReadsTheNextChunk() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var movement = user.meta().movement();
    var left = new BlockPosition(-1, 63, 0);
    var right = new BlockPosition(0, 64, 0);
    PacketTerrain.put(user, left, Material.STONE);
    PacketTerrain.put(user, right, Material.STONE);
    var box = BoundingBox.fromBounds(-0.2, 63.8, 0.1, 0.2, 65.6, 0.9);
    assertTrue(user.world().predictBlockState(left, Blocks.AIR.defaultBlockState(), 1));
    var shape = Collision.shape(user, movement, box);
    assertEquals(1, shape.elementaryBoxes().size());
    assertEquals(0.0, shape.min(Axis.X_AXIS));
    assertEquals(64.0, shape.min(Axis.Y_AXIS));
    user.world().unloadChunk(0, 0);
    assertTrue(Collision.nonePresent(user, movement, box));
    user.world().acknowledgeBlockPredictions(user.world().epoch(), 1);
    assertTrue(Collision.present(user, movement, box));
  }

  @Test
  void intersectionChecksKeepBlockOrderAcrossPredictedSections() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var lower = new BlockPosition(2, 63, 1);
    var upper = new BlockPosition(1, 64, 1);
    PacketTerrain.put(user, lower, Material.STONE);
    assertTrue(user.world().predictBlockState(upper, user.blocks().stateAt(lower), 1));
    var box = BoundingBox.fromBounds(1.7, 63.8, 1.1, 2.3, 64.8, 1.9);
    var hits = Collision.__INVALID__resolveBoxes__OnlyForBoxIntersectionChecks__(user, box);
    assertEquals(2, hits.size());
    assertEquals(upper, hits.get(0).center().toBlockPosition());
    assertEquals(lower, hits.get(1).center().toBlockPosition());
  }

  @Test
  void limitedCollectorVisitsSectionsInXThenZThenYOrder() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var movement = user.meta().movement();
    PacketTerrain.put(user, new BlockPosition(-2, 64, 0), Material.STONE);
    PacketTerrain.put(user, new BlockPosition(-1, 63, 0), Material.STONE);
    PacketTerrain.put(user, new BlockPosition(0, 63, 0), Material.STONE);
    var box = BoundingBox.fromBounds(-1.2, 63.8, 0.1, 0.2, 65.6, 0.9);
    var first = Collision.collectCollisionShapes(user, movement, box, 1, Collectors.toList(), Collections::emptyList);
    assertEquals(1, first.size());
    assertEquals(-1.0, first.get(0).min(Axis.X_AXIS));
    assertEquals(63.0, first.get(0).min(Axis.Y_AXIS));
    assertEquals(3, Collision.shape(user, movement, box).elementaryBoxes().size());
  }

  @Test
  void customCollectorSeesAPredictionMadeDuringTheScan() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var first = new BlockPosition(2, 69, 2);
    PacketTerrain.put(user, first, Material.STONE);
    PacketTerrain.put(user, first.east(), Material.STONE);
    var box = BoundingBox.fromBounds(2.2, 69.2, 2.2, 3.8, 70.99, 2.8);
    var result = Collision.collectCollisionShapes(user, user.meta().movement(), box, 10,
      Collectors.mapping(shape -> {
        user.world().predictBlockState(first.east(), Blocks.AIR.defaultBlockState(), 1);
        return shape;
      }, Collectors.toList()), Collections::emptyList);
    assertEquals(1, result.size());
  }

  @Test
  void customCollectorCanAcknowledgePredictionsDuringTheScan() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var first = new BlockPosition(2, 69, 2);
    PacketTerrain.put(user, first, Material.STONE);
    PacketTerrain.put(user, first.east(), Material.STONE);
    assertTrue(user.world().predictBlockState(first.east(), Blocks.AIR.defaultBlockState(), 1));
    var box = BoundingBox.fromBounds(2.2, 69.2, 2.2, 3.8, 70.99, 2.8);
    var result = Collision.collectCollisionShapes(user, user.meta().movement(), box, 10,
      Collectors.mapping(shape -> {
        user.world().acknowledgeBlockPredictions(user.world().epoch(), 1);
        user.world().predictBlockState(first.east().up(16), Blocks.AIR.defaultBlockState(), 2);
        return shape;
      }, Collectors.toList()), Collections::emptyList);
    assertEquals(2, result.size());
  }

  @Test
  void airStatesRetainTheirPacketTypeAndRemainDistinctFromUnknownTerrain() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var position = new BlockPosition(0, 64, 0);
    assertNull(user.blocks().knownStateAt(0, 64, 0));
    for (Material air : new Material[]{Material.AIR, Material.CAVE_AIR, Material.VOID_AIR}) {
      PacketTerrain.put(user, position, air);
      var state = user.blocks().knownStateAt(0, 64, 0);
      assertNotNull(state);
      assertSame(air, state.material());
      assertTrue(user.blocks().outlineShapeAt(position).isEmpty());
      assertTrue(user.blocks().collisionShapeAt(position).isEmpty());
    }
  }

  @Test
  void legacyFencesFollowChangesAcrossChunkBoundariesWithoutReadingBukkit() {
    User user = PacketTerrain.client(47);
    var position = new BlockPosition(-1, 64, 0);
    PacketTerrain.put(user, position, Material.OAK_FENCE);
    var blocks = user.blocks();
    assertEquals(-0.375, blocks.collisionShapeAt(position).max(Axis.X_AXIS));
    PacketTerrain.put(user, position.east(), Material.STONE);
    assertEquals(0.0, blocks.collisionShapeAt(position).max(Axis.X_AXIS));
    user.world().predictBlockState(position.east(), Blocks.AIR.defaultBlockState(), -1);
    assertEquals(-0.375, blocks.collisionShapeAt(position).max(Axis.X_AXIS));
    user.discardBlockPrediction(position.east());
    assertEquals(0.0, blocks.collisionShapeAt(position).max(Axis.X_AXIS));
    user.world().unloadChunk(0, 0);
    assertEquals(-0.375, blocks.collisionShapeAt(position).max(Axis.X_AXIS));
  }

  @Test
  void flattenedFencesAndFluidsUseTheTransmittedProperties() {
    User user = PacketTerrain.client(777);
    var position = new BlockPosition(0, 64, 0);
    var fence = Blocks.forProtocol(777).get(Material.OAK_FENCE).defaultBlockState()
      .withProperty(BlockStateProperties.WEST, true)
      .withProperty(BlockStateProperties.WATERLOGGED, true);
    PacketTerrain.put(user, position, fence);
    PacketTerrain.put(user, position.east(), Material.STONE);
    var blocks = user.blocks();
    assertEquals(0.0, blocks.collisionShapeAt(position).min(Axis.X_AXIS));
    assertEquals(0.625, blocks.collisionShapeAt(position).max(Axis.X_AXIS));
    assertTrue(blocks.fluidAt(position).isOfWater());
    assertTrue(blocks.fluidAt(position).isSource());
    assertEquals(true, blocks.stateAt(position).property(BlockStateProperties.WEST));
  }

  @Test
  void aStriderWalksOnExposedLavaSourcesOnly() {
    User user = PacketTerrain.client(777);
    var position = new BlockPosition(0, 64, 0);
    PacketTerrain.put(user, position, Material.LAVA);
    var movement = user.meta().movement();
    var blocks = user.blocks();
    var lava = blocks.stateAt(position);
    var feet = BoundingBox.fromBounds(0.2, 64.5, 0.2, 0.8, 66, 0.8);
    movement.setBoundingBox(feet);
    assertTrue(blocks.collisionShapeAt(movement, lava, 0, 64, 0).isEmpty());
    var strider = new EntityTypeData("STRIDER", HitboxSize.of(0.9F, 1.7F), 1, true, 0);
    movement.restoreRecordedVehicle(Entity.create(42, strider, false, 777));
    movement.setBoundingBox(feet);
    assertEquals(64.5, blocks.collisionShapeAt(movement, lava, 0, 64, 0).max(Axis.Y_AXIS));
    PacketTerrain.put(user, position.up(), Material.LAVA);
    assertTrue(blocks.collisionShapeAt(movement, lava, 0, 64, 0).isEmpty());
    PacketTerrain.put(user, position.up(), Material.AIR);
    PacketTerrain.put(user, position, lava.withProperty(BlockStateProperties.LEVEL, 1));
    assertTrue(blocks.collisionShapeAt(movement, blocks.stateAt(position), 0, 64, 0).isEmpty());
    PacketTerrain.put(user, position, lava);
    movement.setBoundingBox(feet.offset(0, -0.1, 0));
    assertTrue(blocks.collisionShapeAt(movement, lava, 0, 64, 0).isEmpty());
  }

  @Test
  void negativeCoordinatesUseTheMatchingLadderBelowAnOpenTrapdoor() {
    var position = new BlockPosition(-1, 64, -1);
    for (int protocol : new int[]{47, 107, 393, Blocks.LATEST_PROTOCOL}) {
      var user = PacketTerrain.client(protocol);
      var registry = Blocks.forProtocol(protocol);
      var door = registry.get(Material.OAK_TRAPDOOR).defaultBlockState()
        .withProperty(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
      var ladder = registry.get(Material.LADDER).defaultBlockState()
        .withProperty(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
      PacketTerrain.put(user, position.down(), ladder);
      PacketTerrain.put(user, position, door);
      assertFalse(MovementCharacteristics.onClimbable(user, -0.5, 64.5, -0.5));
      PacketTerrain.put(user, position, door.withProperty(BlockStateProperties.OPEN, true));
      assertEquals(protocol >= 107, MovementCharacteristics.onClimbable(user, -0.5, 64.5, -0.5));
      PacketTerrain.put(user, position.down(), ladder.withProperty(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
      assertFalse(MovementCharacteristics.onClimbable(user, -0.5, 64.5, -0.5));
      assertTrue(MovementCharacteristics.onClimbable(user, -0.5, 63.5, -0.5));
    }
  }

  @Test
  void legacyGravityUsesTheConfirmedChunkAtThePlayerPosition() {
    var position = new Position(-0.5D, 64.0D, 0.5D);
    for (int protocol : new int[]{47, 107, 340, 404, 477, Blocks.LATEST_PROTOCOL}) {
      var user = PacketTerrain.client(protocol);
      var movement = user.meta().movement();
      movement.updateMovement(position, Rotation.zero());
      movement.setVerifiedLastPosition(position, "packet chunk gravity");
      movement.setLastPosition(position);
      Runnable confirm = PacketTerrain.pendingChunk(user, -1, 0);
      PacketTerrain.pendingChunk(user, 0, 0).run();
      double normal = -movement.gravity() * 0.98F;
      double overMissingChunk = protocol >= 107 && protocol < 477 ? -0.1D * 0.98F : normal;
      assertEquals(overMissingChunk, fall(user, position), 1.0E-12D, "Before confirmation, protocol " + protocol);
      confirm.run();
      assertEquals(normal, fall(user, position), 1.0E-12D, "After confirmation, protocol " + protocol);
      user.world().unloadChunk(0, 0);
      assertEquals(protocol == 47 ? -0.1D * 0.98F : normal, fall(user, position), 1.0E-12D, "After unload, protocol " + protocol);
    }
  }

  private static double fall(User user, Position position) {
    return Simulators.PLAYER.simulateAfterTick(user, user.meta().movement().mutableView(),
      MovementConfiguration.blank(), position, Motion.newEmpty()).motionY;
  }

  @Test
  void landsAndWalksNearLowerWorldLimit() {
    assertLandsAndWalksOnFloor(-3000);
  }

  @Test
  void landsAndWalksNearUpperWorldLimit() {
    assertLandsAndWalksOnFloor(3000);
  }

  private static void assertLandsAndWalksOnFloor(int floorY) {
    World world = FakeWorldFactory.createWorld(-3000, 3001);
    Location start = new Location(world, 0.625, floorY + 1.25, 0.5);
    Player player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getWorld" -> world;
      case "getLocation" -> start.clone();
      default -> null;
    });
    User user = UserFactory.createTestUserFor(player, ProtocolVersions.VER_1_21_7);
    user.world().enterDimension("test", new WorldHeight.Bounds(-3000, 3001), true);
    PacketTerrain.put(user, new BlockPosition(0, floorY, 0), Material.STONE);
    PacketTerrain.put(user, new BlockPosition(1, floorY, 0), Material.STONE);

    MockSimulationEnvironment environment = new MockSimulationEnvironment(user);
    BoundingBox box = BoundingBox.fromBounds(start.getX() - 0.3, start.getY(), 0.2,
      start.getX() + 0.3, start.getY() + 1.8, 0.8);
    environment.setBoundingBox(box);
    SimulationResult landing = user.collider().collide(user, environment, new Motion(0, -0.5, 0),
      start.getX(), start.getY(), start.getZ(), false);
    assertTrue(landing.onGround(), "Expected to land on the floor at " + floorY);
    assertEquals(-0.25, landing.offsetMotion().motionY());
    box = box.offset(0, landing.offsetMotion().motionY(), 0);
    environment.setOnGround(landing.onGround());

    for (int step = 0; step < 4; step++) {
      environment.setBoundingBox(box);
      SimulationResult walk = user.collider().collide(user, environment, new Motion(0.25, -0.08, 0),
        start.getX() + step * 0.25, box.minY, start.getZ(), false);
      assertTrue(walk.onGround());
      assertEquals(0.0, walk.offsetMotion().motionY());
      assertEquals(0.25, walk.offsetMotion().motionX());
      box = box.offset(walk.offsetMotion().motionX(), walk.offsetMotion().motionY(), 0);
    }
    assertEquals(floorY + 1.0, box.minY);
  }
}

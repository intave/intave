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

package de.jpx3.intave.block.view;

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.property.BlockStateProperties;
import de.jpx3.intave.block.tick.ShulkerBox;
import de.jpx3.intave.block.tick.piston.PistonMovement;
import de.jpx3.intave.block.tick.piston.PistonTick;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.MockSimulationEnvironment;
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.share.Axis;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.SlabType;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.world.DimensionTypes;
import de.jpx3.intave.world.PacketTerrain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static de.jpx3.intave.block.shape.ShapeCacheBehavior.*;
import static de.jpx3.intave.share.Axis.X_AXIS;
import static de.jpx3.intave.share.Axis.Y_AXIS;
import static de.jpx3.intave.version.ProtocolVersions.*;
import static org.junit.jupiter.api.Assertions.*;

final class BlockShapeCacheTest {
  private static final BlockPosition POS = new BlockPosition(-1, 64, 0);

  @BeforeEach
  void setUp() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
  }

  @TestFactory
  Stream<DynamicTest> packetViewMatchesDirectShapesForEveryWireState() {
    return Blocks.supportedProtocolVersions().stream().map(protocol ->
      DynamicTest.dynamicTest("Protocol " + protocol, () -> compareShapes(protocol))
    );
  }

  private void compareShapes(int protocol) {
    var user = PacketTerrain.client(protocol);
    var world = user.world();
    var blocks = user.blocks();
    var registry = Blocks.forProtocol(protocol);
    var candidate = new MockSimulationEnvironment(user);
    candidate.setPositionY(64.5);
    candidate.setSneaking(true);
    for (int id = registry.stateIdAtOrAfter(0); id >= 0; id = registry.stateIdAtOrAfter(id + 1)) {
      var state = registry.stateById(id);
      PacketTerrain.put(user, POS, state);
      // Resolve a simulated collision first to catch accidental sharing with plain collision queries.
      var collision = blocks.collisionShapeAt(candidate, state, -1, 64, 0);
      var plain = blocks.collisionShapeAt(POS);
      var outline = blocks.outlineShapeAt(POS);
      assertSame(state, blocks.knownStateAt(-1, 64, 0));
      assertEquals(state.collisionShape(user, world, POS, candidate).toWorldSpace(POS).elementaryBoxes(),
        collision.elementaryBoxes(), state::toString);
      assertEquals(state.collisionShape(user, world, POS).toWorldSpace(POS).elementaryBoxes(),
        plain.elementaryBoxes(), state::toString);
      assertEquals(state.collisionShape(user, world, POS, user.meta().movement()).toWorldSpace(POS).elementaryBoxes(),
        blocks.playerCollisionShapeAt(state, POS).elementaryBoxes(), state::toString);
      assertEquals(state.outlineShape(user, world, POS, user.meta().movement()).toWorldSpace(POS).elementaryBoxes(),
        outline.elementaryBoxes(), state::toString);
      assertEquals(state.interactionShape(user, world, POS).toWorldSpace(POS).elementaryBoxes(),
        blocks.interactionShapeAt(user, POS).elementaryBoxes(), state::toString);
      if (state.block().shapeCacheBehavior(protocol) != DYNAMIC) {
        assertSame(plain, blocks.collisionShapeAt(state, -1, 64, 0), state::toString);
        assertSame(outline, blocks.outlineShapeAt(state, -1, 64, 0), state::toString);
      }
    }
  }

  @Test
  void repeatedQueriesReuseWorldShapesOnlyWithinOnePlayer() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var other = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    PacketTerrain.put(user, POS, Material.HOPPER);
    PacketTerrain.put(other, POS, Material.HOPPER);
    var blocks = user.blocks();
    var state = blocks.stateAt(POS);
    var collision = blocks.collisionShapeAt(user.meta().movement(), state, -1, 64, 0);
    var outline = blocks.outlineShapeAt(POS);
    var interaction = blocks.interactionShapeAt(user, POS);
    assertFalse(interaction.isEmpty());
    assertSame(collision, outline);
    assertSame(collision, blocks.collisionShapeAt(state, -1, 64, 0));
    assertSame(outline, blocks.outlineShapeAt(state, -1, 64, 0));
    assertSame(collision, blocks.collisionShapeAt(POS));
    assertSame(outline, blocks.outlineShapeAt(POS));
    assertSame(interaction, blocks.interactionShapeAt(user, POS));
    assertNotSame(collision, other.blocks().collisionShapeAt(POS));
    assertNotSame(outline, other.blocks().outlineShapeAt(POS));
    assertNotSame(interaction, other.blocks().interactionShapeAt(other, POS));
    assertSame(other.blocks().outlineShapeAt(POS), other.blocks().collisionShapeAt(POS));

    PacketTerrain.put(user, POS.east(), Material.STONE);
    assertSame(collision, blocks.collisionShapeAt(POS));
    user.world().enterDimension("next", DimensionTypes.OVERWORLD, true);
    assertNull(blocks.knownStateAt(-1, 64, 0));
    PacketTerrain.put(user, POS, Material.HOPPER);
    assertNotSame(collision, blocks.collisionShapeAt(POS));
  }

  @Test
  void protocolChangesRecheckTheSamePacketState() {
    var protocol = new AtomicInteger(Blocks.LATEST_PROTOCOL);
    var player = PacketTerrain.client(protocol.get()).player();
    var user = UserFactory.createTestUserFor(player, (ignored, name) -> name.equals("protocolVersion") ? protocol.get() : null);
    PacketTerrain.put(user, POS, Material.HOPPER);
    var blocks = user.blocks();
    var state = blocks.stateAt(POS);
    assertFalse(blocks.outlineShapeAt(POS).isCubic());
    protocol.set(VER_1_8);
    assertSame(state, blocks.stateAt(POS));
    assertTrue(blocks.outlineShapeAt(POS).isCubic());
    protocol.set(Blocks.LATEST_PROTOCOL);
    assertFalse(blocks.outlineShapeAt(POS).isCubic());
  }

  @Test
  void predictedAndConfirmedPropertiesFollowTheVisiblePacketState() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var blocks = user.blocks();
    PacketTerrain.put(user, POS, Material.OAK_SLAB);
    var bottom = blocks.stateAt(POS);
    var top = bottom.withProperty(BlockStateProperties.SLAB_TYPE, SlabType.TOP);
    assertEquals(64.5, blocks.collisionShapeAt(POS).max(Y_AXIS));
    assertTrue(user.world().predictBlockState(POS, top, 42));
    var predicted = blocks.collisionShapeAt(POS);
    assertSame(top, blocks.knownStateAt(-1, 64, 0));
    assertEquals(64.5, predicted.min(Y_AXIS));
    assertSame(predicted, blocks.outlineShapeAt(POS));
    PacketTerrain.put(user, POS, bottom);
    assertSame(predicted, blocks.collisionShapeAt(POS));
    user.world().acknowledgeBlockPredictions(user.world().epoch(), 42);
    assertEquals(64.5, blocks.collisionShapeAt(POS).max(Y_AXIS));
    assertEquals(64.5, blocks.collisionShapeAt(user.meta().movement(), top, -1, 64, 0).min(Y_AXIS));
    assertEquals(64.5, blocks.collisionShapeAt(POS).max(Y_AXIS));
    PacketTerrain.put(user, POS, top);
    assertEquals(64.5, blocks.outlineShapeAt(POS).min(Y_AXIS));
    Runnable chunk = PacketTerrain.pendingChunk(user, -1, 0);
    assertNull(blocks.knownStateAt(-1, 64, 0));
    assertTrue(blocks.collisionShapeAt(POS).isEmpty());
    chunk.run();
    assertSame(Material.AIR, blocks.knownStateAt(-1, 64, 0).material());
    PacketTerrain.put(user, POS, bottom);
    assertFalse(blocks.outlineShapeAt(POS).isEmpty());
    user.world().unloadChunk(-1, 0);
    assertNull(blocks.knownStateAt(-1, 64, 0));
    assertTrue(blocks.outlineShapeAt(POS).isEmpty());
  }

  @Test
  void neighborsAreTrackedOnlyWhenTheProtocolNeedsThem() {
    for (int protocol : new int[]{VER_1_8, Blocks.LATEST_PROTOCOL}) {
      var user = PacketTerrain.client(protocol);
      var blocks = user.blocks();
      PacketTerrain.put(user, POS, Material.OAK_FENCE);
      var state = blocks.stateAt(POS);
      var fence = blocks.collisionShapeAt(POS);
      assertSame(fence, blocks.collisionShapeAt(POS));
      assertEquals(-0.375, fence.max(X_AXIS));
      assertNotSame(blocks.outlineShapeAt(POS), fence);
      PacketTerrain.put(user, POS.east(), Material.STONE);
      assertSame(state, blocks.stateAt(POS));
      if (protocol == VER_1_8) {
        assertSame(NEIGHBORS, state.block().shapeCacheBehavior(protocol));
        assertEquals(0, blocks.outlineShapeAt(POS).max(X_AXIS));
        assertEquals(0, blocks.collisionShapeAt(POS).max(X_AXIS));
        user.world().unloadChunk(0, 0);
        assertEquals(-0.375, blocks.outlineShapeAt(POS).max(X_AXIS));
      } else {
        assertSame(STATE, state.block().shapeCacheBehavior(protocol));
        assertSame(fence, blocks.collisionShapeAt(POS));
      }
    }
  }

  @Test
  void collidingSlotsUseAllThreeCoordinatesWithoutTruncatingHeight() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var blocks = user.blocks();
    PacketTerrain.put(user, POS, Material.STONE);
    var stone = blocks.stateAt(POS);
    var original = blocks.collisionShapeAt(POS);
    for (var position : List.of(POS.add(8, 0, 0), POS.add(0, 4096, 0), POS.add(0, 0, -8), POS)) {
      var shape = blocks.collisionShapeAt(user.meta().movement(), stone, position.getX(), position.getY(), position.getZ());
      assertEquals(position.getX(), shape.min(X_AXIS));
      assertEquals(position.getY(), shape.min(Y_AXIS));
      assertEquals(position.getZ(), shape.min(Axis.Z_AXIS));
      assertEquals(-1, original.min(X_AXIS));
      assertEquals(64, original.min(Y_AXIS));
    }
  }

  @Test
  void concurrentReadersCanReplaceTheSameSlotWithoutMovingAnotherReadersShapes() throws Exception {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var blocks = user.blocks();
    var other = POS.add(8, 0, 0);
    PacketTerrain.put(user, POS, Material.STONE);
    PacketTerrain.put(user, other, Material.STONE);
    try (var workers = Executors.newFixedThreadPool(4)) {
      var reads = List.of(POS, other, POS, other).stream().<Callable<Void>>map(position -> () -> {
        int x = position.getX();
        for (int i = 0; i < 2_000; i++) {
          var collision = blocks.collisionShapeAt(position);
          var outline = blocks.outlineShapeAt(x, 64, 0);
          assertEquals(x, collision.min(X_AXIS));
          assertEquals(x, outline.min(X_AXIS));
          assertEquals(x, collision.elementaryBoxes().getFirst().minX);
        }
        return null;
      }).toList();
      for (var read : workers.invokeAll(reads)) {
        read.get();
      }
    }
  }

  @Test
  void scaffoldingRechecksHeightSneakingAndHeldItemsWithoutAnyWorldUpdates() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var blocks = user.blocks();
    var scaffold = Blocks.forProtocol(user.protocolVersion()).get(Material.SCAFFOLDING).defaultBlockState()
      .withProperty(BlockStateProperties.BOTTOM, true)
      .withProperty(BlockStateProperties.STABILITY_DISTANCE, 1);
    PacketTerrain.put(user, POS, scaffold);
    long revision = user.world().terrainRevision();
    var simulation = new MockSimulationEnvironment(user);
    simulation.setPositionY(65);
    var frame = blocks.collisionShapeAt(simulation, scaffold, -1, 64, 0);
    assertEquals(65, frame.max(Y_AXIS));
    assertSame(frame, blocks.collisionShapeAt(simulation, scaffold, -1, 64, 0));
    simulation.setSneaking(true);
    assertEquals(64.125, blocks.collisionShapeAt(simulation, scaffold, -1, 64, 0).max(Y_AXIS));
    assertEquals(65, blocks.collisionShapeAt(POS).max(Y_AXIS));
    simulation.setPositionY(63.5);
    assertTrue(blocks.collisionShapeAt(simulation, scaffold, -1, 64, 0).isEmpty());

    var region = new BlockView.Region(-1, 64, 0, -1, 64, 0);
    assertFalse(blocks.trackRegion(null, region));
    blocks.playerCollisionShapeAt(scaffold, POS);
    assertFalse(blocks.outlineShapeAt(POS).isCubic());
    var item = new ItemStack(MinecraftKey.withDefaultNamespace("scaffolding"), 1, user.protocolVersion());
    user.meta().inventory().playerInventory().restoreContents(Map.of(EquipmentSlot.MAIN_HAND.inventorySlot(0), item));
    assertFalse(blocks.trackRegion(region, region));
    assertTrue(blocks.outlineShapeAt(POS).isCubic());
    assertTrue(blocks.outlineShapeAt(scaffold, -1, 64, 0).isCubic());
    user.meta().inventory().playerInventory().restoreContents(Map.of());
    assertFalse(blocks.outlineShapeAt(POS).isCubic());
    assertEquals(revision, user.world().terrainRevision());

    PacketTerrain.put(user, POS, Material.STONE);
    assertFalse(blocks.trackRegion(region, region));
    blocks.playerCollisionShapeAt(blocks.stateAt(POS), POS);
    assertTrue(blocks.trackRegion(region, region));
  }

  @Test
  void changingAnimationAndFallDistanceNeverReuseThePreviousCollision() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var blocks = user.blocks();
    var simulation = new MockSimulationEnvironment(user);
    PacketTerrain.put(user, POS, Material.SHULKER_BOX);
    var box = blocks.stateAt(POS);
    assertEquals(0, blocks.collisionShapeAt(POS).max(X_AXIS));
    simulation.setShulkerBoxes(Map.of(POS, ShulkerBox.closing(Direction.EAST)));
    assertEquals(0.5, blocks.collisionShapeAt(simulation, box, -1, 64, 0).max(X_AXIS));
    simulation.setShulkerBoxes(Map.of());
    assertEquals(0, blocks.collisionShapeAt(simulation, box, -1, 64, 0).max(X_AXIS));

    PacketTerrain.put(user, POS, Material.MOVING_PISTON);
    var piston = blocks.stateAt(POS);
    assertTrue(blocks.collisionShapeAt(POS).isEmpty());
    var tick = PistonTick.EMPTY.start(new PistonMovement(POS.west(), Direction.EAST, true, List.of()));
    var moving = simulation.mutableViewBeforePush(new Position(-1, 64, 0), null, tick);
    assertEquals(-2, blocks.collisionShapeAt(moving, piston, -1, 64, 0).min(X_AXIS));
    assertTrue(blocks.collisionShapeAt(POS).isEmpty());

    PacketTerrain.put(user, POS, Material.POWDER_SNOW);
    var snow = blocks.stateAt(POS);
    assertTrue(blocks.collisionShapeAt(simulation, snow, -1, 64, 0).isEmpty());
    simulation.addFallDistance(3);
    assertEquals(64 + (double) 0.9F, blocks.collisionShapeAt(simulation, snow, -1, 64, 0).max(Y_AXIS));
  }

  @Test
  void cacheRulesFollowTheProtocolSpecificShapeImplementations() {
    var registry = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
    for (Material material : List.of(Material.SCAFFOLDING, Material.POWDER_SNOW, Material.LIGHT,
      Material.LAVA, Material.MOVING_PISTON, Material.BLUE_SHULKER_BOX)) {
      assertSame(DYNAMIC, registry.get(material).shapeCacheBehavior(Blocks.LATEST_PROTOCOL), material::name);
    }
    for (Material material : List.of(Material.OAK_STAIRS, Material.OAK_DOOR, Material.CHEST, Material.IRON_BARS,
      Material.GLASS_PANE, Material.CHORUS_PLANT, Material.COBBLESTONE_WALL, Material.VINE, Material.REDSTONE_WIRE,
      Material.OAK_FENCE_GATE)) {
      assertSame(NEIGHBORS, registry.get(material).shapeCacheBehavior(VER_1_12_2), material::name);
      assertSame(STATE, registry.get(material).shapeCacheBehavior(VER_1_13), material::name);
    }
    assertSame(STATE, registry.get(Material.WATER).shapeCacheBehavior(VER_1_8));
    assertSame(NEIGHBORS, registry.get(Material.WATER).shapeCacheBehavior(VER_1_13));
    assertSame(STATE, registry.get(Material.WATER).shapeCacheBehavior(VER_1_14));
    assertSame(DYNAMIC, registry.get(Material.WHITE_CARPET).shapeCacheBehavior(VER_1_7_10));
    assertSame(STATE, registry.get(Material.WHITE_CARPET).shapeCacheBehavior(VER_1_8));
  }
}

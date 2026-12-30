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

package de.jpx3.intave.block.shape.resolve;

import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.cache.BlockCaches;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.ShapeResolverPipeline;
import de.jpx3.intave.block.type.BlockTypeAccess;
import de.jpx3.intave.block.variant.BlockVariant;
import de.jpx3.intave.block.variant.BlockVariantRegister;
import de.jpx3.intave.check.movement.environment.MockSimulationEnvironment;
import de.jpx3.intave.player.collider.complex.SimulationResult;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.test.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import de.jpx3.intave.version.ServerProtocolVersion;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.share.Direction.Axis.Y_AXIS;

public final class BlockShapeDrillTests extends IntegrationTests {
  private Block block;
  private Player player;
  private User user;
  private BlockStorage priorMaterial;
  private ShapeResolverPipeline drill;

  public BlockShapeDrillTests() {
    super("BSD");
  }

  @Before
  public void setup() {
    World world = Bukkit.getWorlds().get(0);
    block = world.getBlockAt(0, 0, 0);
    priorMaterial = BlockStorage.store(block);
    player = FakePlayerFactory.createPlayer(
      (methodName, args) -> {
        switch (methodName) {
          case "getWorld":
            return world;
          case "getInventory":
            return new MockEmptyInventory();
          case "getLocation":
            return new Location(world, 0, 0, 0);
          case "getUniqueId":
            return UUID.randomUUID();
          case "getActivePotionEffects":
            return Collections.emptyList();
        }
        return null;
      }
    );
    user = UserFactory.createTestUserFor(player);
    UserRepository.manuallyRegisterUser(player, user);
    drill = DrillResolver.selectedDrill();
    block.setType(Material.AIR);
  }

  @Test(
    testCode = "A",
    severity = Severity.ERROR
  )
  public void testSolidCollision() {
    block.setType(Material.DIAMOND_BLOCK);
    BlockShape blockShape = drill.collisionShapeOf(block.getWorld(), user, block.getType(), 0, 0, 0, 0);
    assertTrue(blockShape.isCubic());
  }

  @Test(
    testCode = "B",
    severity = Severity.ERROR
  )
  public void testSolidOutline() {
    block.setType(Material.DIAMOND_BLOCK);
    BlockShape blockShape = drill.outlineShapeOf(block.getWorld(), user, block.getType(), 0, 0, 0, 0);
    assertTrue(blockShape.isCubic());
  }

  @Test(
    testCode = "C",
    severity = Severity.ERROR
  )
  public void testTransparentCollision() {
    block.setType(Material.AIR, false);
    BlockShape blockShape = drill.collisionShapeOf(block.getWorld(), user, block.getType(), 0, 0, 0, 0);
    assertTrue(blockShape.isEmpty());
  }

  // todo fixme
//  @Test(
//    testCode = "D",
//    severity = Severity.WARNING
//  )
//  public void testTransparentOutline() {
//    block.setType(Material.AIR, false);
//    Material type = block.getType();
//    BlockShape blockShape = drill.outlineShapeOf(block.getWorld(), user, type, 0, 0, 0, 0);
//    if (!blockShape.isEmpty() && IntaveControl.DEBUG_OUTPUT_FOR_TESTS) {
//      System.out.println(type);
//      System.out.println(blockShape);
//    }
//    assertTrue(blockShape.isEmpty());
//  }

  @Test(
    testCode = "E",
    severity = Severity.ERROR
  )
  public void testDeviationFromActualCollision() {
    block.setType(Material.AIR, false);
    BlockShape blockShape = drill.collisionShapeOf(block.getWorld(), user, Material.DIAMOND_BLOCK, 0, 0, 0, 0);
    assertTrue(blockShape.isCubic());
  }

  @Test(
    testCode = "F",
    severity = Severity.WARNING
  )
  public void testDeviationFromActualOutline() {
    block.setType(Material.AIR, false);
    BlockShape blockShape = drill.outlineShapeOf(block.getWorld(), user, Material.DIAMOND_BLOCK, 0, 0, 0, 0);
    assertTrue(blockShape.isCubic());
  }

  @Test(
    testCode = "G",
    severity = Severity.ERROR
  )
  public void testComplexCollisionShape() {
    block.setType(Material.ANVIL, false);
    Material type = block.getType();
    BlockShape blockShape = drill.collisionShapeOf(block.getWorld(), user, type, 0, 0, 0, 0);
    assertFalse(blockShape.isCubic());
  }

  @Test(testCode = "IRON-BARS-26.3", severity = Severity.ERROR)
  public void testViaVersionIronBarsUseFullCrossBesideLeaves() {
    if (MinecraftVersions.VER1_8_0.below() || MinecraftVersions.VER1_9_0.atOrAbove()) {
      return;
    }

    Material ironBars = Material.getMaterial("IRON_FENCE");
    Material leaves = Material.getMaterial("LEAVES");
    assertNotNull(ironBars);
    assertNotNull(leaves);

    World world = block.getWorld();
    int x = 8;
    int y = 200;
    int z = 8;
    List<org.bukkit.block.BlockState> original = new ArrayList<>();
    for (int[] offset : new int[][] {{0, 0}, {0, -1}, {1, 0}, {0, 1}, {-1, 0}}) {
      original.add(world.getBlockAt(x + offset[0], y, z + offset[1]).getState());
    }

    try {
      world.getBlockAt(x, y, z).setType(ironBars, false);
      world.getBlockAt(x, y, z - 1).setType(Material.AIR, false);
      world.getBlockAt(x + 1, y, z).setType(leaves, false);
      world.getBlockAt(x, y, z + 1).setType(Material.AIR, false);
      world.getBlockAt(x - 1, y, z).setType(Material.AIR, false);

      ShapeResolverPipeline pipeline = ShapeResolver.createPipelineFor(drill);
      BlockCache cache = BlockCaches.cacheForPlayerWithResolver(player, pipeline);
      User modernUser = UserFactory.createTestUserFor(player, (usr, key) -> {
        if (key.equals("protocolVersion")) {
          return ProtocolVersions.VER_26_3;
        }
        if (key.equals("blockCache")) {
          return cache;
        }
        return null;
      });
      UserRepository.manuallyRegisterUser(player, modernUser);

      BlockShape shape = cache.collisionShapeAt(x, y, z);
      assertTrue(shape.strictlyInside(x + 0.5, y + 0.5, z + 0.25));
      assertTrue(shape.strictlyInside(x + 0.75, y + 0.5, z + 0.5));
      assertTrue(shape.strictlyInside(x + 0.5, y + 0.5, z + 0.75));
      assertTrue(shape.strictlyInside(x + 0.25, y + 0.5, z + 0.5));
    } finally {
      for (org.bukkit.block.BlockState state : original) {
        state.update(true, false);
      }
    }
  }

  @Test(testCode = "GRASS", severity = Severity.ERROR)
  public void testGrassCollisionShapes() {
    if (!MinecraftVersions.VER26_2.atOrAbove()) {
      return;
    }
    // Exercise both the native shape reader and its material/variant caches.
    ShapeResolverPipeline pipeline = ShapeResolver.createPipelineFor(drill);
    for (String name : new String[]{"GRASS_BLOCK", "SHORT_GRASS", "TALL_GRASS"}) {
      Material material = Material.getMaterial(name);
      assertNotNull(material);
      assertFalse(BlockVariantRegister.variantIdsOf(material).isEmpty());
      boolean solid = name.equals("GRASS_BLOCK");
      for (int variant : BlockVariantRegister.variantIdsOf(material)) {
        for (ShapeResolverPipeline resolver : new ShapeResolverPipeline[]{drill, pipeline}) {
          for (int y : new int[]{-32, 0, 64}) {
            BlockShape shape = resolver.collisionShapeOf(block.getWorld(), user, material, variant, 0, y, 0);
            if (solid) {
              assertEquals(Collections.singletonList(new BoundingBox(0, y, 0, 1, y + 1, 1)), shape.elementaryBoxes());
              BoundingBox standing = new BoundingBox(0.2, y + 1, 0.2, 0.8, y + 2.8, 0.8);
              assertEquals(0.0, shape.allowedOffset(Y_AXIS, standing, -0.08));
            } else if (!shape.isEmpty()) {
              fail(name + " variant " + variant + " has a collision shape: " + shape.elementaryBoxes());
            }
          }
        }
      }
    }
  }

  @Test(testCode = "SLAB-VARIANT-1.8", severity = Severity.ERROR)
  public void testPredictedSlabUsesItsOwnHalfOverAir() {
    if (MinecraftVersions.VER1_8_0.below() || MinecraftVersions.VER1_9_0.atOrAbove()) {
      return;
    }
    ShapeResolverPipeline pipeline = ShapeResolver.createPipelineFor(drill);
    for (String name : new String[]{"STEP", "WOOD_STEP", "STONE_SLAB2"}) {
      Material material = Material.valueOf(name);
      for (int variant : new int[]{8, 0}) {
        BlockShape collision = pipeline.collisionShapeOf(block.getWorld(), user, material, variant, 0, 0, 0);
        BlockShape outline = pipeline.outlineShapeOf(block.getWorld(), user, material, variant, 0, 0, 0);
        assertEquals(variant == 8 ? 0.5 : 0.0, collision.min(Y_AXIS));
        assertEquals(variant == 8 ? 1.0 : 0.5, collision.max(Y_AXIS));
        assertEquals(collision.outline(), outline.outline());
      }
    }
  }

  @Test(testCode = "PISTON-VARIANT-1.8", severity = Severity.ERROR)
  public void testLegacyPistonUsesSentVariantForBothShapes() {
    if (MinecraftVersions.VER1_8_0.below() || MinecraftVersions.VER1_9_0.atOrAbove()) return;
    ShapeResolverPipeline pipeline = ShapeResolver.createPipelineFor(drill);
    for (String name : new String[]{"PISTON_BASE", "PISTON_STICKY_BASE"}) {
      Material material = Material.valueOf(name);
      for (Direction facing : Direction.values()) {
        for (boolean extended : new boolean[]{false, true}) {
          int variant = facing.getIndex() | (extended ? 8 : 0);
          BlockShape collision = pipeline.collisionShapeOf(block.getWorld(), user, material, variant, 2, 64, -3);
          BlockShape outline = pipeline.outlineShapeOf(block.getWorld(), user, material, variant, 2, 64, -3);
          assertEquals(collision.outline(), outline.outline());
          for (Direction.Axis axis : Direction.Axis.values()) {
            double origin = axis.select(2, 64, -3);
            assertEquals(origin + (extended && facing == axis.negative() ? 0.25 : 0), collision.min(axis));
            assertEquals(origin + (extended && facing == axis.positive() ? 0.75 : 1), collision.max(axis));
          }
        }
      }
    }
  }

  @Test(testCode = "PISTON-FACE", severity = Severity.ERROR)
  public void testDownwardPistonFaceAfterCachingRetractedShape() {
    if (!MinecraftVersions.VER26_4.atOrAbove()) return;
    ShapeResolverPipeline pipeline = ShapeResolver.createPipelineFor(drill);
    for (String name : new String[]{"PISTON", "STICKY_PISTON"}) {
      Material material = Material.valueOf(name);
      int checked = 0;
      for (boolean extended : new boolean[]{false, true}) {
        for (int id : BlockVariantRegister.variantIdsOf(material)) {
          BlockVariant state = BlockVariantRegister.variantOf(material, id);
          if (state.enumProperty(Direction.class, "facing") != Direction.DOWN
            || !Boolean.valueOf(extended).equals(state.propertyOf("extended"))) continue;
          BlockShape shape = pipeline.collisionShapeOf(block.getWorld(), user, material, id, 0, 64, 0);
          assertEquals(!extended, shape.normalized(0, 64, 0).hasFullDownFace());
          checked++;
        }
      }
      assertEquals(2, checked);
    }
  }

  @Test(testCode = "GRASS-MOVE", severity = Severity.ERROR)
  public void testMovementThroughGrassAndOntoGrassBlocks() throws Exception {
    if (!MinecraftVersions.VER26_2.atOrAbove()) {
      return;
    }
    World world = block.getWorld();
    // Keep the fixture clear of the generated terrain and restore exact block states.
    List<org.bukkit.block.BlockState> original = new ArrayList<>();
    BlockCache cache = BlockCaches.cacheForPlayer(player);
    User collisionUser = UserFactory.createTestUserFor(player, (usr, key) -> {
      if (key.equals("protocolVersion")) {
        return ServerProtocolVersion.current();
      }
      if (key.equals("blockCache")) {
        return cache;
      }
      return null;
    });
    try {
      for (int x = 0; x <= 2; x++) {
        for (int z = 0; z <= 1; z++) {
          for (int y = 200; y <= 203; y++) {
            Block fixtureBlock = world.getBlockAt(x, y, z);
            original.add(fixtureBlock.getState());
            fixtureBlock.setType(Material.getMaterial(y == 200 ? "GRASS_BLOCK" : "AIR"), false);
          }
        }
      }
      for (String name : new String[]{"SHORT_GRASS", "TALL_GRASS", "GRASS_BLOCK"}) {
        world.getBlockAt(1, 201, 0).setType(Material.getMaterial(name), false);
        cache.invalidateAll();
          MockSimulationEnvironment environment = new MockSimulationEnvironment();
          BoundingBox box = new BoundingBox(0.2, 201, 0.2, 0.8, 202.8, 0.8);
          environment.setBoundingBox(box);
          environment.setPosition(0.5, 201, 0.5);
          environment.setOnGround(true);
          for (double dx : new double[]{0.8, 0.4}) {
            SimulationResult result = CompletableFuture.supplyAsync(() -> collisionUser.collider().collide(
              collisionUser, environment, new Motion(dx, -0.08, 0), 0.5, 201, 0.5, false)).get(5, TimeUnit.SECONDS);
            assertEquals(name.equals("GRASS_BLOCK") ? 1.0 - box.maxX : dx, result.offsetMotion().motionX);
            assertEquals(0.0, result.offsetMotion().motionY);
            assertTrue(result.onGround());
          }
      }
    } finally {
      for (org.bukkit.block.BlockState state : original) {
        state.update(true, false);
      }
    }
  }

  @Test(testCode = "GRASS-ASYNC", severity = Severity.ERROR)
  public void testGrassCollisionOffServerThread() throws Exception {
    if (!MinecraftVersions.VER26_2.atOrAbove()) {
      return;
    }
    block.setType(Material.getMaterial("GRASS_BLOCK"), false);
    World world = block.getWorld();
    Material material = block.getType();
    BlockShape shape = CompletableFuture.supplyAsync(() -> drill.collisionShapeOf(
      world, user, material, 0, 0, 0, 0)).get(5, TimeUnit.SECONDS);
    assertEquals(material, CompletableFuture.supplyAsync(() -> BlockTypeAccess.typeAccess(block)).get(5, TimeUnit.SECONDS));
    if (!shape.isCubic()) {
      fail("Loaded grass block has no solid collision shape off the server thread: " + shape.elementaryBoxes());
    }
  }

  @After
  public void teardown() {
    priorMaterial.restore();
    UserRepository.unregisterUser(player);
  }
}

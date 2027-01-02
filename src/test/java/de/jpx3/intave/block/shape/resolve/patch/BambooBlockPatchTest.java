/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.block.shape.resolve.patch;

import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Position;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class BambooBlockPatchTest {
  private static final BlockPosition TARGET = new BlockPosition(7, 64, -3);
  private static final double CENTER_X = 7.25 + 0.5 * (5 / 15.0F);
  private static final double CENTER_Z = -2.75 + 0.5 * (2 / 15.0F);
  private final BambooBlockPatch patch = new BambooBlockPatch();

  @Test
  void bambooEdgesOutsideTheCollisionBoxCanBeMined() {
    assertStalk(BoundingBox.originFromX16(1, 0, 1, 7, 16, 7), 6);
  }

  @Test
  void largeBambooLeavesHaveAWiderOutline() {
    assertStalk(BoundingBox.originFromX16(-1, 0, -1, 9, 16, 9), 10);
  }

  private void assertStalk(BlockShape cachedOutline, int width) {
    // VariantCachePipe keeps the native offset of the first column sampled, here (0, 0).
    assertTrue(patch.appliesTo(Material.BAMBOO));
    BlockShape cachedCollision = BoundingBox.originFromX16(2.5, 0, 2.5, 5.5, 16, 5.5);
    BlockShape outline = patch.outlinePatch(null, null, 7, 64, -3, Material.BAMBOO, 0,
      cachedOutline.contextualized(TARGET)).contextualized(TARGET);
    BlockShape collision = patch.collisionPatch(null, null, 7, 64, -3, Material.BAMBOO, 0,
      cachedCollision.contextualized(TARGET)).contextualized(TARGET);
    double radius = width / 32.0;
    double x = CENTER_X + radius - 1 / 32.0;
    var from = new Position(x, 64.5, -5);
    var to = new Position(x, 64.5, -2);
    var hit = outline.clip(from, to, TARGET, true);
    assertNotNull(hit);
    assertEquals(Direction.NORTH, hit.sideHit);
    assertEquals(CENTER_Z - radius, hit.hitVec.z(), 1e-8);
    assertNull(collision.clip(from, to, TARGET, true));
    assertEquals(3 / 16.0, collision.outline().sizeX());
    assertNull(outline.clip(from.add(1 / 16.0, 0, 0), to.add(1 / 16.0, 0, 0), TARGET, true));
  }

  @Test
  void bambooSaplingUsesTheOffsetAtTheQueriedPosition() {
    assertTrue(patch.appliesTo(Material.BAMBOO_SAPLING));
    BlockShape cached = BoundingBox.originFromX16(0, 0, 0, 8, 12, 8);
    BlockShape shoot = patch.outlinePatch(null, null, 7, 64, -3, Material.BAMBOO_SAPLING, 0,
      cached.contextualized(TARGET)).contextualized(TARGET);
    assertEquals(CENTER_X + 0.25, shoot.outline().maxX);
    assertEquals(CENTER_Z - 0.25, shoot.outline().minZ);
    assertEquals(64.75, shoot.outline().maxY);
    assertTrue(patch.collisionPatch(null, null, 7, 64, -3, Material.BAMBOO_SAPLING, 0, BlockShapes.emptyShape()).isEmpty());
  }

  @Test
  void leavesEmptyShapesAndSolidBambooBlocksAlone() {
    assertTrue(patch.outlinePatch(null, null, 7, 64, -3, Material.BAMBOO, 0, BlockShapes.emptyShape()).isEmpty());
    assertFalse(patch.appliesTo(Material.BAMBOO_BLOCK));
    assertFalse(patch.appliesTo(Material.POTTED_BAMBOO));
  }
}

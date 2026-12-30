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

import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.share.ChunkColumnData;
import de.jpx3.intave.share.PalettedContainer;
import de.jpx3.intave.share.ChunkSectionData;
import de.jpx3.intave.world.section.PalettedSection;
import de.jpx3.intave.world.section.SectionView;
import org.junit.jupiter.api.Test;

import java.util.List;

import static de.jpx3.intave.share.PalettedContainerType.BLOCK_STATES;
import static org.junit.jupiter.api.Assertions.*;

final class PacketWorldTest {
  private final BlockRegistry registry = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
  private final int stone = registry.defaultStateId(Material.STONE);
  private final int dirt = registry.defaultStateId(Material.DIRT);
  private final BlockPosition pos = new BlockPosition(-1, 64, -16);
  private final World.Client world = World.create();

  @Test
  void cachedColumnsFollowVisibilityAndReplacementEvenWhenTheirCoordinatesAlias() {
    world.updateViewDistance(2);
    world.stageChunkUpdate(-1, -1, registry, ChunkColumnData.EMPTY, true).run();
    world.stageChunkUpdate(1, -1, registry, ChunkColumnData.EMPTY, true).run();
    var other = pos.add(32, 0, 0);
    world.stageBlockUpdates(List.of(new BlockUpdate(pos, stone), new BlockUpdate(other, dirt))).run();
    assertSame(registry.stateById(stone), world.stateAt(pos));
    assertSame(registry.stateById(dirt), world.stateAt(other));
    world.updateViewCenter(-5, -1);
    assertNull(world.knownStateAt(other.getX(), other.getY(), other.getZ()));
    assertSame(registry.stateById(stone), world.stateAt(pos));
    world.updateViewCenter(0, 0);
    assertSame(registry.stateById(dirt), world.stateAt(other));
    var replacement = world.stageChunkUpdate(1, -1, registry, ChunkColumnData.EMPTY, true);
    assertNull(world.knownStateAt(other.getX(), other.getY(), other.getZ()));
    replacement.run();
    assertEquals(Material.AIR, world.stateAt(other).material());
    world.unloadChunk(1, -1);
    assertNull(world.knownStateAt(other.getX(), other.getY(), other.getZ()));
  }

  @Test
  void changesWaitForFeedbackAndSkipReplacedColumns() {
    world.stageChunkUpdate(-1, -1, registry, ChunkColumnData.EMPTY, true).run();
    var pending = world.stageChunkUpdate(0, -1, registry, ChunkColumnData.EMPTY, true);
    var changes = world.stageBlockUpdates(List.of(new BlockUpdate(pos, stone), new BlockUpdate(pos.east(), dirt)));
    assertEquals(Material.AIR, world.stateAt(pos).material());
    assertEquals(-1, world.confirmedBlockStateIdAt(-1, 64, -16));
    pending.run();
    world.unloadChunk(0, -1);
    world.stageChunkUpdate(0, -1, registry, ChunkColumnData.EMPTY, true).run();
    changes.run();
    assertEquals(stone, world.confirmedBlockStateIdAt(-1, 64, -16));
    assertEquals(0, world.confirmedBlockStateIdAt(0, 64, -16));
  }

  @Test
  void sectionBatchPreservesRetainedLayersAndAppliesRepeatedPositionsInOrder() {
    world.enterDimension("overworld", DimensionTypes.OVERWORLD, true);
    var data = new ChunkColumnData(List.of(new ChunkSectionData(4096, PalettedContainer.single(BLOCK_STATES, stone), null)));
    world.stageChunkUpdate(-1, -1, registry, data, true).run();
    var original = world.sectionAt(-1, -4, -1);
    long hash = original.hash();
    original.retain();
    try {
      var first = new BlockPosition(-16, -64, -16);
      var last = new BlockPosition(-1, -49, -1);
      world.stageBlockUpdates(List.of(
        new BlockUpdate(first, 0), new BlockUpdate(last, 0), new BlockUpdate(first, dirt)
      )).run();
      assertEquals(hash, original.hash());
      assertSame(registry.stateById(stone), original.stateAt(0, 0, 0));
      assertNotEquals(hash, world.sectionAt(-1, -4, -1).hash());
      assertSame(registry.stateById(dirt), world.stateAt(first));
      assertSame(registry.stateById(stone), world.stateAt(first.east()));
      assertEquals(Material.AIR, world.stateAt(last).material());
      world.stageBlockUpdates(List.of(new BlockUpdate(first, stone), new BlockUpdate(first.up(16), dirt))).run();
      assertSame(registry.stateById(stone), world.stateAt(first));
      assertSame(registry.stateById(dirt), world.stateAt(first.up(16)));
    } finally {
      original.release();
    }
  }

  @Test
  void acknowledgedPredictionsDoNotLeakBetweenColumns() {
    world.stageChunkUpdate(-1, -1, registry, ChunkColumnData.EMPTY, true).run();
    world.stageChunkUpdate(0, -1, registry, ChunkColumnData.EMPTY, true).run();
    var other = pos.add(16, 0, 0);
    assertTrue(world.predictBlockState(pos, registry.stateById(stone), 1));
    world.acknowledgeBlockPredictions(world.epoch(), 1);
    assertTrue(world.predictBlockState(other, registry.stateById(dirt), 2));
    assertTrue(world.predictBlockState(pos, registry.stateById(stone), 3));
    world.acknowledgeBlockPredictions(world.epoch(), 2);
    assertEquals(1, world.pendingPredictionCount());
    assertSame(registry.stateById(stone), world.stateAt(pos));
    assertEquals(Material.AIR, world.stateAt(other).material());
  }

  @Test
  void sectionViewsOverlayPredictionsOnConfirmedBlocksOnlyInTheirOwnSection() {
    world.enterDimension("overworld", DimensionTypes.OVERWORLD, true);
    world.stageChunkUpdate(-1, -1, registry, ChunkColumnData.EMPTY, true).run();
    var lower = new BlockPosition(-1, -16, -16);
    var upper = lower.up(16);
    world.stageBlockUpdates(List.of(
      new BlockUpdate(lower, stone), new BlockUpdate(lower.up(), stone), new BlockUpdate(upper, dirt)
    )).run();
    var lowerSection = world.sectionAt(-1, -1, -1);
    var upperSection = world.sectionAt(-1, 0, -1);

    assertTrue(world.predictBlockState(lower, registry.stateById(dirt), 1));
    var lowerView = world.sectionViewAt(-1, -1, -1);
    assertSame(registry.stateById(dirt), lowerView.stateAt(15, 0, 0));
    assertSame(registry.stateById(stone), lowerView.stateAt(15, 1, 0));
    assertSame(registry.stateById(stone), lowerSection.stateAt(15, 0, 0));
    assertSame(upperSection, world.sectionViewAt(-1, 0, -1));
    assertSame(SectionView.AIR, world.sectionViewAt(-1, -2, -1));
    assertSame(SectionView.AIR, world.sectionViewAt(-1, -5, -1));
    assertEquals(stone, world.confirmedBlockStateIdAt(-1, -16, -16));
    assertFalse(world.hasPredictionAt(-1, 0, -16, false));

    assertTrue(world.predictBlockState(upper, registry.stateById(stone), 2));
    assertEquals(2, world.pendingPredictionCount());
    assertSame(registry.stateById(dirt), world.stateAt(lower));
    assertSame(registry.stateById(stone), world.stateAt(upper));
    world.acknowledgeBlockPredictions(world.epoch(), 1);
    assertSame(lowerSection, world.sectionViewAt(-1, -1, -1));
    assertSame(registry.stateById(stone), world.sectionViewAt(-1, 0, -1).stateAt(15, 0, 0));
    assertTrue(world.hasPredictionAt(-1, 0, -16, true));
    assertTrue(world.discardPredictionAt(-1, 0, -16));
    assertSame(upperSection, world.sectionViewAt(-1, 0, -1));
    assertEquals(0, world.pendingPredictionCount());
  }

  @Test
  void sectionViewsMaskTerrainOutsidePartialHeightBounds() {
    world.enterDimension("test", new WorldHeight.Bounds(-12, -2), true);
    var data = new ChunkColumnData(List.of(new ChunkSectionData(4096, PalettedContainer.single(BLOCK_STATES, stone), null)));
    var load = world.stageChunkUpdate(-1, -1, registry, data, true);
    assertSame(SectionView.AIR, world.sectionViewAt(-1, -1, -1));
    load.run();
    assertTrue(world.predictBlockState(-1, -12, -16, registry.stateById(dirt), 1));
    var view = world.sectionViewAt(-1, -1, -1);
    assertEquals(Material.AIR, view.stateAt(15, 3, 0).material());
    assertEquals(Material.DIRT, view.stateAt(15, 4, 0).material());
    assertEquals(Material.STONE, view.stateAt(15, 13, 0).material());
    assertEquals(Material.AIR, view.stateAt(15, 14, 0).material());
  }

  @Test
  void replacingOrEvictingAColumnDropsAllOfItsPredictedSections() {
    world.updateViewDistance(2);
    world.stageChunkUpdate(-1, -1, registry, ChunkColumnData.EMPTY, true).run();
    world.predictBlockState(pos, registry.stateById(stone), 1);
    world.predictBlockState(pos.up(16), registry.stateById(dirt), 2);
    var replacement = world.stageChunkUpdate(-1, -1, registry, ChunkColumnData.EMPTY, true);
    assertEquals(0, world.pendingPredictionCount());
    replacement.run();
    world.predictBlockState(pos, registry.stateById(dirt), 3);
    world.acknowledgeBlockPredictions(world.epoch(), 2);
    assertSame(registry.stateById(dirt), world.stateAt(pos));
    assertSame(SectionView.AIR, world.sectionViewAt(-1, 5, -1));
    world.updateViewCenter(12, 12);
    world.updateViewDistance(3);
    assertEquals(0, world.pendingPredictionCount());
  }

  @Test
  void onlyTheLastPredictionRestoresDirectReadsOfAnEmptySection() {
    world.stageChunkUpdate(-1, -1, registry, ChunkColumnData.EMPTY, true).run();
    world.predictBlockState(pos, registry.stateById(stone), 3);
    world.predictBlockState(pos, registry.stateById(dirt), 2);
    world.predictBlockState(pos.up(), registry.stateById(stone), -1);
    world.acknowledgeBlockPredictions(world.epoch(), 2);
    assertEquals(2, world.pendingPredictionCount());
    assertSame(registry.stateById(dirt), world.stateAt(pos));
    world.acknowledgeBlockPredictions(world.epoch(), 3);
    assertEquals(1, world.pendingPredictionCount());
    var view = world.sectionViewAt(-1, 4, -1);
    assertEquals(Material.AIR, view.stateAt(15, 0, 0).material());
    assertSame(registry.stateById(stone), view.stateAt(15, 1, 0));
    assertTrue(world.discardPredictionAt(-1, 65, -16));
    assertSame(SectionView.AIR, world.sectionViewAt(-1, 4, -1));
  }

  @Test
  void repeatedWireIdsKeepTheRevisionUnlessTheyClearAPrediction() {
    world.stageChunkUpdate(-1, -1, registry, ChunkColumnData.EMPTY, true).run();
    var updates = List.of(new BlockUpdate(pos, stone));
    world.stageBlockUpdates(updates).run();
    long revision = world.terrainRevision();
    assertTrue(world.stageBlockUpdates(updates).applyAndReportNearbyUpdates(pos));
    assertEquals(revision, world.terrainRevision());
    assertTrue(world.predictBlockState(pos, registry.stateById(dirt), -1));
    long predicted = world.terrainRevision();
    world.stageBlockUpdates(updates).run();
    assertNotEquals(predicted, world.terrainRevision());
    assertEquals(0, world.pendingPredictionCount());
    assertSame(registry.stateById(stone), world.stateAt(pos));
    assertSame(world.sectionAt(-1, 4, -1), world.sectionViewAt(-1, 4, -1));
  }

  @Test
  void negativeCoordinatesAndPalettesAreLocalToEachRecipient() {
    var other = World.create();
    int[] ids = new int[4096];
    int[] indices = new int[4096];
    for (int i = 0; i < ids.length; i++) {
      indices[i] = (i ^ (i >> 4) ^ (i >> 8)) & 1;
      ids[i] = indices[i] == 1 ? dirt : stone;
    }
    var indirect = PalettedContainer.indirect(BLOCK_STATES, 4, new int[]{stone, dirt}, indices);
    var direct = PalettedContainer.direct(BLOCK_STATES, 16, ids);
    var data = new ChunkColumnData(List.of(new ChunkSectionData(4096, indirect, null), new ChunkSectionData(4096, direct, null)));
    for (var recipient : List.of(world, other)) {
      recipient.enterDimension("overworld", DimensionTypes.OVERWORLD, true);
      recipient.stageChunkUpdate(-1, -1, registry, data, true).run();
      for (int i = 0; i < ids.length; i++) {
        int x = -16 + (i & 15);
        int y = -64 + (i >> 8);
        int z = -16 + (i >> 4 & 15);
        assertEquals(ids[i], recipient.confirmedBlockStateIdAt(x, y, z));
        assertSame(registry.stateById(ids[i]), recipient.stateAt(x, y + 16, z));
      }
    }
    world.stageBlockUpdates(List.of(new BlockUpdate(new BlockPosition(-16, -64, -16), 0))).run();
    assertEquals(0, world.confirmedBlockStateIdAt(-16, -64, -16));
    assertEquals(stone, other.confirmedBlockStateIdAt(-16, -64, -16));
    assertEquals(stone, world.confirmedBlockStateIdAt(-16, -48, -16));
    assertNull(world.knownStateAt(-16, -65, -16));
    assertNull(world.knownStateAt(-17, -64, -16));
  }

  @Test
  void updatesBehindChunkDataWaitAndStaleOrRepeatedFeedbackCannotRollBackBlocks() {
    Runnable first = world.stageChunkUpdate(-1, -1, registry, ChunkColumnData.EMPTY, true);
    var update = world.stageBlockUpdates(List.of(new BlockUpdate(pos, stone)));
    assertNull(world.knownStateAt(-1, 64, -16));
    first.run();
    assertEquals(-1, world.confirmedBlockStateIdAt(-1, 64, -16));
    assertEquals(Material.AIR, world.stateAt(pos).material());
    assertTrue(update.applyAndReportNearbyUpdates(pos));
    first.run();
    assertFalse(update.applyAndReportNearbyUpdates(pos));
    assertEquals(stone, world.confirmedBlockStateIdAt(-1, 64, -16));
    var oldUpdate = world.stageBlockUpdates(List.of(new BlockUpdate(pos, dirt)));
    world.stageChunkUpdate(-1, -1, registry, ChunkColumnData.EMPTY, true).run();
    assertFalse(oldUpdate.applyAndReportNearbyUpdates(pos));
    assertEquals(0, world.confirmedBlockStateIdAt(-1, 64, -16));
    world.unloadChunk(-1, -1);
    world.stageBlockUpdates(List.of(new BlockUpdate(pos, dirt))).run();
    world.stageChunkUpdate(-1, -1, registry, ChunkColumnData.EMPTY, false).run();
    assertFalse(world.isChunkLoaded(-1, -1));
    assertFalse(world.predictBlockState(pos, registry.stateById(stone), 1));
  }

  @Test
  void partialColumnsInvalidatePredictionsOnlyInSectionsTheyReplace() {
    world.stageChunkUpdate(-1, -1, registry, ChunkColumnData.EMPTY, true).run();
    world.predictBlockState(pos, registry.stateById(dirt), 1);
    world.predictBlockState(pos.up(16), registry.stateById(dirt), 1);
    var data = new ChunkColumnData(List.of(new ChunkSectionData(4096, PalettedContainer.single(BLOCK_STATES, stone), null)));
    Runnable merge = world.stageChunkUpdate(-1, -1, registry, data.withSectionMask(1 << 4), false);
    assertEquals(2, world.pendingPredictionCount());
    assertEquals(Material.DIRT, world.stateAt(pos).material());
    merge.run();
    assertEquals(Material.STONE, world.stateAt(pos).material());
    assertSame(world.sectionAt(-1, 4, -1), world.sectionViewAt(-1, 4, -1));
    assertSame(registry.stateById(dirt), world.sectionViewAt(-1, 5, -1).stateAt(15, 0, 0));
    assertEquals(Material.DIRT, world.stateAt(pos.up(16)).material());
    assertEquals(1, world.pendingPredictionCount());
    world.stageBlockUpdates(List.of(new BlockUpdate(pos, 0))).run();
    merge.run();
    assertEquals(0, world.confirmedBlockStateIdAt(-1, 64, -16));
    world.unloadChunk(-1, -1);
    assertEquals(0, world.pendingPredictionCount());
  }

  @Test
  void respawnAndDimensionChangesPreserveOnlyTheCurrentWorld() {
    world.enterDimension("a", DimensionTypes.OVERWORLD, true);
    long epoch = world.epoch();
    world.stageChunkUpdate(-1, -1, registry, ChunkColumnData.EMPTY, true).run();
    world.enterDimension("a", DimensionTypes.OVERWORLD, false);
    assertTrue(world.isChunkLoaded(-1, -1));
    var earlier = world.stageBlockUpdates(List.of(new BlockUpdate(pos, dirt)));
    world.enterDimension("b", DimensionTypes.OVERWORLD, false);
    assertFalse(world.isChunkLoaded(-1, -1));
    world.stageChunkUpdate(-1, -1, registry, ChunkColumnData.EMPTY, true).run();
    world.predictBlockState(pos, registry.stateById(stone), 1);
    earlier.run();
    world.acknowledgeBlockPredictions(epoch, 1);
    assertEquals(Material.STONE, world.stateAt(pos).material());
    assertEquals(0, world.confirmedBlockStateIdAt(-1, 64, -16));
    world.enterDimension("b", DimensionTypes.OVERWORLD, true);
    assertFalse(world.isChunkLoaded(-1, -1));
    assertEquals(0, world.pendingPredictionCount());
    world.stageChunkUpdate(-1, -1, registry, ChunkColumnData.EMPTY, true).run();
    world.enterDimension("b", DimensionTypes.LEGACY, false);
    assertFalse(world.isChunkLoaded(-1, -1));
  }

  @Test
  void legacyMetadataSurvivesReadsCopiesAndUnrelatedUpdates() {
    var legacy = Blocks.forProtocol(47);
    int alias = legacy.stateIdAtOrAfter(1);
    while (alias >= 0 && legacy.stateId(legacy.stateById(alias)) == alias) {
      alias = legacy.stateIdAtOrAfter(alias + 1);
    }
    assertTrue(alias >= 0);
    var palette = PalettedContainer.single(BLOCK_STATES, alias);
    var data = new ChunkColumnData(List.of(new ChunkSectionData(4096, palette, null)));
    world.stageChunkUpdate(-1, -1, legacy, data.withSectionMask(1 << 4), true).run();
    var section = (PalettedSection) world.sectionAt(-1, 4, -1);
    long before = section.hash();
    var copy = section.mutableCopy();
    assertEquals(alias, copy.wireIdAt(15, 0, 0));
    assertTrue(copy.identicalTo(section));
    int replacement = legacy.defaultStateId(Material.DIRT);
    world.stageBlockUpdates(List.of(new BlockUpdate(pos.up(), replacement))).run();
    assertEquals(alias, world.confirmedBlockStateIdAt(-1, 64, -16));
    assertEquals(replacement, world.confirmedBlockStateIdAt(-1, 65, -16));
    assertNotEquals(before, section.hash());
    assertEquals(before, copy.hash());
    assertFalse(copy.identicalTo(section));
  }
}

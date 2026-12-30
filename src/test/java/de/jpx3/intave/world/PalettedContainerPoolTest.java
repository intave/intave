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
import de.jpx3.intave.share.ChunkSectionData;
import de.jpx3.intave.share.PalettedContainer;
import io.netty.channel.DefaultEventLoopGroup;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;

import static de.jpx3.intave.share.PalettedContainerType.BLOCK_STATES;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;

final class PalettedContainerPoolTest {
  private final BlockRegistry registry = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
  private final int stone = registry.defaultStateId(Material.STONE);
  private final int dirt = registry.defaultStateId(Material.DIRT);
  private final PalettedContainerPool pool = PalettedContainerPool.create();

  @Test
  void equalContainersShareWithinOneRegistry() {
    var first = PalettedContainer.direct(BLOCK_STATES, 16, new int[4096]);
    var second = PalettedContainer.direct(BLOCK_STATES, 16, new int[4096]);
    assertNotSame(first, second);
    assertSame(first, pool.intern(registry, first));
    assertSame(first, pool.intern(registry, second));
    assertSame(second, pool.intern(Blocks.forProtocol(47), second));
    assertSame(second, PalettedContainerPool.UNSHARED.intern(registry, second));
    var edited = second.withValue(100, stone, 16);
    assertSame(edited, pool.intern(registry, edited));
    assertEquals(0, first.value(100));
  }

  @Test
  void pooledStorageIsIndependentOfCallerOwnedArrays() {
    int[] ids = {stone, dirt};
    int[] indices = new int[4096];
    var container = pool.intern(registry, PalettedContainer.indirect(BLOCK_STATES, 4, ids, indices));
    ids[0] = dirt;
    indices[0] = 1;
    container.paletteIds()[0] = dirt;
    container.values()[0] = dirt;
    assertEquals(stone, container.value(0));
    assertSame(container, pool.intern(registry, stoneColumn().sections().get(0).blockStates()));
  }

  @Test
  void matchingHashesDoNotMergeDifferentWireIds() {
    var first = PalettedContainer.indirect(BLOCK_STATES, 4, new int[]{1, 32}, new int[4096]);
    var second = PalettedContainer.indirect(BLOCK_STATES, 4, new int[]{2, 1}, new int[4096]);
    assertEquals(first.hashCode(), second.hashCode());
    assertNotEquals(first, second);
    assertSame(first, pool.intern(registry, first));
    assertSame(second, pool.intern(registry, second));
  }

  @Test
  void fullAndPartialUpdatesShareOnlyTheBaseStorage() {
    var bases = new ArrayList<PalettedContainer>();
    PalettedContainerPool recording = (registry, container) -> {
      var base = pool.intern(registry, container);
      bases.add(base);
      return base;
    };
    var first = World.create(recording);
    var second = World.create(recording);
    var pos = new BlockPosition(1, 2, 3);
    first.stageChunkUpdate(0, 0, registry, stoneColumn(), true).run();
    second.stageChunkUpdate(0, 0, registry, ChunkColumnData.EMPTY, true).run();
    var confirm = second.stageChunkUpdate(0, 0, registry, stoneColumn(), false);
    assertEquals(2, bases.size());
    assertSame(bases.get(0), bases.get(1));
    assertTrue(second.stateAt(pos).isAir());
    confirm.run();
    assertNotSame(first.sectionAt(0, 0, 0), second.sectionAt(0, 0, 0));
    assertTrue(first.predictBlockState(pos, Blocks.AIR.defaultBlockState(), 1));
    first.stageBlockUpdates(List.of(new BlockUpdate(pos, dirt))).run();
    assertTrue(first.stateAt(pos).isAir());
    assertEquals(dirt, first.confirmedBlockStateIdAt(1, 2, 3));
    assertEquals(stone, second.confirmedBlockStateIdAt(1, 2, 3));
    assertFalse(second.hasPrediction(1, 2, 3));
    first.acknowledgeBlockPredictions(first.epoch(), 1);
    assertEquals(Material.DIRT, first.stateAt(pos).material());
    first.unloadChunk(0, 0);
    assertEquals(Material.STONE, second.stateAt(pos).material());
    assertEquals(stone, bases.get(0).value(1, 2, 3));
    assertEquals(2, bases.size());
  }

  @Test
  void simultaneousLoadsOnSeparateEventLoopsAgreeOnOneContainer() throws Exception {
    var loops = new DefaultEventLoopGroup(2);
    try {
      var start = new CyclicBarrier(2);
      Callable<PalettedContainer> load = () -> {
        var container = stoneColumn().sections().get(0).blockStates();
        start.await(5, SECONDS);
        return pool.intern(registry, container);
      };
      var first = loops.next().submit(load);
      var second = loops.next().submit(load);
      assertSame(first.get(10, SECONDS), second.get(10, SECONDS));
    } finally {
      loops.shutdownGracefully(0, 5, SECONDS).sync();
    }
  }

  private ChunkColumnData stoneColumn() {
    var blocks = PalettedContainer.indirect(BLOCK_STATES, 4, new int[]{stone, dirt}, new int[4096]);
    return new ChunkColumnData(List.of(new ChunkSectionData(4096, blocks, null)));
  }
}

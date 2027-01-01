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

package de.jpx3.intave.world;

import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import io.netty.channel.DefaultEventLoopGroup;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;

import static de.jpx3.intave.world.PalettedContainerFixtures.withValue;
import static de.jpx3.intave.world.PalettedContainerType.BLOCK_STATES;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;

final class PalettedContainerPoolTest {
  private final BlockRegistry registry = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
  private final int stone = registry.defaultStateId(Material.STONE);
  private final int dirt = registry.defaultStateId(Material.DIRT);
  private final PalettedContainerPool pool = PalettedContainerPool.create();

  @Test
  void equalContainersShareWithinOneRegistry() {
    var first = PalettedContainer.withoutPalette(BLOCK_STATES, 16, new int[4096]);
    var second = PalettedContainer.withoutPalette(BLOCK_STATES, 16, new int[4096]);
    assertNotSame(first, second);
    assertSame(first, pool.intern(registry, first));
    assertSame(first, pool.intern(registry, second));
    assertSame(second, pool.intern(Blocks.forProtocol(47), second));
    assertSame(second, PalettedContainerPool.create().intern(registry, second));
    assertSame(first, PalettedContainerPool.UNSHARED.intern(registry, first));
    assertSame(second, PalettedContainerPool.UNSHARED.intern(registry, second));
    var edited = withValue(second, 100, stone, 16);
    assertSame(edited, pool.intern(registry, edited));
    assertEquals(0, first.value(100));
  }

  @Test
  void pooledStorageIsIndependentOfCallerOwnedArrays() {
    int[] ids = {stone, dirt};
    int[] indices = new int[4096];
    var container = pool.intern(registry, PalettedContainer.withPalette(BLOCK_STATES, 4, ids, indices));
    ids[0] = dirt;
    indices[0] = 1;
    container.paletteIds()[0] = dirt;
    container.values()[0] = dirt;
    assertEquals(stone, container.value(0));
    assertSame(container, pool.intern(registry, stoneColumn().sections().get(0).blockStates()));
  }

  @Test
  void matchingHashesDoNotMergeDifferentWireIds() {
    var first = PalettedContainer.withPalette(BLOCK_STATES, 4, new int[]{1, 32}, new int[4096]);
    var second = PalettedContainer.withPalette(BLOCK_STATES, 4, new int[]{2, 1}, new int[4096]);
    assertEquals(first.hashCode(), second.hashCode());
    assertNotEquals(first, second);
    assertSame(first, pool.intern(registry, first));
    assertSame(second, pool.intern(registry, second));
  }

  @Test
  void fullAndPartialUpdatesShareOnlyTheBaseStorage() {
    var first = World.create(pool);
    var second = World.create(pool);
    var pos = new BlockPosition(1, 2, 3);
    first.stageChunkUpdate(0, 0, registry, stoneColumn(), true).run();
    var base = first.chunkStorageSnapshot().containers.getFirst();
    second.stageChunkUpdate(0, 0, registry, ChunkColumn.EMPTY, true).run();
    var confirm = second.stageChunkUpdate(0, 0, registry, stoneColumn(), false);
    assertTrue(second.chunkStorageSnapshot().containers.isEmpty());
    assertTrue(second.stateAt(pos).isAir());
    confirm.run();
    assertSame(base, second.chunkStorageSnapshot().containers.getFirst());
    assertNotSame(first.sectionAt(0, 0, 0), second.sectionAt(0, 0, 0));
    assertTrue(first.predictBlockState(pos, Blocks.AIR.defaultBlockState(), 1));
    first.stageBlockUpdates(List.of(new BlockUpdate(pos, dirt))).run();
    assertTrue(first.stateAt(pos).isAir());
    assertEquals(dirt, first.confirmedBlockStateIdAt(1, 2, 3));
    assertEquals(stone, second.confirmedBlockStateIdAt(1, 2, 3));
    assertFalse(second.hasPrediction(1, 2, 3));
    first.acknowledgeBlockPredictions(first.epoch(), 1);
    assertEquals(Material.DIRT, first.stateAt(pos).material());
    assertSame(base, first.chunkStorageSnapshot().containers.getFirst());
    first.unloadChunk(0, 0);
    assertEquals(Material.STONE, second.stateAt(pos).material());
    assertSame(base, second.chunkStorageSnapshot().containers.getFirst());
    assertEquals(stone, base.value(1, 2, 3));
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

  private ChunkColumn stoneColumn() {
    var blocks = PalettedContainer.withPalette(BLOCK_STATES, 4, new int[]{stone, dirt}, new int[4096]);
    return new ChunkColumn(List.of(new ChunkSection(4096, blocks, null)));
  }
}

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
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.share.ChunkColumnData;
import io.netty.channel.DefaultEventLoop;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;

final class WorldEventLoopTest {
  private final DefaultEventLoop loop = new DefaultEventLoop();
  private final World.Client world = World.create();

  @AfterEach
  void shutdown() throws InterruptedException {
    loop.shutdownGracefully(0, 5, SECONDS).sync();
  }

  @Test
  void queuesOutsideWorkAndRunsNestedOperationsInPacketOrder() throws Exception {
    world.bindToEventLoop(loop);
    var steps = new ArrayList<String>();
    var done = new CompletableFuture<List<String>>();
    world.runOnEventLoop(() -> {
      steps.add("packet");
      world.runOnEventLoop(() -> steps.add("nested"));
      steps.add("after");
    });
    world.runOnEventLoop(() -> {
      if (loop.inEventLoop()) {
        done.complete(List.copyOf(steps));
      } else {
        done.completeExceptionally(new AssertionError("Wrong thread"));
      }
    });
    assertEquals(List.of("packet", "nested", "after"), done.get(5, SECONDS));
    assertThrows(IllegalStateException.class, () -> world.bindToEventLoop(loop));
  }

  @Test
  void defersReadsAndWritesIncludingFeedbackToTheOwner() throws Exception {
    var registry = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
    var stone = registry.defaultStateId(Material.STONE);
    var pos = new BlockPosition(-3, 64, 5);
    world.bindToEventLoop(loop);
    var confirm = loop.submit(() -> world.stageChunkUpdate(-1, 0, registry, ChunkColumnData.EMPTY, true)).get(5, SECONDS);
    assertThrows(IllegalStateException.class, confirm::run);
    assertThrows(IllegalStateException.class, () -> world.stateAt(pos));
    assertThrows(IllegalStateException.class, () -> world.sectionAt(-1, 4, 0));
    assertThrows(IllegalStateException.class, () -> world.predictBlockState(pos, registry.stateById(stone), 1));
    assertThrows(IllegalStateException.class, world::resetWorldState);
    world.runOnEventLoop(confirm);
    var changes = loop.submit(() -> world.stageBlockUpdates(List.of(new BlockUpdate(pos, stone)))).get(5, SECONDS);
    assertThrows(IllegalStateException.class, changes::run);
    world.runOnEventLoop(changes);
    assertSame(registry.stateById(stone), loop.submit(() -> world.stateAt(pos)).get(5, SECONDS));
    loop.submit(() -> {
      assertTrue(world.predictBlockState(pos, Blocks.AIR.defaultBlockState(), 1));
      assertTrue(world.stateAt(pos).isAir());
      world.acknowledgeBlockPredictions(world.epoch(), 1);
      assertSame(registry.stateById(stone), world.stateAt(pos));
    }).get(5, SECONDS);
  }

  @Test
  void dropsQueuedWorkFromAnEarlierWorld() throws Exception {
    world.bindToEventLoop(loop);
    long epoch = world.epoch();
    var stale = new AtomicBoolean();
    var current = new AtomicBoolean();
    world.runOnEventLoop(world::resetWorldState);
    world.runOnEventLoopIfEpochMatches(epoch, () -> stale.set(true));
    loop.submit(() -> world.runOnEventLoopIfEpochMatches(world.epoch(), () -> current.set(true))).get(5, SECONDS);
    assertFalse(stale.get());
    assertTrue(current.get());
  }
}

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

package de.jpx3.intave.module.tracker.block;

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.share.ChunkColumnData;
import de.jpx3.intave.world.World;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static de.jpx3.intave.world.ClientChunkState.*;
import static org.junit.jupiter.api.Assertions.*;

final class ClientChunkTrackerTest {
  @Test
  void exposesChunkOnlyAfterFeedback() {
    var world = World.create();

    Runnable confirmation = world.stageChunkUpdate(-4, 7, Blocks.forProtocol(Blocks.LATEST_PROTOCOL), ChunkColumnData.EMPTY, true);

    assertEquals(PENDING, world.chunkLoadState(-4, 7));
    assertFalse(world.isChunkLoaded(-4, 7));
    assertEquals(Collections.emptySet(), world.loadedChunkKeys());

    confirmation.run();

    long chunkKey = World.chunkKey(-4, 7);
    assertEquals(LOADED, world.chunkLoadState(-4, 7));
    assertTrue(world.isChunkLoaded(-4, 7));
    assertEquals(Collections.singleton(chunkKey), world.loadedChunkKeys());
    assertEquals(-4, (int) chunkKey);
    assertEquals(7, (int) (chunkKey >> 32));
  }

  @Test
  void ignoresConfirmationAfterUnload() {
    var world = World.create();
    Runnable confirmation = world.stageChunkUpdate(2, 3, Blocks.forProtocol(Blocks.LATEST_PROTOCOL), ChunkColumnData.EMPTY, true);

    world.unloadChunk(2, 3);
    confirmation.run();

    assertEquals(UNLOADED, world.chunkLoadState(2, 3));
    assertFalse(world.isChunkLoaded(2, 3));
  }

  @Test
  void ignoresSupersededConfirmation() {
    var world = World.create();
    Runnable oldConfirmation = world.stageChunkUpdate(2, 3, Blocks.forProtocol(Blocks.LATEST_PROTOCOL), ChunkColumnData.EMPTY, true);
    Runnable currentConfirmation = world.stageChunkUpdate(2, 3, Blocks.forProtocol(Blocks.LATEST_PROTOCOL), ChunkColumnData.EMPTY, true);

    oldConfirmation.run();
    assertEquals(PENDING, world.chunkLoadState(2, 3));

    currentConfirmation.run();
    assertEquals(LOADED, world.chunkLoadState(2, 3));
  }

  @Test
  void clearingChunksInvalidatesPendingConfirmations() {
    var world = World.create();
    Runnable confirmation = world.stageChunkUpdate(2, 3, Blocks.forProtocol(Blocks.LATEST_PROTOCOL), ChunkColumnData.EMPTY, true);

    world.resetWorldState();
    confirmation.run();

    assertEquals(UNLOADED, world.chunkLoadState(2, 3));
    assertEquals(Collections.emptySet(), world.loadedChunkKeys());
  }
}

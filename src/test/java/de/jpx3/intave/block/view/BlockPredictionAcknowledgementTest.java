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

import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.share.ChunkColumnData;
import de.jpx3.intave.world.World;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** ClientLevel / BlockStatePredictionHandler transitions verified in 1.21.11 and 26.1.2 through 26.3. */
class BlockPredictionAcknowledgementTest {
  private final World.Client world = World.create();
  private final BlockRegistry registry = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
  private final long epoch = world.epoch();

  @BeforeEach
  void setup() {
    world.stageChunkUpdate(0, 0, registry, ChunkColumnData.EMPTY, true).run();
  }

  @Test
  void acknowledgementRestoresTheOriginalStateAfterRepeatedPrediction() {
    predict(0, Material.AIR, Material.STONE, 10);
    predict(0, Material.STONE, Material.DIRT, 11);

    world.acknowledgeBlockPredictions(epoch, 10);
    assertTrue(world.hasPredictionAt(0, 64, 0, true));
    assertEquals(Material.DIRT, world.stateAt(0, 64, 0).material());

    world.acknowledgeBlockPredictions(epoch, 11);
    assertFalse(world.hasPredictionAt(0, 64, 0, true));
    assertEquals(Material.AIR, world.stateAt(0, 64, 0).material());
  }

  @Test
  void cumulativeAcknowledgementOnlyFinishesPredictionsUpToItsSequence() {
    predict(0, Material.AIR, Material.STONE, 10);
    predict(1, Material.AIR, Material.DIRT, 12);
    world.acknowledgeBlockPredictions(epoch, 11);
    assertFalse(world.hasPredictionAt(0, 64, 0, true));
    assertEquals(Material.AIR, world.stateAt(0, 64, 0).material());
    assertTrue(world.hasPredictionAt(1, 64, 0, true));
    assertEquals(Material.DIRT, world.stateAt(1, 64, 0).material());
  }

  @Test
  void serverUpdateWaitsForTheOriginalAcknowledgementDespiteNewerPlacements() {
    predict(0, Material.AIR, Material.STONE, 10);
    predict(1, Material.AIR, Material.DIRT, 12);
    update(Material.GRANITE);
    assertEquals(Material.STONE, world.stateAt(0, 64, 0).material());

    world.acknowledgeBlockPredictions(epoch, 10);
    assertFalse(world.hasPredictionAt(0, 64, 0, true));
    assertFalse(world.hasPredictionAt(0, 64, 0, false));
    assertEquals(Material.GRANITE, world.stateAt(0, 64, 0).material());
    assertTrue(world.hasPredictionAt(1, 64, 0, true));
  }

  @Test
  void repeatedPredictionRetainsThePendingInvalidation() {
    predict(0, Material.AIR, Material.STONE, 10);
    update(Material.GRANITE);
    predict(0, Material.STONE, Material.DIRT, 11);

    world.acknowledgeBlockPredictions(epoch, 10);
    assertEquals(Material.DIRT, world.stateAt(0, 64, 0).material());
    world.acknowledgeBlockPredictions(epoch, 11);
    assertFalse(world.hasPredictionAt(0, 64, 0, false));
    assertEquals(Material.GRANITE, world.stateAt(0, 64, 0).material());
  }

  @Test
  void serverUpdateAfterAcknowledgementIsNotRetainedAsAPrediction() {
    predict(0, Material.AIR, Material.STONE, 10);
    world.acknowledgeBlockPredictions(epoch, 10);
    assertEquals(0, world.pendingPredictionCount());
    update(Material.DIRT);
    world.acknowledgeBlockPredictions(epoch, 10);
    assertEquals(Material.DIRT, world.stateAt(0, 64, 0).material());
    assertFalse(world.hasPredictionAt(0, 64, 0, true));
  }

  @Test
  void acknowledgementReleasesPredictions() {
    predict(0, Material.AIR, Material.STONE, 10);
    world.acknowledgeBlockPredictions(epoch, 10);
    assertEquals(0, world.pendingPredictionCount());
    assertFalse(world.hasPredictionAt(0, 64, 0, false));
  }

  @Test
  void undoingPredictionPreventsLaterAcknowledgementsFromReplacingTheBlock() {
    predict(0, Material.AIR, Material.STONE, 10);
    world.discardPredictionAt(0, 64, 0);
    update(Material.DIRT);
    world.acknowledgeBlockPredictions(epoch, 10);
    assertEquals(Material.DIRT, world.stateAt(0, 64, 0).material());
    assertFalse(world.hasPredictionAt(0, 64, 0, true));
  }

  @Test
  void clearingTheWorldPreventsLateAcknowledgementsFromRestoringOldBlocks() {
    predict(0, Material.AIR, Material.STONE, 10);
    world.resetWorldState();
    world.stageChunkUpdate(0, 0, registry, ChunkColumnData.EMPTY, true).run();
    assertFalse(world.hasPredictionAt(0, 64, 0, true));
    update(Material.DIRT);
    world.acknowledgeBlockPredictions(epoch, 10);
    assertEquals(Material.DIRT, world.stateAt(0, 64, 0).material());
  }

  private void predict(int x, Material previous, Material predicted, int sequence) {
    assertEquals(previous, world.stateAt(x, 64, 0).material());
    world.predictBlockState(x, 64, 0, registry.get(predicted).defaultBlockState(), sequence);
  }

  private void update(Material material) {
    world.stageBlockUpdates(java.util.List.of(new BlockUpdate(new BlockPosition(0, 64, 0), registry.defaultStateId(material)))).run();
  }
}

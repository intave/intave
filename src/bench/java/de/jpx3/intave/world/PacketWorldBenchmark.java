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
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.share.ChunkColumnData;
import de.jpx3.intave.share.PalettedContainer;
import de.jpx3.intave.share.PalettedContainerType;
import de.jpx3.intave.share.ChunkSectionData;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.openjdk.jmh.annotations.*;

import java.util.List;
import java.util.concurrent.TimeUnit;

@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(2)
public class PacketWorldBenchmark {
  private World.Client world;
  private BlockView blocks;
  private final BlockPosition position = new BlockPosition(-1, -60, 2);
  private BlockRegistry registry;
  private ChunkColumnData column;
  private List<BlockUpdate> clear;
  private List<BlockUpdate> restore;
  private int cursor;

  @Setup
  public void setUp() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    world = user.world();
    blocks = user.blocks();
    registry = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
    int stone = registry.defaultStateId(Material.STONE);
    int dirt = registry.defaultStateId(Material.DIRT);
    int[] indices = new int[4096];
    for (int i = 0; i < indices.length; i++) {
      indices[i] = i & 1;
    }
    var palette = PalettedContainer.indirect(PalettedContainerType.BLOCK_STATES, 4, new int[]{dirt, stone}, indices);
    column = new ChunkColumnData(List.of(new ChunkSectionData(4096, palette, null)));
    world.enterDimension("test", DimensionTypes.OVERWORLD, true);
    world.updateViewDistance(16);
    for (int x = -16; x < 16; x++) {
      world.stageChunkUpdate(x, 0, registry, column, true).run();
    }
    clear = List.of(new BlockUpdate(position, 0));
    restore = List.of(new BlockUpdate(position, stone));
  }

  @Benchmark
  public BlockState read() {
    int index = cursor++;
    return world.stateAt((index & 511) - 256, -64 + (index >> 9 & 15), index >> 13 & 15);
  }

  @Benchmark
  public BlockState localRead() {
    int index = cursor++ & 63;
    return blocks.stateAt(index & 7, -64, index >> 3);
  }

  @Benchmark
  public BlockShape localCollision() {
    int index = cursor++ & 63;
    return blocks.collisionShapeAt(index & 7, -64, index >> 3);
  }

  @Benchmark
  public void replaceColumn() {
    world.stageChunkUpdate(-1, 0, registry, column, true).run();
  }

  @Benchmark
  public void changeBlock() {
    world.stageBlockUpdates((cursor++ & 1) == 0 ? clear : restore).run();
  }

  @Benchmark
  public BlockState predictAndAcknowledge() {
    int sequence = ++cursor;
    world.predictBlockState(position, Blocks.AIR.defaultBlockState(), sequence);
    world.acknowledgeBlockPredictions(world.epoch(), sequence);
    return world.stateAt(position);
  }
}

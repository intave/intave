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
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.codec.StreamCodec;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.openjdk.jmh.annotations.*;

import java.util.ArrayList;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static de.jpx3.intave.world.PalettedContainerType.BIOMES;
import static de.jpx3.intave.world.PalettedContainerType.BLOCK_STATES;

@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(2)
public class PalettedContainerPoolBenchmark {
  private static final int PROTOCOL = 770;

  @Param({"false", "true"})
  public boolean shared;

  private World.Client world;
  private BlockRegistry registry;
  private StreamCodec<ByteBuf, ByteBuf, ChunkColumn> codec;
  private ByteBuf packet;
  private int cursor;

  @Setup
  public void setUp() {
    registry = Blocks.forProtocol(PROTOCOL);
    world = World.create(shared ? PalettedContainerPool.SHARED : PalettedContainerPool.UNSHARED);
    world.enterDimension("test", DimensionTypes.OVERWORLD, true);
    int count = world.heightBounds().sectionCount();
    codec = ChunkColumn.streamCodec(PROTOCOL, count, true);
    var sections = new ArrayList<ChunkSection>(count);
    var biomes = PalettedContainer.uniform(BIOMES, 0);
    int[] ids = IntStream.rangeClosed(1, 16).toArray();
    var random = new Random(42);
    for (int i = 0; i < count; i++) {
      if (i < count / 2) {
        int[] indices = random.ints(4096, 0, ids.length).toArray();
        var blocks = PalettedContainer.withPalette(BLOCK_STATES, 4, ids, indices);
        sections.add(new ChunkSection(4096, blocks, biomes));
      } else {
        sections.add(new ChunkSection(0, PalettedContainer.uniform(BLOCK_STATES, 0), biomes));
      }
    }
    packet = Unpooled.buffer();
    codec.encode(packet, new ChunkColumn(sections));
    decodeAndReplaceColumn();
  }

  @Benchmark
  public void decodeAndReplaceColumn() {
    packet.readerIndex(0);
    ChunkColumn data = codec.decode(packet);
    world.stageChunkUpdate(0, 0, registry, data, true).run();
  }

  @Benchmark
  public BlockState read() {
    int index = cursor++;
    return world.stateAt(index & 15, (index >> 8 & 15) - 64, index >> 4 & 15);
  }

  @TearDown
  public void release() {
    packet.release();
  }
}

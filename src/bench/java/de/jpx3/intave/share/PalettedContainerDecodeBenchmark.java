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

package de.jpx3.intave.share;

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.wire.chunk.ChunkPacketFixtures;
import de.jpx3.intave.world.PalettedContainer;
import de.jpx3.intave.world.PalettedContainerType;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.openjdk.jmh.annotations.*;

import java.util.concurrent.TimeUnit;

@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(3)
public class PalettedContainerDecodeBenchmark {
  @Param({"16", "17"})
  public int paletteSize;
  private static final int PROTOCOL = 774;
  private ByteBuf input;
  private StreamCodec<ByteBuf, ByteBuf, PalettedContainer> codec;

  @Setup
  public void setUp() {
    input = Unpooled.buffer();
    codec = PalettedContainer.streamCodec(PalettedContainerType.BLOCK_STATES, PROTOCOL);
    if (paletteSize == 17) {
      ChunkPacketFixtures.palette(input, PROTOCOL, false);
    } else {
      input.writeByte(4).writeByte(16);
      for (int id = 0; id < 16; id++) input.writeByte(id);
      for (int word = 0; word < 256; word++) input.writeLong(0xfedcba9876543210L);
    }
  }

  @Benchmark
  public PalettedContainer decodeBlockStates() {
    input.readerIndex(0);
    return codec.decode(input);
  }

  @TearDown
  public void release() {
    input.release();
  }
}

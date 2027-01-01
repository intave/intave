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
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.DefaultEventLoopGroup;
import io.netty.channel.EventLoop;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import static de.jpx3.intave.world.PalettedContainerType.BLOCK_STATES;
import static de.jpx3.intave.world.DimensionTypes.OVERWORLD;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;

public final class PacketWorldStressTest {
  private static final int VIEW_DISTANCE = 5;
  private static final int RADIUS = VIEW_DISTANCE + 3;
  private static final int WIDTH = RADIUS * 2 + 1;
  private static final int BATCH_SIZE = 64;
  private static final int PROTOCOL = Blocks.LATEST_PROTOCOL;
  private static final BlockRegistry REGISTRY = Blocks.forProtocol(PROTOCOL);
  private static final StreamCodec<ByteBuf, ByteBuf, ChunkColumn> CODEC =
    ChunkColumn.streamCodec(PROTOCOL, OVERWORLD.sectionCount(), true);

  public static void main(String[] args) throws Exception {
    int clients = args.length > 0 ? Integer.parseInt(args[0]) : 128;
    int moves = args.length > 1 ? Integer.parseInt(args[1]) : 128;
    int threads = args.length > 2 ? Integer.parseInt(args[2]) : Math.min(8, clients);
    if (args.length > 3 || clients < 1 || moves < 1 || threads < 1 || threads > clients) {
      throw new IllegalArgumentException("Expected positive [clients] [moves] [event loops <= clients]");
    }

    // Cycle through two full windows so an outgoing column can be collected before reuse.
    var columns = IntStream.range(0, 2 * WIDTH * WIDTH).mapToObj(Column::generate).toList();
    var loops = new DefaultEventLoopGroup(threads);
    var runs = new ArrayList<Future<List<ChunkStorageSnapshot>>>();
    System.out.printf("Protocol %d, %d clients, %d moves, %d event loops, %dx%d chunks per client%n",
      PROTOCOL, clients, moves, threads, WIDTH, WIDTH);
    try {
      long start = System.nanoTime();
      for (int i = 0; i < threads; i++) {
        EventLoop loop = loops.next();
        int first = i;
        runs.add(loop.submit(() -> {
          var players = new ArrayList<Client>();
          for (int id = first; id < clients; id += threads) {
            players.add(new Client(loop, id));
          }
          for (int x = -RADIUS; x <= RADIUS + moves; x++) {
            for (Client player : players) {
              try {
                player.loadStrip(x, columns);
              } catch (AssertionError | RuntimeException failure) {
                throw new AssertionError("Client " + player.id + " loading chunk X " + x, failure);
              }
            }
          }
          return players.stream().map(Client::finish).toList();
        }));
      }
      var snapshots = new ArrayList<ChunkStorageSnapshot>();
      for (var run : runs) {
        snapshots.addAll(run.get());
      }
      double seconds = (System.nanoTime() - start) / 1e9;
      assertEquals(clients, snapshots.size());
      var bases = Collections.newSetFromMap(new IdentityHashMap<PalettedContainer, Boolean>());
      long layerBytes = 0;
      long unsharedBytes = 0;
      for (var snapshot : snapshots) {
        layerBytes += snapshot.layerBytes;
        for (var container : snapshot.containers) {
          bases.add(container);
          unsharedBytes += container.byteSize();
        }
      }
      assertEquals(new HashSet<>(bases).size(), bases.size(), "Equal palettes must share one instance");
      long sharedBytes = bases.stream().mapToLong(PalettedContainer::byteSize).sum();
      long loads = clients * (WIDTH + (long) moves) * WIDTH;
      System.out.printf(Locale.ROOT, "Passed %,d column loads, %,d block updates and %,d stale batches in %.2f s (%,.0f columns/s)%n",
        loads, loads * BATCH_SIZE, (long) clients * moves * WIDTH, seconds, loads / seconds);
      System.out.printf(Locale.ROOT, "Before reset, %.1f MiB of palette data (%.1f MiB without sharing) and %.1f MiB of edited layers%n",
        sharedBytes / 1048576.0, unsharedBytes / 1048576.0, layerBytes / 1048576.0);
    } finally {
      loops.shutdownGracefully(0, 5, SECONDS).sync();
    }
  }

  // All recipients edit the same layer independently. Keep its source IDs from before encoding.
  private record Column(byte[] packet, int y, int[] original) {
    static Column generate(int seed) {
      var random = new Random(seed);
      int[] palette = IntStream.rangeClosed(1, 16).toArray();
      var biomes = PalettedContainer.uniform(PalettedContainerType.biomesForProtocol(PROTOCOL), 0);
      var sections = new ArrayList<ChunkSection>();
      int[] ids = new int[OVERWORLD.sectionCount() * 4096];
      for (int section = 0; section < OVERWORLD.sectionCount(); section++) {
        PalettedContainer blocks;
        if (section < 8) {
          int[] indices = random.ints(4096, 0, palette.length).toArray();
          for (int i = 0; i < indices.length; i++) {
            ids[section * 4096 + i] = palette[indices[i]];
          }
          blocks = PalettedContainer.withPalette(BLOCK_STATES, 4, palette, indices);
        } else if (section == 8) {
          int[] states = random.ints(4096, 1, 1024).toArray();
          System.arraycopy(states, 0, ids, section * 4096, states.length);
          blocks = PalettedContainer.withoutPalette(BLOCK_STATES, 16, states);
        } else {
          blocks = PalettedContainer.uniform(BLOCK_STATES, 0);
        }
        sections.add(new ChunkSection(section <= 8 ? 4096 : 0, 0, blocks, biomes, null, null));
      }
      ByteBuf output = Unpooled.buffer();
      try {
        CODEC.encode(output, new ChunkColumn(sections));
        byte[] packet = new byte[output.readableBytes()];
        output.readBytes(packet);
        int height = seed % (OVERWORLD.sectionCount() * 16);
        int[] original = Arrays.copyOfRange(ids, height * 256, (height + 1) * 256);
        return new Column(packet, OVERWORLD.minimum + height, original);
      } finally {
        output.release();
      }
    }

    ChunkColumn decode() {
      ByteBuf input = Unpooled.wrappedBuffer(packet);
      try {
        var data = CODEC.decode(input);
        assertFalse(input.isReadable());
        return data;
      } finally {
        input.release();
      }
    }
  }

  private record Layer(int chunkX, int y, int chunkZ, int[] expected) {
    BlockPosition position(int index) {
      return new BlockPosition(chunkX * 16 + (index & 15), y, chunkZ * 16 + (index >> 4));
    }

    void verify(World.Client world) {
      var view = world.sectionViewAt(chunkX, y >> 4, chunkZ);
      for (int i = 0; i < expected.length; i++) {
        int x = chunkX * 16 + (i & 15);
        int z = chunkZ * 16 + (i >> 4);
        var state = REGISTRY.stateById(expected[i]);
        int confirmed = world.confirmedBlockStateIdAt(x, y, z);
        var known = world.knownStateAt(x, y, z);
        var visible = view.stateAt(x & 15, y & 15, z & 15);
        if (confirmed != expected[i] || known != state || visible != state) {
          fail("Mismatch at " + position(i) + ", expected ID " + expected[i] + ", confirmed " + confirmed
            + ", expected state " + state + ", world " + known + ", section " + visible);
        }
      }
    }
  }

  private static final class Client {
    private final World.Client world = World.create();
    private final ArrayDeque<Layer> loaded = new ArrayDeque<>();
    private final int id;
    private final Random random;
    private int sequence;

    Client(EventLoop loop, int id) {
      this.id = id;
      random = new Random(id);
      world.bindToEventLoop(loop);
      world.enterDimension("stress", OVERWORLD, true);
      world.updateViewDistance(VIEW_DISTANCE);
    }

    void loadStrip(int x, List<Column> columns) {
      var stale = new ArrayList<World.Changes>();
      if (x > RADIUS) {
        for (int z = -RADIUS; z <= RADIUS; z++) {
          Layer outgoing = loaded.removeFirst();
          outgoing.verify(world);
          var pos = outgoing.position(0);
          assertTrue(world.predictBlockState(pos, Blocks.AIR.defaultBlockState(), -1));
          stale.add(world.stageBlockUpdates(List.of(new BlockUpdate(pos, 1))));
          if ((z & 1) == 0) {
            world.unloadChunk(outgoing.chunkX, z);
          }
        }
        // The other half must be evicted by slot reuse as the view slides.
        world.updateViewCenter(x - RADIUS, 0);
      }

      var incoming = new ArrayList<Layer>();
      var confirmations = new ArrayList<Runnable>();
      for (int z = -RADIUS; z <= RADIUS; z++) {
        var column = columns.get(Math.floorMod(x * WIDTH + z, columns.size()));
        confirmations.add(world.stageChunkUpdate(x, z, REGISTRY, column.decode(), true));
        assertEquals(ClientChunkState.PENDING, world.chunkLoadState(x, z));
        incoming.add(new Layer(x, column.y, z, column.original.clone()));
      }
      confirmations.forEach(Runnable::run);
      assertEquals(0, world.pendingPredictionCount());
      long revision = world.terrainRevision();
      stale.forEach(Runnable::run);
      assertEquals(revision, world.terrainRevision());

      applyBatches(incoming);
      loaded.addAll(incoming);
    }

    private void applyBatches(List<Layer> incoming) {
      var confirmations = new ArrayList<World.Changes>();
      var predicted = REGISTRY.get(Material.GOLD_BLOCK).defaultBlockState();
      for (Layer layer : incoming) {
        layer.verify(world);
        var updates = new ArrayList<BlockUpdate>(BATCH_SIZE);
        var first = layer.position(0);
        assertTrue(world.predictBlockState(first, predicted, ++sequence));
        for (int i = 0; i < BATCH_SIZE; i++) {
          int index = i == 0 ? 0 : random.nextInt(256);
          int stateId = random.nextInt(1024);
          updates.add(new BlockUpdate(layer.position(index), stateId));
          layer.expected[index] = stateId;
        }
        confirmations.add(world.stageBlockUpdates(updates));
        assertEquals(-1, world.confirmedBlockStateIdAt(first.getX(), first.getY(), first.getZ()));
        assertSame(predicted, world.stateAt(first));
      }
      confirmations.forEach(Runnable::run);
      assertEquals(WIDTH, world.pendingPredictionCount());
      // Predictions were sent in ascending Z order. Acknowledge through Z = 0.
      world.acknowledgeBlockPredictions(world.epoch(), sequence - RADIUS);
      assertEquals(RADIUS, world.pendingPredictionCount());
      for (Layer layer : incoming) {
        var first = layer.position(0);
        assertEquals(layer.expected[0], world.confirmedBlockStateIdAt(first.getX(), first.getY(), first.getZ()));
        var visible = layer.chunkZ > 0 ? predicted : REGISTRY.stateById(layer.expected[0]);
        assertSame(visible, world.stateAt(first));
        assertSame(visible, world.sectionViewAt(layer.chunkX, layer.y >> 4, layer.chunkZ).stateAt(0, layer.y & 15, 0));
      }
      world.acknowledgeBlockPredictions(world.epoch(), sequence);
      assertEquals(0, world.pendingPredictionCount());
      for (Layer layer : incoming) {
        layer.verify(world);
      }
    }

    ChunkStorageSnapshot finish() {
      for (Layer layer : loaded) {
        layer.verify(world);
      }
      var snapshot = world.chunkStorageSnapshot();
      assertEquals(WIDTH * WIDTH, snapshot.columnCount);
      assertEquals(WIDTH * WIDTH * OVERWORLD.sectionCount(), snapshot.containers.size());
      world.resetWorldState();
      assertEquals(0, world.chunkStorageSnapshot().columnCount);
      assertEquals(0, world.pendingPredictionCount());
      return snapshot;
    }
  }
}

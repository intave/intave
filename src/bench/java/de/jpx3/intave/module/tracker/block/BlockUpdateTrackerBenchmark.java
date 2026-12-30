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

import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.feedback.PendingCountingFeedbackObserver;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.BlockUpdates;
import de.jpx3.intave.packet.contract.mutable.MutableMultiBlockChangePacket;
import de.jpx3.intave.packet.contract.mutable.MutableSingleBlockChangePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.share.ChunkColumnData;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.openjdk.jmh.annotations.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

@State(Scope.Benchmark)
@Threads(1)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(3)
public class BlockUpdateTrackerBenchmark {
  private static final int CLIENT_PROTOCOL = 774;
  private static final int BATCH_SIZE = 64;
  private final BlockUpdateTracker tracker = new BlockUpdateTracker();
  private final Packet[] singles = new Packet[128];
  private final Packet[] batches = new Packet[128];
  private final Packet[] graniteBatches = new Packet[128];
  private final Packet[] alternatingBatches = new Packet[128];
  private NativeFeedbackTestSupport feedback;
  private User user;
  private Packet nearby;
  private int cursor;

  @Setup
  public void setUp() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    feedback = new NativeFeedbackTestSupport();
    World world = FakeWorldFactory.createWorld(-64, 320);
    Player player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    user = UserFactory.createTestUserFor(player, CLIENT_PROTOCOL);
    UserRepository.manuallyRegisterUser(player, user);
    user.meta().movement().setVerifiedLastPosition(new Position(0, 64, 0), "benchmark");
    user.meta().connection().pendingBlockUpdates = new PendingCountingFeedbackObserver();
    BlockRegistry registry = Blocks.forProtocol(CLIENT_PROTOCOL);
    int stone = registry.defaultStateId(Material.STONE);
    int granite = registry.defaultStateId(Material.GRANITE);
    user.world().stageChunkUpdate(0, 0, registry, ChunkColumnData.EMPTY, true).run();
    nearby = single(1, 0, stone);
    for (int i = 0; i < batches.length; i++) {
      int x = 640 + (i % 32) * 16;
      int z = (i / 32) * 16;
      user.world().stageChunkUpdate(x >> 4, z >> 4, registry, ChunkColumnData.EMPTY, true).run();
      singles[i] = single(x, z, stone);
      batches[i] = batch(x, z, stone, stone);
      graniteBatches[i] = batch(x, z, granite, granite);
      alternatingBatches[i] = batch(x, z, stone, granite);
    }
  }

  private Packet batch(int x, int z, int firstState, int secondState) {
    List<BlockUpdate> updates = new ArrayList<>(BATCH_SIZE);
    for (int i = 0; i < BATCH_SIZE; i++) {
      updates.add(new BlockUpdate(new BlockPosition(x + i % 16, 64, z + i / 16), (i & 1) == 0 ? firstState : secondState));
    }
    MutableMultiBlockChangePacket packet = WirePackets.createPlayPacket(PacketType.Server.MULTI_BLOCK_CHANGE, CLIENT_PROTOCOL);
    packet.setBlockUpdates(updates);
    return packet;
  }

  private Packet single(int x, int z, int state) {
    MutableSingleBlockChangePacket packet = WirePackets.createPlayPacket(PacketType.Server.BLOCK_CHANGE, CLIENT_PROTOCOL);
    packet.setBlockUpdate(new BlockUpdate(new BlockPosition(x, 64, z), state));
    return packet;
  }

  private void sendAndAcknowledge(Packet packet) {
    PacketSendEvent event = new PacketSendEvent(user, packet);
    tracker.sentBlockUpdate(user, (BlockUpdates) packet, event);
    PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, event.sendAfter().get(0)));
  }

  @Benchmark
  public void distantSingle() {
    sendAndAcknowledge(singles[cursor++ & (singles.length - 1)]);
  }

  @Benchmark
  @OperationsPerInvocation(BATCH_SIZE)
  public void distantBatchPerBlock() {
    sendAndAcknowledge(batches[cursor++ & (batches.length - 1)]);
  }

  @Benchmark
  @OperationsPerInvocation(BATCH_SIZE)
  public void distantAlternatingBatchPerBlock() {
    sendAndAcknowledge(alternatingBatches[cursor++ & (alternatingBatches.length - 1)]);
  }

  @Benchmark
  @OperationsPerInvocation(2 * BATCH_SIZE)
  public void distantChangingBatchPerBlock() {
    int index = cursor++ & (batches.length - 1);
    sendAndAcknowledge(graniteBatches[index]);
    sendAndAcknowledge(batches[index]);
  }

  @Benchmark
  public void nearbySingleWithAcknowledgement() {
    sendAndAcknowledge(nearby);
  }

  @TearDown
  public void verifyApplied() throws Exception {
    try {
      int x = cursor == 0 ? 1 : 640;
      if (user.world().stateAt(x, 64, 0).material() != Material.STONE || user.meta().connection().pendingBlockUpdates.pending() != 0) {
        throw new AssertionError("Block updates must reach the client world and be acknowledged");
      }
    } finally {
      UserRepository.unregisterUser(user.player());
      feedback.close();
    }
  }
}

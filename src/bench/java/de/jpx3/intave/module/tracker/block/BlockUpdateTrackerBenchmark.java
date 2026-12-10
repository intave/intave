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

import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.cache.BlockCaches;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.shape.resolve.MockShapeResolverPipeline;
import de.jpx3.intave.block.state.BlockStates;
import de.jpx3.intave.block.variant.BlockVariant;
import de.jpx3.intave.block.variant.BlockVariantRegister;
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
import de.jpx3.intave.share.Position;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.openjdk.jmh.annotations.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
  private final Packet[] alternatingBatches = new Packet[128];
  private NativeFeedbackTestSupport feedback;
  private BlockCache cache;
  private User user;
  private Packet nearby;
  private int cursor;

  @Setup
  public void setUp() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    ByteBuf emptyVariant = Unpooled.wrappedBuffer(new byte[]{0});
    try {
      BlockVariant variant = BlockVariant.STREAM_CODEC.decode(emptyVariant);
      BlockVariantRegister.overrideVariants(Map.of(Material.STONE, Map.of(0, variant), Material.GRANITE, Map.of(0, variant)));
    } finally {
      emptyVariant.release();
    }
    World world = FakeWorldFactory.createWorld(-64, 320);
    Player player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    MockShapeResolverPipeline shapes = MockShapeResolverPipeline.createStoneDefault();
    shapes.setOutlineShape(Material.GRANITE, 0, BlockShapes.originCube());
    shapes.setCollisionShape(Material.GRANITE, 0, BlockShapes.originCube());
    cache = BlockCaches.cacheForPlayerWithResolver(player, shapes);
    user = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
      case "protocolVersion" -> CLIENT_PROTOCOL;
      case "blockCache" -> cache;
      default -> null;
    });
    UserRepository.manuallyRegisterUser(player, user);
    user.meta().movement().setVerifiedLastPosition(new Position(0, 64, 0), "benchmark");
    user.meta().connection().pendingBlockUpdates = new PendingCountingFeedbackObserver();
    int stone = BlockStates.translate(47, 16, CLIENT_PROTOCOL).id();
    int granite = BlockStates.translate(47, 17, CLIENT_PROTOCOL).id();
    nearby = single(1, 0, stone);
    for (int i = 0; i < batches.length; i++) {
      int x = 640 + (i % 32) * 16;
      int z = (i / 32) * 16;
      singles[i] = single(x, z, stone);
      batches[i] = batch(x, z, stone, stone);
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

  private PacketSendEvent send(Packet packet) {
    PacketSendEvent event = new PacketSendEvent(user, packet);
    tracker.sentBlockUpdate(user, (BlockUpdates) packet, event);
    return event;
  }

  @Benchmark
  public void distantSingle() {
    send(singles[cursor++ & (singles.length - 1)]);
  }

  @Benchmark
  @OperationsPerInvocation(BATCH_SIZE)
  public void distantBatchPerBlock() {
    send(batches[cursor++ & (batches.length - 1)]);
  }

  @Benchmark
  @OperationsPerInvocation(BATCH_SIZE)
  public void distantAlternatingBatchPerBlock() {
    send(alternatingBatches[cursor++ & (alternatingBatches.length - 1)]);
  }

  @Benchmark
  public void nearbySingleWithAcknowledgement() {
    PacketSendEvent sent = send(nearby);
    PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, sent.sendAfter().get(0)));
  }

  @TearDown
  public void verifyApplied() throws Exception {
    try {
      int x = cursor == 0 ? 1 : 640;
      if (cache.peekStateAt(x, 64, 0).type() != Material.STONE || user.meta().connection().pendingBlockUpdates.pending() != 0) {
        throw new AssertionError("Block updates must be applied and acknowledged");
      }
    } finally {
      UserRepository.unregisterUser(user.player());
      feedback.close();
    }
  }
}

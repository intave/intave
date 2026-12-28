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
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.feedback.PendingCountingFeedbackObserver;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.*;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.block.BlockBreakAckWirePacket;
import de.jpx3.intave.packet.wire.block.BlockChangedAckWirePacket;
import de.jpx3.intave.packet.wire.connection.JoinGameFixture;
import de.jpx3.intave.share.*;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.world.DimensionTypes;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.*;

import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.packet.wire.chunk.ChunkPacketFixtures.varInt;
import static org.junit.jupiter.api.Assertions.*;

final class BlockUpdateTrackerTest {
  private NativeFeedbackTestSupport feedback;
  private final List<Player> players = new ArrayList<>();
  private final List<String> warnings = new ArrayList<>();

  @BeforeEach
  void setUp() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    feedback.linker.linkSubscriptionsIn(new BlockUpdateTracker(warnings::add));
  }

  @AfterEach
  void tearDown() throws Exception {
    players.forEach(UserRepository::unregisterUser);
    feedback.close();
  }

  @Test
  void issue326StopsAtTheClientHeightAndWarnsOncePerProtocol() {
    for (int protocol : new int[]{758, 763}) {
      Harness h = client(protocol);
      var connection = h.user.meta().connection();
      connection.clientWorldHeight = DimensionTypes.bounds(JoinGameFixture.dimension(-128));
      int previous = warnings.size();
      for (int extra : new int[]{0, 2, 4, 8, 24}) {
        MutableMapChunkPacket packet = paddedColumn(protocol, 24, extra);
        h.send(MAP_CHUNK, packet, false);
        assertEquals(24, packet.chunkData().sections().size());
        assertEquals(15, packet.chunkData(0).sections().getLast().absoluteSectionY(connection.clientWorldHeight));
        assertFalse(packet.couldHaveBeenMutated());
        assertEquals(previous + (extra == 0 ? 0 : 1), warnings.size());
        h.acknowledge();
      }
      String warning = warnings.getLast();
      assertTrue(warning.contains("2 trailing byte"));
      assertTrue(warning.contains("24 sections"));
      assertTrue(warning.contains("MAP_CHUNK (1, -1"));
      assertTrue(warning.contains("protocol=" + protocol));

      connection.clientWorldHeight = DimensionTypes.LEGACY;
      MutableMapChunkPacket shorter = paddedColumn(protocol, 16, 8);
      h.send(MAP_CHUNK, shorter, false);
      assertEquals(16, shorter.chunkData().sections().size());
      h.acknowledge();
    }
  }

  private static MutableMapChunkPacket paddedColumn(int protocol, int sections, int extra) {
    return roundTrip(CLIENTBOUND, MAP_CHUNK, protocol, output -> {
      output.writeInt(1).writeInt(-1).writeInt(0x0a000000); // empty named heightmap
      varInt(output, sections * 8 + extra);
      output.writeZero(sections * 8 + extra);
      output.writeByte(0); // block entities
      if (protocol < 763) {
        output.writeBoolean(true);
      }
      output.writeZero(6); // light masks and update counts
    });
  }

  @Test
  void trackedHeightTakesPrecedenceOverAnEarlierStandaloneRead() {
    Harness h = client(763);
    h.user.meta().connection().clientWorldHeight = DimensionTypes.LEGACY;
    MutableMapChunkPacket packet = paddedColumn(763, 16, 8);
    assertEquals(17, packet.chunkData().sections().size());
    h.send(MAP_CHUNK, packet, false);
    assertEquals(16, packet.chunkData().sections().size());
    assertTrue(warnings.getFirst().contains("8 trailing bytes"));
    h.acknowledge();
  }

  @Test
  void nearbyChangesWaitForFeedbackAndCaptureTheSentPositionAcrossVersions() {
    for (int protocol : new int[]{47, 107, 340, 393, 498, 754, 758, 759, 764, 777}) {
      Harness h = client(protocol);
      var packet = h.single(1, Material.GRANITE);
      h.send(BLOCK_CHANGE, packet, false);
      assertTrue(h.calls.isEmpty());
      assertEquals(1, h.user.meta().connection().pendingBlockUpdates.pending());
      packet.setBlockUpdate(h.update(20, Material.STONE));
      h.acknowledge();
      assertEquals(List.of("unlockOverride", "invalidateOverride", "invalidateCacheAround"), h.mutations());
      assertEquals(List.of(1, 64, 0), h.call("invalidateOverride"));
      assertEquals(0, h.user.meta().connection().pendingBlockUpdates.pending());
    }
  }

  @Test
  void unknownStateIdsOnlyInvalidateThePosition() {
    Harness h = client(47);
    var packet = h.single(20, Material.STONE);
    packet.setBlockUpdate(new BlockUpdate(new BlockPosition(20, 64, 0), 4095));
    h.send(BLOCK_CHANGE, packet, false);
    assertEquals(List.of(20, 64, 0), h.call("invalidateOverride"));
    assertEquals(0, h.count("override"));
    assertTrue(h.pending.isEmpty());
  }

  @Test
  void distantChangesApplyImmediatelyButAMixedBatchWaitsTogether() {
    for (int protocol : new int[]{47, 754, 777}) {
      Harness h = client(protocol);
      h.send(BLOCK_CHANGE, h.single(8, Material.STONE), false);
      assertTrue(h.pending.isEmpty());
      assertEquals(1, h.count("invalidateOverride"));
      h.calls.clear();
      MutableMultiBlockChangePacket packet = WirePackets.createPlayPacket(MULTI_BLOCK_CHANGE, protocol);
      packet.setBlockUpdates(List.of(h.update(1, Material.STONE), h.update(12, Material.GRANITE)));
      h.send(MULTI_BLOCK_CHANGE, packet, false);
      assertTrue(h.calls.isEmpty());
      packet.setBlockUpdates(List.of(h.update(4, Material.STONE)));
      h.acknowledge();
      assertEquals(2, h.count("invalidateOverride"));
      assertEquals(0, h.user.meta().connection().pendingBlockUpdates.pending());
    }
  }

  @Test
  void batchesInvalidateRepeatedPositionsInPacketOrder() {
    Harness h = client(777);
    MutableMultiBlockChangePacket packet = WirePackets.createPlayPacket(MULTI_BLOCK_CHANGE, 777);
    packet.setBlockUpdates(List.of(h.update(32, Material.STONE), h.update(33, Material.STONE),
      h.update(32, Material.GRANITE), h.update(34, Material.GRANITE), h.update(35, Material.STONE)));
    h.send(MULTI_BLOCK_CHANGE, packet, false);
    var applied = h.calls.stream().filter(call -> call.name.equals("invalidateOverride")).toList();
    assertEquals(List.of(32, 33, 32, 34, 35), applied.stream().map(call -> call.args.get(0)).toList());
    assertEquals(0, h.count("override"));
    assertTrue(h.pending.isEmpty());
  }

  @Test
  void batchesInvalidateAllPositionsRegardlessOfServerMaterials() {
    Harness h = client(774);
    MutableMultiBlockChangePacket packet = WirePackets.createPlayPacket(MULTI_BLOCK_CHANGE, 774);
    packet.setBlockUpdates(List.of(h.update(32, Material.STONE), h.update(33, Material.CACTUS_FLOWER),
      h.update(34, Material.CACTUS_FLOWER), h.update(35, Material.GRANITE)));
    h.send(MULTI_BLOCK_CHANGE, packet, false);
    var applied = h.calls.stream().filter(call -> call.name.equals("invalidateOverride")).toList();
    assertEquals(List.of(32, 33, 34, 35), applied.stream().map(call -> call.args.get(0)).toList());
    assertEquals(0, h.count("override"));
  }

  @Test
  void olderDigAcknowledgementsStillInvalidateCachedBlocks() {
    for (int protocol : new int[]{498, 578, 754, 758}) {
      Harness h = client(protocol);
      h.send(BLOCK_BREAK_ACK, new BlockBreakAckWirePacket(h.update(1, Material.STONE), PlayerDigAction.STOP_DESTROY_BLOCK, false), false);
      assertTrue(h.calls.isEmpty());
      h.acknowledge();
      assertEquals(1, h.count("invalidateOverride"));
    }
  }

  @Test
  void speculationAndSequenceAcknowledgementsKeepTheirOrdering() {
    for (int protocol : new int[]{758, 759, 760, 777}) {
      Harness h = client(protocol);
      h.speculative = true;
      h.send(BLOCK_CHANGE, h.single(1, Material.STONE), false);
      h.acknowledge();
      assertEquals(protocol >= 760 ? 1 : 0, h.count("deferInvalidationUntilAck"));
      assertEquals(protocol >= 760 ? 0 : 1, h.count("invalidateOverride"));
      if (protocol < 759) continue;
      var ack = new BlockChangedAckWirePacket(12);
      h.send(BLOCK_CHANGED_ACK, ack, false);
      ack.setSequenceNumber(90);
      assertEquals(0, h.count("moveClientSpeculationsToOverride"));
      h.acknowledge();
      assertEquals(12, h.call("moveClientSpeculationsToOverride").get(1));
    }
  }

  @Test
  void chunkConfirmationsUseCapturedCoordinatesAndCannotResurrectUnloadedChunks() {
    for (int protocol : new int[]{107, 758, 777}) {
      Harness h = client(protocol);
      var connection = h.user.meta().connection();
      var chunk = h.chunk(1, -1);
      h.send(MAP_CHUNK, chunk, false);
      assertFalse(connection.hasClientChunk(1, -1));
      assertEquals(0, h.count("invalidateOverridesInBounds"));
      chunk.setChunkCoordinates(0, 8, 8);
      h.acknowledge();
      assertTrue(connection.hasClientChunk(1, -1));
      assertEquals(List.of(16, 32, -16, 0), h.call("invalidateOverridesInBounds"));
      h.send(MAP_CHUNK, h.chunk(2, 0), false);
      MutableUnloadChunkPacket unload = WirePackets.createPlayPacket(UNLOAD_CHUNK, protocol);
      unload.setChunkCoordinates(0, 2, 0);
      h.send(UNLOAD_CHUNK, unload, false);
      h.acknowledge();
      assertFalse(connection.hasClientChunk(2, 0));
    }
  }

  @Test
  void bulkChunksConfirmTogetherAndEmptyBulkDoesNothing() {
    Harness h = client(47);
    MutableMapChunkBulkPacket packet = WirePackets.createPlayPacket(MAP_CHUNK_BULK, 47);
    h.send(MAP_CHUNK_BULK, packet, false);
    assertTrue(h.pending.isEmpty());
    var empty = new ChunkData(List.of(), new int[256]);
    packet.setChunks(false, List.of(new ChunkBulkData(0, 0, 0, empty), new ChunkBulkData(10, 10, 0, empty)));
    h.send(MAP_CHUNK_BULK, packet, false);
    assertEquals(1, h.pending.size());
    packet.setChunks(false, List.of());
    h.acknowledge();
    assertTrue(h.user.meta().connection().hasClientChunk(0, 0));
    assertTrue(h.user.meta().connection().hasClientChunk(10, 10));
    assertEquals(2, h.count("invalidateOverridesInBounds"));
  }

  @Test
  void distantAndOverflowChunksRequestTheirOwnFeedback() {
    for (boolean overflow : new boolean[]{false, true}) {
      Harness h = client(777);
      if (overflow) h.user.meta().connection().transactionPacketCounter = 151;
      int x = overflow ? 1 : 20;
      h.send(MAP_CHUNK, h.chunk(x, 0), false);
      assertEquals(1, h.pending.size());
      assertFalse(h.user.meta().connection().hasClientChunk(x, 0));
      assertEquals(0, h.count("invalidateOverridesInBounds"));
      h.acknowledge();
      assertTrue(h.user.meta().connection().hasClientChunk(x, 0));
      assertEquals(1, h.count("invalidateOverridesInBounds"));
    }
  }

  @Test
  void distantChunksWithOverridesRequestTheirOwnFeedback() {
    Harness h = client(777);
    h.hasOverrides = true;
    h.send(MAP_CHUNK, h.chunk(20, 0), false);
    assertEquals(1, h.pending.size());
    h.acknowledge();
    assertTrue(h.user.meta().connection().hasClientChunk(20, 0));
  }

  @Test
  void cancelledPacketsNeverChangeBlocksOrChunks() {
    Harness h = client(777);
    h.send(BLOCK_CHANGE, h.single(1, Material.STONE), true);
    h.send(BLOCK_CHANGED_ACK, new BlockChangedAckWirePacket(8), true);
    h.send(MAP_CHUNK, h.chunk(0, 0), true);
    h.user.meta().connection().pendingClientChunkLoad(1, 0).run();
    MutableUnloadChunkPacket unload = WirePackets.createPlayPacket(UNLOAD_CHUNK, 777);
    unload.setChunkCoordinates(0, 1, 0);
    h.send(UNLOAD_CHUNK, unload, true);
    assertTrue(h.user.meta().connection().hasClientChunk(1, 0));
    assertFalse(h.user.meta().connection().hasClientChunk(0, 0));
    assertTrue(h.pending.isEmpty());
    assertTrue(h.calls.isEmpty());
    assertEquals(0, h.user.meta().connection().pendingBlockUpdates.pending());
  }

  @Test
  void interactionGuardOnlyChecksBlockTargetsAndKeepsItsDistanceBoundary() {
    for (int protocol : new int[]{47, 107, 758, 777}) {
      Harness h = client(protocol);
      for (PlayerDigAction action : PlayerDigAction.values()) {
        if (action.ordinal() > 6) continue;
        MutableBlockDigPacket dig = WirePackets.createPlayPacket(BLOCK_DIG, protocol);
        dig.setAction(action);
        dig.setBlockPosition(new BlockPosition(17, 64, 0));
        assertEquals(action.ordinal() <= 2, h.receive(BLOCK_DIG, dig));
        dig.setBlockPosition(new BlockPosition(16, 64, 0));
        assertFalse(h.receive(BLOCK_DIG, dig));
      }
      MutableUseItemOnPacket place = WirePackets.createPlayPacket(USE_ITEM_ON, protocol);
      place.setDirection(Direction.UP);
      place.setBlockPosition(new BlockPosition(17, 64, 0));
      assertTrue(h.receive(USE_ITEM_ON, place));
      place.setBlockPosition(new BlockPosition(16, 64, 0));
      assertFalse(h.receive(USE_ITEM_ON, place));
      if (protocol == 47) {
        place.clearDirection(); // Legacy face 255: use the held item without a block target.
        place.setBlockPosition(new BlockPosition(-1, -1, -1));
        assertFalse(h.receive(USE_ITEM_ON, place));
      } else {
        assertFalse(h.receive(USE_ITEM, WirePackets.createPlayPacket(USE_ITEM, protocol)));
      }
    }
  }

  private Harness client(int protocol) {
    Harness h = new Harness(protocol);
    players.add(h.user.player());
    UserRepository.manuallyRegisterUser(h.user.player(), h.user);
    return h;
  }

  private static final class Harness {
    private final User user;
    private final List<Call> calls = new ArrayList<>();
    private final Queue<Packet> pending = new ArrayDeque<>();
    private boolean speculative, hasOverrides;

    private Harness(int protocol) {
      BlockCache cache = (BlockCache) Proxy.newProxyInstance(BlockCache.class.getClassLoader(), new Class<?>[]{BlockCache.class},
        (proxy, method, args) -> {
          calls.add(new Call(method.getName(), args == null ? List.of() : Arrays.asList(args)));
          return switch (method.getName()) {
            case "deferInvalidationUntilAck" -> speculative;
            case "hasOverridesInBounds" -> hasOverrides;
            default -> method.getReturnType() == boolean.class ? false : null;
          };
        });
      var world = FakeWorldFactory.createWorld((name, args) -> null);
      UUID id = UUID.randomUUID();
      var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, 0, 64, 0);
        case "getUniqueId" -> id;
        default -> null;
      });
      user = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
        case "protocolVersion" -> protocol;
        case "blockCache" -> cache;
        default -> null;
      });
      user.meta().connection().pendingBlockUpdates = new PendingCountingFeedbackObserver();
      user.meta().movement().setPosition(new Position(0, 64, 0));
      user.meta().movement().setLastPosition(0, 64, 0);
      user.meta().movement().setVerifiedLastPosition(new Position(0, 64, 0), "test");
      calls.clear();
    }

    private BlockUpdate update(int x, Material material) {
      return new BlockUpdate(new BlockPosition(x, 64, 0), Blocks.forProtocol(user.protocolVersion()).defaultStateId(material));
    }

    private MutableSingleBlockChangePacket single(int x, Material material) {
      MutableSingleBlockChangePacket packet = WirePackets.createPlayPacket(BLOCK_CHANGE, user.protocolVersion());
      packet.setBlockUpdate(update(x, material));
      return packet;
    }

    private MutableMapChunkPacket chunk(int x, int z) {
      MutableMapChunkPacket packet = WirePackets.createPlayPacket(MAP_CHUNK, user.protocolVersion());
      packet.setChunkCoordinates(0, x, z);
      return packet;
    }

    private void send(PacketType.Server type, Packet packet, boolean cancelled) {
      assertSame(type, packet.type());
      var event = new PacketSendEvent(user, packet, cancelled);
      var sent = PacketEventBus.dispatch(event);
      if (cancelled) assertTrue(sent.isEmpty());
      else {
        assertSame(packet, sent.getFirst());
        pending.addAll(sent.subList(1, sent.size()));
      }
    }

    private boolean receive(PacketType.Client type, Packet packet) {
      assertSame(type, packet.type());
      var event = new PacketReceiveEvent(user, packet);
      PacketEventBus.dispatch(event);
      return event.isCancelled();
    }

    private void acknowledge() {
      assertFalse(pending.isEmpty());
      var reply = NativeFeedbackTestSupport.acknowledgement(user, pending.remove());
      PacketEventBus.dispatch(reply);
      assertTrue(reply.isCancelled());
    }

    private long count(String name) { return calls.stream().filter(call -> call.name.equals(name)).count(); }

    private List<Object> call(String name) {
      return calls.stream().filter(call -> call.name.equals(name)).findFirst().orElseThrow().args;
    }

    private List<String> mutations() {
      return calls.stream().map(Call::name).filter(name -> !name.equals("deferInvalidationUntilAck")).toList();
    }
  }

  private record Call(String name, List<Object> args) {}
}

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
import de.jpx3.intave.packet.wire.chunk.ViewCenterWirePacket;
import de.jpx3.intave.packet.wire.chunk.ViewDistanceWirePacket;
import de.jpx3.intave.packet.wire.connection.JoinGameFixture;
import de.jpx3.intave.share.*;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.world.ClientChunkState;
import de.jpx3.intave.world.DimensionTypes;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static de.jpx3.intave.check.movement.environment.MoveMetric.NEARBY_COLLISION_INACCURACY;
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
      var world = h.user.world();
      world.enterDimension("custom", DimensionTypes.bounds(JoinGameFixture.dimension(-128)), true);
      int previous = warnings.size();
      for (int extra : new int[]{0, 2, 4, 8, 24}) {
        MutableMapChunkPacket packet = paddedColumn(protocol, 24, extra);
        h.send(MAP_CHUNK, packet, false);
        assertEquals(24, packet.chunkData().sections().size());
        assertEquals(15, packet.chunkData(0).sections().getLast().absoluteSectionY(world.knownDimensionBounds()));
        assertFalse(packet.couldHaveBeenMutated());
        assertEquals(previous + (extra == 0 ? 0 : 1), warnings.size());
        h.acknowledge();
      }
      String warning = warnings.getLast();
      assertTrue(warning.contains("2 trailing byte"));
      assertTrue(warning.contains("24 sections"));
      assertTrue(warning.contains("MAP_CHUNK (1, -1"));
      assertTrue(warning.contains("protocol=" + protocol));

      world.enterDimension("legacy", DimensionTypes.LEGACY, true);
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
      h.load(0);
      var packet = h.single(1, Material.GRANITE);
      h.send(BLOCK_CHANGE, packet, false);
      assertEquals(Material.AIR, h.type(1));
      assertEquals(1, h.user.meta().connection().pendingBlockUpdates.pending());
      packet.setBlockUpdate(h.update(20, Material.STONE));
      h.acknowledge();
      assertEquals(Material.GRANITE, h.type(1));
      assertNull(h.user.world().knownStateAt(20, 64, 0));
      assertEquals(0, h.user.meta().connection().pendingBlockUpdates.pending());
    }
  }

  @Test
  void unknownStateIdsDoNotLeaveStaleBlocksOrProduceCorrections() {
    Harness h = client(47);
    h.load(1);
    var packet = h.single(20, Material.STONE);
    h.send(BLOCK_CHANGE, packet, false);
    h.acknowledge();
    assertEquals(Material.STONE, h.type(20));
    packet.setBlockUpdate(new BlockUpdate(new BlockPosition(20, 64, 0), 4095));
    h.send(BLOCK_CHANGE, packet, false);
    assertEquals(Material.STONE, h.type(20));
    h.acknowledge();
    assertEquals(Material.AIR, h.type(20));
    assertEquals(-1, h.user.world().confirmedBlockStateIdAt(20, 64, 0));
    assertTrue(h.pending.isEmpty());
  }

  @Test
  void distantChangesAndMixedBatchesWaitForTheirOwnFeedback() {
    for (int protocol : new int[]{47, 754, 777}) {
      Harness h = client(protocol);
      h.load(0);
      h.send(BLOCK_CHANGE, h.single(8, Material.STONE), false);
      assertEquals(Material.AIR, h.type(8));
      assertEquals(-1, h.user.world().confirmedBlockStateIdAt(8, 64, 0));
      MutableMultiBlockChangePacket packet = WirePackets.createPlayPacket(MULTI_BLOCK_CHANGE, protocol);
      packet.setBlockUpdates(List.of(h.update(1, Material.STONE), h.update(12, Material.GRANITE)));
      h.send(MULTI_BLOCK_CHANGE, packet, false);
      assertEquals(2, h.user.meta().connection().pendingBlockUpdates.pending());
      h.acknowledge();
      assertEquals(Material.STONE, h.type(8));
      assertEquals(0, h.user.meta().movement().ticks(NEARBY_COLLISION_INACCURACY));
      assertEquals(Material.AIR, h.type(1));
      assertEquals(Material.AIR, h.type(12));
      packet.setBlockUpdates(List.of(h.update(4, Material.STONE)));
      h.acknowledge();
      assertEquals(Material.STONE, h.type(1));
      assertEquals(Material.GRANITE, h.type(12));
      assertEquals(Material.AIR, h.type(4));
      assertEquals(0, h.user.meta().connection().pendingBlockUpdates.pending());
    }
  }

  @Test
  void distantBatchAppliesRepeatedPositionsInOrderAtFeedbackTime() {
    Harness h = client(777);
    h.load(2);
    MutableMultiBlockChangePacket packet = WirePackets.createPlayPacket(MULTI_BLOCK_CHANGE, 777);
    packet.setBlockUpdates(List.of(h.update(32, Material.STONE), h.update(33, Material.STONE),
      h.update(32, Material.GRANITE), h.update(34, Material.GRANITE), h.update(35, Material.STONE)));
    h.send(MULTI_BLOCK_CHANGE, packet, false);
    assertEquals(Material.AIR, h.type(32));
    assertEquals(1, h.user.meta().connection().pendingBlockUpdates.pending());
    h.user.meta().movement().setVerifiedPosition(new Position(32, 64, 0));
    h.acknowledge();
    assertEquals(1, h.user.meta().movement().ticks(NEARBY_COLLISION_INACCURACY));
    assertEquals(List.of(Material.GRANITE, Material.STONE, Material.GRANITE, Material.STONE),
      List.of(h.type(32), h.type(33), h.type(34), h.type(35)));
    assertTrue(h.pending.isEmpty());
  }

  @Test
  void batchStatesUseTheRecipientsRegistry() {
    Harness h = client(774);
    h.load(2);
    MutableMultiBlockChangePacket packet = WirePackets.createPlayPacket(MULTI_BLOCK_CHANGE, 774);
    packet.setBlockUpdates(List.of(h.update(32, Material.STONE), h.update(33, Material.CACTUS_FLOWER),
      h.update(34, Material.CACTUS_FLOWER), h.update(35, Material.GRANITE)));
    h.send(MULTI_BLOCK_CHANGE, packet, false);
    h.acknowledge();
    assertEquals(List.of(Material.STONE, Material.CACTUS_FLOWER, Material.CACTUS_FLOWER, Material.GRANITE),
      List.of(h.type(32), h.type(33), h.type(34), h.type(35)));
  }

  @Test
  void olderDigAcknowledgementsApplyTheServerStateExceptForSuccessfulStarts() {
    for (int protocol : new int[]{498, 578, 754, 758}) {
      Harness h = client(protocol);
      h.load(0);
      h.send(BLOCK_BREAK_ACK, new BlockBreakAckWirePacket(h.update(1, Material.STONE), PlayerDigAction.STOP_DESTROY_BLOCK, false), false);
      assertEquals(Material.AIR, h.type(1));
      h.acknowledge();
      assertEquals(Material.STONE, h.type(1));
      h.send(BLOCK_BREAK_ACK, new BlockBreakAckWirePacket(h.update(1, Material.AIR), PlayerDigAction.START_DESTROY_BLOCK, true), false);
      assertTrue(h.pending.isEmpty());
      assertEquals(Material.STONE, h.type(1));
    }
  }

  @Test
  void speculationAndSequenceAcknowledgementsKeepTheirOrdering() {
    for (int protocol : new int[]{758, 759, 760, 777}) {
      Harness h = client(protocol);
      h.load(0);
      h.user.world().predictBlockState(1, 64, 0, Blocks.AIR.defaultBlockState(), protocol >= 760 ? 12 : -1);
      h.user.world().predictBlockState(2, 64, 0, Blocks.AIR.defaultBlockState(), 13);
      h.send(BLOCK_CHANGE, h.single(1, Material.STONE), false);
      h.acknowledge();
      assertEquals(protocol >= 760 ? Material.AIR : Material.STONE, h.type(1));
      if (protocol < 759) {
        continue;
      }
      var ack = new BlockChangedAckWirePacket(12);
      h.send(BLOCK_CHANGED_ACK, ack, false);
      ack.setSequenceNumber(90);
      assertTrue(h.user.world().hasPredictionAt(2, 64, 0, true));
      h.acknowledge();
      assertEquals(Material.STONE, h.type(1));
      assertTrue(h.user.world().hasPredictionAt(2, 64, 0, true));
    }
  }

  @Test
  void chunkConfirmationsUseCapturedCoordinatesAndCannotResurrectUnloadedChunks() {
    for (int protocol : new int[]{107, 758, 777}) {
      Harness h = client(protocol);
      var world = h.user.world();
      var chunk = h.chunk(1, -1);
      h.send(MAP_CHUNK, chunk, false);
      assertFalse(world.isChunkLoaded(1, -1));
      assertEquals(ClientChunkState.PENDING, h.user.world().chunkLoadState(1, -1));
      chunk.setChunkCoordinates(0, 8, 8);
      h.acknowledge();
      assertTrue(world.isChunkLoaded(1, -1));
      assertFalse(world.isChunkLoaded(8, 8));
      h.send(MAP_CHUNK, h.chunk(2, 0), false);
      MutableUnloadChunkPacket unload = WirePackets.createPlayPacket(UNLOAD_CHUNK, protocol);
      unload.setChunkCoordinates(0, 2, 0);
      h.send(UNLOAD_CHUNK, unload, false);
      h.acknowledge();
      assertFalse(world.isChunkLoaded(2, 0));
    }
  }

  @Test
  void movingTheViewHidesChunksUntilTheirSlotsAreReused() {
    for (int protocol : new int[]{477, 754, 763, Blocks.LATEST_PROTOCOL}) {
      Harness h = client(protocol);
      var world = h.user.world();
      h.send(VIEW_DISTANCE, new ViewDistanceWirePacket(2), false);
      h.send(VIEW_CENTRE, new ViewCenterWirePacket(-6, -5), false);
      h.send(MAP_CHUNK, h.chunk(-1, 0), false);
      h.acknowledge();
      assertTrue(world.isChunkLoaded(-1, 0));
      assertTrue(world.predictBlockState(-1, 64, 0, Blocks.forProtocol(protocol).get(Material.ICE).defaultBlockState(), 13));

      h.send(VIEW_CENTRE, new ViewCenterWirePacket(10, 0), true);
      assertEquals(Material.ICE, h.type(-1));
      h.send(VIEW_CENTRE, new ViewCenterWirePacket(10, 0), false);
      assertFalse(world.isChunkLoaded(-1, 0));
      assertTrue(world.loadedChunkKeys().isEmpty());
      assertNull(world.knownStateAt(-1, 64, 0));
      assertEquals(-1, world.confirmedBlockStateIdAt(-1, 64, 0));
      h.send(VIEW_CENTRE, new ViewCenterWirePacket(-1, 0), false);
      assertEquals(Material.ICE, h.type(-1));

      h.send(VIEW_CENTRE, new ViewCenterWirePacket(10, 0), false);
      h.send(MAP_CHUNK, h.chunk(10, 0), false);
      h.acknowledge();
      assertTrue(world.isChunkLoaded(10, 0));
      assertEquals(0, world.pendingPredictionCount());
      h.send(VIEW_CENTRE, new ViewCenterWirePacket(-1, 0), false);
      assertFalse(world.isChunkLoaded(-1, 0));
      assertFalse(world.isChunkLoaded(10, 0));
      assertFalse(world.hasPredictionAt(-1, 64, 0, false));
    }
  }

  @Test
  void resizingTheViewPreservesInRangePendingChunksAndEvictsTheRest() {
    Harness h = client(763);
    var world = h.user.world();
    h.send(VIEW_DISTANCE, new ViewDistanceWirePacket(8), false);
    h.send(VIEW_CENTRE, new ViewCenterWirePacket(-10, 0), false);
    h.send(MAP_CHUNK, h.chunk(-15, 0), false);
    h.send(MAP_CHUNK, h.chunk(-16, 0), false);
    h.send(VIEW_DISTANCE, new ViewDistanceWirePacket(1), true);
    assertEquals(ClientChunkState.PENDING, world.chunkLoadState(-16, 0));
    h.send(VIEW_DISTANCE, new ViewDistanceWirePacket(1), false);
    h.acknowledge();
    h.acknowledge();
    assertTrue(world.isChunkLoaded(-15, 0));
    assertFalse(world.isChunkLoaded(-16, 0));
    h.load(-16);
    h.send(VIEW_DISTANCE, new ViewDistanceWirePacket(8), false);
    assertTrue(world.isChunkLoaded(-15, 0));
    assertFalse(world.isChunkLoaded(-16, 0));
  }

  @Test
  void maskedColumnsMergePartialUpdatesAndLegacyEmptyFullColumnsUnload() {
    for (int protocol : new int[]{5, 47, 107, 340, 754}) {
      Harness h = client(protocol);
      var registry = Blocks.forProtocol(protocol);
      var stone = PalettedContainer.single(PalettedContainerType.BLOCK_STATES, registry.defaultStateId(Material.STONE));
      var ice = PalettedContainer.single(PalettedContainerType.BLOCK_STATES, registry.defaultStateId(Material.ICE));
      var chunk = h.chunk(-1, 0);
      chunk.setSectionMask(new long[]{1 << 4 | 1 << 8});
      chunk.setChunkData(new ChunkColumnData(List.of(new ChunkSectionData(4096, stone, null), new ChunkSectionData(4096, ice, null))));
      h.send(MAP_CHUNK, chunk, false);
      assertNull(h.user.world().knownStateAt(-1, 64, 0));
      chunk.setChunkData(ChunkColumnData.EMPTY);
      h.acknowledge();
      assertEquals(Material.STONE, h.type(-1));
      assertEquals(Material.ICE, h.user.world().stateAt(-1, 128, 0).material());
      assertEquals(Material.AIR, h.user.world().stateAt(-1, 127, 0).material());

      var partial = h.chunk(-1, 0);
      partial.setFullChunk(false);
      partial.setSectionMask(new long[]{1 << 4});
      partial.setChunkData(new ChunkColumnData(List.of(new ChunkSectionData(4096, ice, null))));
      h.send(MAP_CHUNK, partial, false);
      assertEquals(Material.STONE, h.type(-1));
      h.acknowledge();
      assertEquals(Material.ICE, h.type(-1));
      assertEquals(Material.ICE, h.user.world().stateAt(-1, 128, 0).material());

      h.send(MAP_CHUNK, h.chunk(-1, 0), false);
      if (protocol < 107) {
        assertTrue(h.pending.isEmpty());
        assertFalse(h.user.world().isChunkLoaded(-1, 0));
      } else {
        h.acknowledge();
        assertTrue(h.user.world().isChunkLoaded(-1, 0));
        assertEquals(Material.AIR, h.type(-1));
      }
    }
  }

  @Test
  void wireChunkUsesTheRecipientsNegativeOriginAndPalette() {
    Harness h = client(763);
    var world = h.user.world();
    world.enterDimension("minecraft:overworld", DimensionTypes.OVERWORLD, true);
    int id = Blocks.forProtocol(763).defaultStateId(Material.STONE);
    MutableMapChunkPacket packet = roundTrip(CLIENTBOUND, MAP_CHUNK, 763, output -> {
      output.writeInt(-1).writeInt(0).writeInt(0x0a000000);
      varInt(output, 24 * 8);
      for (int i = 0; i < 24; i++) {
        output.writeShort(i == 0 ? 4096 : 0).writeByte(0).writeByte(i == 0 ? id : 0).writeZero(4);
      }
      output.writeByte(0).writeZero(6);
    });
    h.send(MAP_CHUNK, packet, false);
    assertNull(world.knownStateAt(-1, -64, 0));
    h.acknowledge();
    assertEquals(Material.STONE, world.stateAt(-1, -64, 0).material());
    assertEquals(id, world.confirmedBlockStateIdAt(-16, -49, 15));
    assertEquals(Material.AIR, world.stateAt(-1, -48, 0).material());
    assertEquals(0, world.confirmedBlockStateIdAt(-1, 319, 0));
    assertNull(world.knownStateAt(-1, 320, 0));
    assertFalse(packet.couldHaveBeenMutated());
  }

  @Test
  void legacyAndModernExplosionsRemoveOnlyDestroyedBlocksAfterFeedback() {
    for (int protocol : new int[]{47, 340, 477, 754, 758, 764, 765, 766, 767}) {
      Harness h = client(protocol);
      h.load(0);
      h.send(BLOCK_CHANGE, h.single(1, Material.STONE), false);
      h.acknowledge();
      h.send(BLOCK_CHANGE, h.single(2, Material.STONE), false);
      h.acknowledge();
      for (int interaction : protocol < 765 ? new int[]{1} : new int[]{0, 3, 2}) {
        MutableExplosionPacket packet = roundTrip(CLIENTBOUND, EXPLOSION, protocol, output -> {
          if (protocol < 761) {
            output.writeFloat(-0.5F).writeFloat(64).writeFloat(0);
          } else {
            output.writeDouble(-0.5).writeDouble(64).writeDouble(0);
          }
          output.writeFloat(4);
          if (protocol < 755) {
            output.writeInt(1);
          } else {
            output.writeByte(1);
          }
          output.writeByte(2).writeByte(0).writeByte(0).writeZero(12);
          if (protocol >= 765) {
            output.writeByte(interaction).writeBytes(new byte[]{4, 4, 0, 3, 97, 98, 99, 0});
          }
        });
        h.send(EXPLOSION, packet, false);
        assertEquals(Material.STONE, h.type(1));
        assertEquals(Material.STONE, h.type(2));
        if (interaction == 0 || interaction == 3) {
          assertTrue(h.pending.isEmpty());
          continue;
        }
        h.acknowledge();
        assertEquals(Material.AIR, h.type(protocol < 477 ? 2 : 1));
        assertEquals(Material.STONE, h.type(protocol < 477 ? 1 : 2));
      }
    }
  }

  @Test
  void bulkChunksConfirmTogetherAndEmptyBulkDoesNothing() {
    Harness h = client(47);
    MutableMapChunkBulkPacket packet = WirePackets.createPlayPacket(MAP_CHUNK_BULK, 47);
    h.send(MAP_CHUNK_BULK, packet, false);
    assertTrue(h.pending.isEmpty());
    var empty = new ChunkColumnData(List.of(), new int[256]);
    var stone = PalettedContainer.single(PalettedContainerType.BLOCK_STATES, Blocks.forProtocol(47).defaultStateId(Material.STONE));
    var filled = new ChunkColumnData(List.of(new ChunkSectionData(-1, -1, stone, null, new byte[2048], null)), new int[256]);
    packet.setChunks(false, List.of(new ChunkBulkData(0, 0, 1 << 4, filled), new ChunkBulkData(10, 10, 0, empty)));
    h.send(MAP_CHUNK_BULK, packet, false);
    assertEquals(1, h.pending.size());
    packet.setChunks(false, List.of());
    h.acknowledge();
    assertTrue(h.user.world().isChunkLoaded(0, 0));
    assertTrue(h.user.world().isChunkLoaded(10, 10));
    assertEquals(2, h.user.world().loadedChunkKeys().size());
    assertEquals(Material.STONE, h.type(3));
    assertEquals(Material.AIR, h.user.world().stateAt(160, 64, 160).material());
  }

  @Test
  void distantAndOverflowChunksRequestTheirOwnFeedback() {
    for (boolean overflow : new boolean[]{false, true}) {
      Harness h = client(777);
      if (overflow) {
        h.user.meta().connection().transactionPacketCounter = 151;
      }
      int x = overflow ? 1 : 20;
      h.send(MAP_CHUNK, h.chunk(x, 0), false);
      assertEquals(1, h.pending.size());
      assertFalse(h.user.world().isChunkLoaded(x, 0));
      assertEquals(ClientChunkState.PENDING, h.user.world().chunkLoadState(x, 0));
      h.acknowledge();
      assertTrue(h.user.world().isChunkLoaded(x, 0));
      assertEquals(ClientChunkState.LOADED, h.user.world().chunkLoadState(x, 0));
    }
  }

  @Test
  void distantUpdatesCannotOvertakePendingChunkDataOrOverwriteItsReplacement() {
    Harness h = client(777);
    var world = h.user.world();
    for (boolean replace : new boolean[]{false, true}) {
      h.send(MAP_CHUNK, h.chunk(20, 0), false);
      h.send(BLOCK_CHANGE, h.single(320, Material.STONE), false);
      if (replace) {
        h.send(MAP_CHUNK, h.chunk(20, 0), false);
      }
      assertNull(world.knownStateAt(320, 64, 0));
      h.acknowledge();
      assertEquals(-1, world.confirmedBlockStateIdAt(320, 64, 0));
      h.acknowledge();
      if (replace) {
        assertNull(world.knownStateAt(320, 64, 0));
        h.acknowledge();
      }
      assertEquals(replace ? Material.AIR : Material.STONE, h.type(320));
      assertTrue(h.pending.isEmpty());
      assertEquals(0, h.user.meta().connection().pendingBlockUpdates.pending());
    }
  }

  @Test
  void replacingADistantChunkDropsItsPredictions() {
    Harness h = client(777);
    h.load(20);
    h.user.world().predictBlockState(320, 64, 0, Blocks.AIR.defaultBlockState(), 2);
    assertEquals(1, h.user.world().pendingPredictionCount());
    h.send(MAP_CHUNK, h.chunk(20, 0), false);
    assertEquals(1, h.pending.size());
    h.acknowledge();
    assertTrue(h.user.world().isChunkLoaded(20, 0));
    assertEquals(0, h.user.world().pendingPredictionCount());
  }

  @Test
  void cancelledPacketsNeverChangeBlocksOrChunks() {
    Harness h = client(777);
    h.send(BLOCK_CHANGE, h.single(1, Material.STONE), true);
    h.send(BLOCK_CHANGED_ACK, new BlockChangedAckWirePacket(8), true);
    h.send(MAP_CHUNK, h.chunk(0, 0), true);
    h.load(1);
    MutableUnloadChunkPacket unload = WirePackets.createPlayPacket(UNLOAD_CHUNK, 777);
    unload.setChunkCoordinates(0, 1, 0);
    h.send(UNLOAD_CHUNK, unload, true);
    assertTrue(h.user.world().isChunkLoaded(1, 0));
    assertFalse(h.user.world().isChunkLoaded(0, 0));
    assertTrue(h.pending.isEmpty());
    assertNull(h.user.world().knownStateAt(1, 64, 0));
    assertEquals(0, h.user.meta().connection().pendingBlockUpdates.pending());
  }

  @Test
  void interactionGuardOnlyChecksBlockTargetsAndKeepsItsDistanceBoundary() {
    for (int protocol : new int[]{47, 107, 758, 777}) {
      Harness h = client(protocol);
      for (PlayerDigAction action : PlayerDigAction.values()) {
        if (action.ordinal() > 6) {
          continue;
        }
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
    private final Queue<Packet> pending = new ArrayDeque<>();

    private Harness(int protocol) {
      var world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
        case "getBlockAt", "isChunkLoaded", "getChunkAt" -> throw new AssertionError(name);
        default -> null;
      });
      UUID id = UUID.randomUUID();
      var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, 0, 64, 0);
        case "getUniqueId" -> id;
        default -> null;
      });
      user = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
        case "protocolVersion" -> protocol;
        default -> null;
      });
      user.meta().connection().pendingBlockUpdates = new PendingCountingFeedbackObserver();
      user.meta().movement().setPosition(new Position(0, 64, 0));
      user.meta().movement().setLastPosition(0, 64, 0);
      user.meta().movement().setVerifiedLastPosition(new Position(0, 64, 0), "test");
      user.world().enterDimension("test", DimensionTypes.LEGACY, true);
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
      if (user.protocolVersion() < 755) {
        packet.setFullChunk(true);
      }
      return packet;
    }

    private void send(PacketType.Server type, Packet packet, boolean cancelled) {
      assertSame(type, packet.type());
      var event = new PacketSendEvent(user, packet, cancelled);
      var sent = PacketEventBus.dispatch(event);
      if (cancelled) {
        assertTrue(sent.isEmpty());
      } else {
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

    private void load(int chunkX) {
      user.world().stageChunkUpdate(chunkX, 0, Blocks.forProtocol(user.protocolVersion()), ChunkColumnData.EMPTY, true).run();
    }

    private Material type(int x) {
      return user.blocks().typeAt(x, 64, 0);
    }
  }
}

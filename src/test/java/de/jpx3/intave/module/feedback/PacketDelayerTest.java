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

package de.jpx3.intave.module.feedback;

import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.tracker.entity.EntityTracker;
import de.jpx3.intave.module.tracker.player.PlayerVitalsTracker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.mutable.MutableEntityAttributesPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityMetadataPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityPositionSyncPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityStatusPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.event.PacketSubscription;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.WirePacketTestSupport;
import de.jpx3.intave.packet.contract.mutable.MutableUpdateHealthPacket;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.player.attribute.Attribute;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;
import static de.jpx3.intave.packet.ConnectionState.CONFIGURATION;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.ListenerPriority.LAST;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static org.junit.jupiter.api.Assertions.*;

final class PacketDelayerTest {
  private static final int CLIENT = 777;
  private static final int PLAYER_ID = 42;
  private final EmbeddedChannel channel = new EmbeddedChannel();
  private final PacketDelayer delayer = new PacketDelayer();
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private Binding binding;
  private User user;
  private ConnectionMetadata connection;

  @BeforeEach
  void connect() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    channel.pipeline().addLast("via-decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("via-encoder", new ChannelOutboundHandlerAdapter());
    binding = Binding.bind(channel);
    var world = FakeWorldFactory.createWorld((method, args) -> null);
    UUID id = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getUniqueId" -> id;
      case "getEntityId" -> PLAYER_ID;
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    user = UserFactory.createTestUserFor(player, (u, key) -> switch (key) {
      case "binding" -> binding;
      case "protocolVersion" -> CLIENT;
      case "justJoined" -> false;
      default -> null;
    });
    for (var entry : java.util.Map.of("user", user, "connectionState", PLAY, "protocolVersion", CLIENT).entrySet()) {
      var field = Binding.class.getDeclaredField(entry.getKey());
      field.setAccessible(true);
      field.set(binding, entry.getValue());
    }
    connection = user.meta().connection();
    linker.linkSubscriptionsIn(delayer);
    delayer.enable(true, true, false);
  }

  @AfterEach
  void disconnect() {
    delayer.disable();
    linker.disable();
    binding.close();
    channel.finishAndReleaseAll();
  }

  @Test
  void scaleAndAbsolutePositionFollowAHeldSpawn() {
    linker.linkSubscriptionsIn(new EntityTracker());
    connection.lastDelayRequest = System.currentTimeMillis();
    int id = 8;
    var spawn = WirePacketTestSupport.roundTrip(CLIENTBOUND, SPAWN_ENTITY, CLIENT, out -> {
      VARINT.encode(out, id);
      out.writeZero(16);
      VARINT.encode(out, 159); // Player
      out.writeDouble(0).writeDouble(64).writeDouble(3).writeZero(5);
    });
    MutableEntityAttributesPacket scale = WirePackets.createPlayPacket(UPDATE_ATTRIBUTES, CLIENT);
    scale.setEntityId(id);
    scale.setAttributes(List.of(Attribute.newBuilder().withAttributeKey("scale").withBaseValue(1.5).build()));
    MutableEntityPositionSyncPacket sync = WirePackets.createPlayPacket(ENTITY_POSITION_SYNC, CLIENT);
    sync.setEntityId(id);
    sync.setPosition(new Position(1, 64, 3));
    byte[] spawnBytes = payload(spawn), scaleBytes = payload(scale), syncBytes = payload(sync);

    assertFalse(write(SPAWN_ENTITY, spawnBytes));
    assertFalse(write(UPDATE_ATTRIBUTES, scaleBytes));
    assertFalse(write(ENTITY_POSITION_SYNC, syncBytes));
    assertNull(connection.serverEntityById(id));
    scale.setEntityId(PLAYER_ID);
    byte[] selfScale = payload(scale);
    assertTrue(write(UPDATE_ATTRIBUTES, selfScale));
    assertForwarded(UPDATE_ATTRIBUTES, selfScale);

    connection.lastRespawn = System.currentTimeMillis();
    connection.lastDelayRequest = 0;
    assertTrue(write(ENTITY_EQUIPMENT, emptyMainHand(id + 1)));
    assertForwarded(SPAWN_ENTITY, spawnBytes);
    assertForwarded(UPDATE_ATTRIBUTES, scaleBytes);
    assertForwarded(ENTITY_POSITION_SYNC, syncBytes);
    assertForwarded(ENTITY_EQUIPMENT, emptyMainHand(id + 1));
    var target = connection.serverEntityById(id);
    assertEquals(0.9, target.reachHitbox(false).width(), 1e-6);
    assertEquals(sync.position(), target.immediateServerPosition);

    connection.lastRespawn = 0;
    connection.lastDelayRequest = System.currentTimeMillis();
    MutableEntityMetadataPacket pose = WirePackets.createPlayPacket(ENTITY_METADATA, CLIENT);
    pose.setEntityId(id);
    pose.setPose(Pose.SWIMMING);
    byte[] poseBytes = payload(pose);
    assertFalse(write(ENTITY_METADATA, poseBytes));
    assertEquals(2.7, target.reachHitbox(false).height(), 1e-6);
    connection.lastRespawn = System.currentTimeMillis();
    connection.lastDelayRequest = 0;
    assertTrue(write(ENTITY_EQUIPMENT, emptyMainHand(id + 1)));
    assertForwarded(ENTITY_METADATA, poseBytes);
    assertForwarded(ENTITY_EQUIPMENT, emptyMainHand(id + 1));
    assertEquals(0.9, target.reachHitbox(false).height(), 1e-6);
  }

  @Test
  void overlappingModesDeliverEachSnapshotOnceAndExemptThePlayersOwnStatus() {
    connection.lastDelayRequest = System.currentTimeMillis();
    var mutateCancelled = PacketSubscription.mutable(LAST, RECEIVE_CANCELLED, (event, cancellation) -> {
      if (event.isCancelled()) ((MutableEntityStatusPacket) event.packet()).setStatus((byte) 99);
    });
    PacketEventBus.addListener(mutateCancelled, ENTITY_STATUS);
    try {
      byte[] otherStatus = {0, 0, 0, 8, 2};
      assertFalse(write(ENTITY_STATUS, otherStatus));
      assertFalse(write(CHAT_OUT, 3, 0, -1, 4));
      assertEquals(2, connection.outboundPacketBuffer().size());
      byte[] selfStatus = {0, 0, 0, PLAYER_ID, 3};
      assertTrue(write(ENTITY_STATUS, selfStatus));
      assertForwarded(ENTITY_STATUS, selfStatus);
      assertNull(channel.readOutbound());

      connection.lastRespawn = System.currentTimeMillis();
      connection.lastDelayRequest = 0;
      assertTrue(write(ENTITY_EQUIPMENT, 7, -128, 0, 1, 0));
      assertForwarded(ENTITY_STATUS, otherStatus);
      assertForwarded(CHAT_OUT, 3, 0, -1, 4);
      assertForwarded(ENTITY_EQUIPMENT, 7, -128, 0, 1, 0);
      assertNull(channel.readOutbound());
      assertFalse(connection.outboundPacketBuffer().isBlinking());
      assertTrue(connection.timestampRequiredForAttack > 0);
    } finally {
      PacketEventBus.removeListener(mutateCancelled);
    }
  }

  @Test
  void releasesBufferedPacketsBeforeTheClientAcknowledgesDeath() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new PlayerVitalsTracker());
      assertFalse(write(ENTITY_EQUIPMENT, emptyMainHand(1)));
      assertTrue(connection.outboundPacketBuffer().isBlinking());

      MutableUpdateHealthPacket health = WirePackets.createPlayPacket(PacketType.Server.UPDATE_HEALTH, user.protocolVersion());
      health.setHealth(0);
      PacketEventBus.dispatch(new PacketSendEvent(user, health));
      assertFalse(user.isDead());
      assertTrue(user.isDeadOnServer());
      assertTrue(write(ENTITY_EQUIPMENT, emptyMainHand(2)));
      assertForwarded(ENTITY_EQUIPMENT, emptyMainHand(1));
      assertForwarded(ENTITY_EQUIPMENT, emptyMainHand(2));
      assertFalse(connection.outboundPacketBuffer().isBlinking());
    }
  }

  @Test
  void largeBlinkBufferReleasesTenThenDrainsInOrder() {
    for (int i = 0; i < 105; i++) {
      assertFalse(write(ENTITY_HEAD_ROTATION, i));
    }
    connection.lastRespawn = System.currentTimeMillis();
    assertTrue(write(ENTITY_HEAD_ROTATION, 105));
    for (int i = 0; i < 10; i++) assertForwarded(ENTITY_HEAD_ROTATION, i);
    assertNull(channel.readOutbound());
    assertTrue(connection.outboundPacketBuffer().isBlinking());

    assertTrue(write(ENTITY_HEAD_ROTATION, 106));
    for (int i = 10; i <= 106; i++) assertForwarded(ENTITY_HEAD_ROTATION, i);
    assertNull(channel.readOutbound());
    assertEquals(0, connection.outboundPacketBuffer().size());
  }

  @Test
  void aTimedBacklogKeepsItsOrderWhenBlinkStartsOrLagEnds() {
    var buffer = connection.outboundPacketBuffer();
    var first = equipment(1);
    var second = equipment(2);
    var third = equipment(3);
    buffer.delayUntil(first, CLIENT, 100);
    buffer.delayUntil(second, CLIENT, 50);
    buffer.releaseBefore(third, 99);
    assertTrue(third.sendBefore().isEmpty());
    buffer.releaseBefore(third, 100);
    assertEquals(2, third.sendBefore().size());
    assertEquals(1, payloadByte(third.sendBefore().get(0)));
    assertEquals(2, payloadByte(third.sendBefore().get(1)));

    buffer.delayUntil(first, CLIENT, Long.MAX_VALUE);
    buffer.delayUntil(second, CLIENT, Long.MAX_VALUE);
    assertFalse(write(ENTITY_EQUIPMENT, emptyMainHand(3)));
    connection.lastRespawn = System.currentTimeMillis();
    assertTrue(write(ENTITY_EQUIPMENT, emptyMainHand(4)));
    for (int i = 1; i <= 4; i++) assertForwarded(ENTITY_EQUIPMENT, emptyMainHand(i));
    assertNull(channel.readOutbound());
  }

  @Test
  void configurationDiscardsOldPlayPacketsAndLagAloneReplaysOnTheNextSend() {
    assertFalse(write(ENTITY_EQUIPMENT, emptyMainHand(1)));
    for (var type : new PacketType.Client[]{PacketType.Client.CONFIGURATION_ACK, PacketType.Client.FINISH_CONFIGURATION}) {
      if (type == PacketType.Client.CONFIGURATION_ACK) {
        ByteBuf start = channel.alloc().buffer();
        VARINT.encode(start, PacketTypeRegistries.clientbound().idOf(PLAY, PacketType.Server.START_CONFIGURATION, CLIENT));
        assertTrue(channel.writeOutbound(start));
        channel.<ByteBuf>readOutbound().release();
      }
      ByteBuf ack = channel.alloc().buffer();
      VARINT.encode(ack, PacketTypeRegistries.serverbound().idOf(binding.connectionState(), type, CLIENT));
      assertTrue(channel.writeInbound(ack));
      channel.<ByteBuf>readInbound().release();
      if (type == PacketType.Client.CONFIGURATION_ACK) {
        assertEquals(CONFIGURATION, binding.connectionState());
        assertEquals(0, connection.outboundPacketBuffer().size());
      }
    }
    delayer.enable(false, true, false);
    connection.lastDelayRequest = System.currentTimeMillis();
    assertFalse(write(ENTITY_EQUIPMENT, emptyMainHand(2)));
    assertFalse(connection.outboundPacketBuffer().isBlinking());
    connection.lastDelayRequest = 0;
    assertTrue(write(ENTITY_EQUIPMENT, emptyMainHand(3)));
    assertForwarded(ENTITY_EQUIPMENT, emptyMainHand(2));
    assertForwarded(ENTITY_EQUIPMENT, emptyMainHand(3));
    assertNull(channel.readOutbound());
  }

  private static byte[] emptyMainHand(int entityId) {
    // These fixtures use single-byte entity IDs, the main-hand slot, and a zero item count.
    return new byte[]{(byte) entityId, 0, 0};
  }

  private PacketSendEvent equipment(int value) {
    ByteBuf input = frame(ENTITY_EQUIPMENT, emptyMainHand(value));
    try {
      return new PacketSendEvent(user, WirePackets.decodePacket(CLIENTBOUND, PLAY, CLIENT, input));
    } finally {
      input.release();
    }
  }

  private int payloadByte(Packet packet) {
    return Byte.toUnsignedInt(payload(packet)[0]);
  }

  private byte[] payload(Packet packet) {
    ByteBuf output = Unpooled.buffer();
    try {
      WirePackets.encodePacket(PLAY, packet, CLIENT, output);
      VARINT.decode(output);
      return ByteBufUtil.getBytes(output);
    } finally {
      output.release();
    }
  }

  private ByteBuf frame(Server type, byte[] payload) {
    ByteBuf frame = channel.alloc().buffer();
    VARINT.encode(frame, PacketTypeRegistries.clientbound().idOf(PLAY, type, CLIENT));
    return frame.writeBytes(payload);
  }

  private boolean write(Server type, int... values) {
    return write(type, bytes(values));
  }

  private boolean write(Server type, byte[] payload) {
    return channel.writeOutbound(frame(type, payload));
  }

  private void assertForwarded(Server type, int... values) {
    assertForwarded(type, bytes(values));
  }

  private void assertForwarded(Server type, byte[] payload) {
    ByteBuf frame = channel.readOutbound();
    assertNotNull(frame);
    try {
      assertEquals(PacketTypeRegistries.clientbound().idOf(PLAY, type, CLIENT), VARINT.decode(frame));
      assertArrayEquals(payload, ByteBufUtil.getBytes(frame));
    } finally {
      frame.release();
    }
  }

  private static byte[] bytes(int[] values) {
    byte[] result = new byte[values.length];
    for (int i = 0; i < values.length; i++) result[i] = (byte) values[i];
    return result;
  }
}

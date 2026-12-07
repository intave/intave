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

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.PongPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.PongWirePacket;
import de.jpx3.intave.packet.wire.window.TransactionAckWirePacket;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.packet.ConnectionState.CONFIGURATION;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static org.junit.jupiter.api.Assertions.*;

final class FeedbackReceiverTest {
  private final EmbeddedChannel channel = new EmbeddedChannel();
  private NativeFeedbackTestSupport feedback;
  private Binding binding;
  private User user;

  @BeforeEach
  void connect() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    channel.pipeline().addLast("via-decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("via-encoder", new ChannelOutboundHandlerAdapter());
    binding = Binding.bind(channel);
    setBindingField("connectionState", PLAY);
    setBindingField("protocolVersion", 777);
    var world = FakeWorldFactory.createWorld((method, args) -> null);
    UUID id = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getUniqueId" -> id;
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    user = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
      case "binding" -> binding;
      case "protocolVersion" -> binding.protocolVersion();
      default -> null;
    });
    setBindingField("user", user);
    UserRepository.manuallyRegisterUser(player, user);
  }

  @AfterEach
  void disconnect() throws Exception {
    UserRepository.unregisterUser(user.player());
    binding.close();
    channel.finishAndReleaseAll();
    feedback.close();
  }

  @Test
  void standaloneFeedbackUsesTheClientProtocol() throws Exception {
    for (MinecraftVersion server : new MinecraftVersion[]{MinecraftVersions.VER1_8_0, MinecraftVersions.VER26_3}) {
      MinecraftVersion.setCurrent(server);
      for (int protocol : new int[]{47, 754, 755, 756, 777}) {
        setProtocol(protocol);
        List<String> callbacks = new ArrayList<>();
        feedback.sender.synchronize(user.player(), "target", (player, target) -> callbacks.add(target));
        var reply = readAcknowledgement();
        if (protocol >= 755) {
          short key = user.meta().connection().feedbackQueue().peek().userKey();
          int expectedId = FeedbackSender.PING_MASK | Short.toUnsignedInt(key);
          assertEquals(expectedId, ((PongPacket) reply.packet()).id(), () -> "client " + protocol + ", server " + server);
        }
        assertTrue(callbacks.isEmpty());
        PacketEventBus.dispatch(reply);
        assertTrue(reply.isCancelled());
        assertEquals(List.of("target"), callbacks);
        assertEquals(0, user.meta().connection().feedbackQueue().size());
        assertNull(channel.readOutbound());
      }
    }
  }

  private PacketReceiveEvent readAcknowledgement() {
    int protocol = user.protocolVersion();
    var type = protocol < 755 ? Server.TRANSACTION_OUT : Server.PING;
    ByteBuf bytes = channel.readOutbound();
    assertNotNull(bytes);
    try {
      Packet sent = WirePackets.decodePacket(CLIENTBOUND, PLAY, protocol, bytes);
      assertNotNull(sent);
      return NativeFeedbackTestSupport.acknowledgement(user, sent);
    } finally {
      bytes.release();
    }
  }

  @Test
  void consumesOnlyTheExpectedWindowOrFullPongIdOnce() throws Exception {
    for (int protocol : new int[]{47, 755, 777}) {
      setProtocol(protocol);
      List<String> callbacks = new ArrayList<>();
      var reply = NativeFeedbackTestSupport.queueAcknowledgement(user, () -> callbacks.add("ack"));
      short key = user.meta().connection().feedbackQueue().peek().userKey();
      PacketReceiveEvent unrelated = protocol == 47
        ? new PacketReceiveEvent(user, new TransactionAckWirePacket(1, key, true))
        : new PacketReceiveEvent(user, new PongWirePacket(key));
      PacketEventBus.dispatch(unrelated);
      assertFalse(unrelated.isCancelled());
      if (protocol == 777) {
        setBindingField("connectionState", CONFIGURATION);
        feedback.sender.synchronize(user, () -> callbacks.add("outside PLAY"));
        assertNull(channel.readOutbound());
        setBindingField("connectionState", PLAY);
      }
      assertTrue(callbacks.isEmpty());
      assertEquals(1, user.meta().connection().feedbackQueue().size());
      PacketEventBus.dispatch(reply);
      assertTrue(reply.isCancelled());
      var duplicate = new PacketReceiveEvent(user, reply.packet());
      PacketEventBus.dispatch(duplicate);
      assertFalse(duplicate.isCancelled());
      assertEquals(List.of("ack"), callbacks);
    }
  }

  @Test
  void aLaterReplyCompletesMissedAndAppendedCallbacksInOrder() {
    var connection = user.meta().connection();
    List<String> calls = new ArrayList<>();
    feedback.sender.synchronize(user, () -> calls.add("appended"), FeedbackOptions.APPEND);
    assertNull(channel.readOutbound());
    feedback.sender.synchronize(user, () -> calls.add("first"));
    readAcknowledgement();
    connection.nextFeedbackSubscribers.add(() -> calls.add("next"));
    feedback.sender.synchronize(user, () -> calls.add("second"));
    var second = readAcknowledgement();
    PacketEventBus.dispatch(second);
    assertTrue(second.isCancelled());
    assertEquals(List.of("next", "appended", "first", "second"), calls);
    assertEquals(1, connection.lastReceivedTransactionNum);
    assertTrue(connection.transactionAppendMap().isEmpty());
    assertEquals(0, connection.feedbackQueue().size());
  }

  @Test
  void entityAndBlockInteractionsKeepTheirTimeoutThresholds() throws Exception {
    var connection = user.meta().connection();
    for (int protocol : new int[]{47, 777}) {
      setProtocol(protocol);
      for (long age : new long[]{8000, 8001, 16000, 16001}) {
        connection.feedbackQueue().add(new FeedbackRequest<Object>(null, null, null, (short) 1, 0, 0) {
          @Override public long passedTime() { return age; }
        });
        assertInteraction(USE_ENTITY, age > 8000);
        if (protocol == 777) assertInteraction(ATTACK_ENTITY, age > 8000);
        assertInteraction(BLOCK_DIG, age > 16000);
        assertInteraction(USE_ITEM_ON, age > 16000);
        if (protocol == 777) assertInteraction(USE_ITEM, age > 16000);
        connection.feedbackQueue().poll();
      }
      connection.outboundPacketBuffer().holdForBlink(new PacketSendEvent(user,
        WirePackets.createPlayPacket(Server.ENTITY_STATUS, protocol)), protocol);
      assertInteraction(USE_ENTITY, true);
      assertInteraction(BLOCK_DIG, false);
      connection.outboundPacketBuffer().clear();
      connection.timestampRequiredForAttack = Long.MAX_VALUE;
      assertInteraction(USE_ENTITY, true);
      connection.timestampRequiredForAttack = 0;
    }
  }

  private void assertInteraction(Client type, boolean cancelled) {
    var connection = user.meta().connection();
    connection.eligibleForTransactionTimeout = false;
    var packet = WirePackets.createPlayPacket(type, user.protocolVersion());
    var event = new PacketReceiveEvent(user, packet);
    PacketEventBus.dispatch(event);
    assertEquals(cancelled, event.isCancelled(), type.name());
    assertTrue(connection.eligibleForTransactionTimeout, type.name());
  }

  private void setProtocol(int protocol) throws ReflectiveOperationException {
    setBindingField("protocolVersion", protocol);
    user.meta().protocol().setProtocolVersion(protocol);
  }

  private void setBindingField(String name, Object value) throws ReflectiveOperationException {
    var field = Binding.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(binding, value);
  }
}

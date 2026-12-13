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
import de.jpx3.intave.module.feedback.key.CookieKeyGenerator;
import de.jpx3.intave.module.feedback.key.KeyGenerators;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.CookieRequestPacket;
import de.jpx3.intave.packet.contract.immutable.PongPacket;
import de.jpx3.intave.packet.contract.immutable.ResourcePackPushPacket;
import de.jpx3.intave.packet.contract.immutable.ResourcePackStatusPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.PongWirePacket;
import de.jpx3.intave.packet.wire.connection.ResourcePackStatusWirePacket;
import de.jpx3.intave.packet.wire.cookie.CookieResponseWirePacket;
import de.jpx3.intave.packet.wire.window.TransactionAckWirePacket;
import de.jpx3.intave.share.MinecraftKey;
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
          long key = user.meta().connection().feedbackQueue().peek().userKey();
          if (reply.packet() instanceof PongPacket pong) {
            assertEquals((short) key, pong.id(), () -> "client " + protocol + ", server " + server);
          } else if (reply.packet() instanceof ResourcePackStatusPacket status) {
            assertEquals(key, KeyGenerators.RESOURCE_PACK.keyFromPacket(status), () -> "client " + protocol + ", server " + server);
          } else {
            assertEquals(key, KeyGenerators.COOKIE.keyFromPacket(reply.packet()), () -> "client " + protocol + ", server " + server);
          }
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
    return NativeFeedbackTestSupport.acknowledgement(user, readRequest());
  }

  private Packet readRequest() {
    ByteBuf bytes = channel.readOutbound();
    assertNotNull(bytes);
    try {
      Packet sent = WirePackets.decodePacket(CLIENTBOUND, PLAY, user.protocolVersion(), bytes);
      assertNotNull(sent);
      return sent;
    } finally {
      bytes.release();
    }
  }

  @Test
  void cookieFeedbackConsumesOnlyTheMatchingReplyOnceAndRespectsProtocolSupport() throws Exception {
    for (int protocol : new int[]{754, 755, 765, 766, 777}) {
      setProtocol(protocol);
      assertEquals(protocol >= 766, KeyGenerators.matchingGenerators(protocol, false).contains(KeyGenerators.COOKIE));
      assertFalse(KeyGenerators.matchingGenerators(protocol, true).contains(KeyGenerators.KEEP_ALIVE));
      assertFalse(KeyGenerators.matchingGenerators(protocol, false).contains(KeyGenerators.KEEP_ALIVE));
      if (protocol < 766) {
        List<String> calls = new ArrayList<>();
        feedback.sender.synchronize(user, () -> calls.add("ack"));
        Packet request = readRequest();
        NativeFeedbackTestSupport.assertFeedbackType(protocol, request.type(), false);
        PacketReceiveEvent reply = NativeFeedbackTestSupport.acknowledgement(user, request);
        assertTrue(calls.isEmpty());
        PacketEventBus.dispatch(reply);
        assertTrue(reply.isCancelled());
        var duplicate = new PacketReceiveEvent(user, reply.packet());
        PacketEventBus.dispatch(duplicate);
        assertFalse(duplicate.isCancelled());
        assertEquals(List.of("ack"), calls);
        assertEquals(0, user.meta().connection().feedbackQueue().size());
      } else {
        List<String> calls = new ArrayList<>();
        long key = KeyGenerators.COOKIE.next(user, Long.MIN_VALUE);
        CookieRequestPacket request = (CookieRequestPacket) KeyGenerators.COOKIE.packetFor(user, key);
        user.meta().connection().feedbackQueue().add(new FeedbackRequest<>(
          (player, target) -> calls.add("ack"), null, new Object(), KeyGenerators.COOKIE, request, key,
          user.meta().connection().transactionNumCounter++, 0
        ));
        MinecraftKey cookieKey = request.key();
        assertEquals(((CookieKeyGenerator) KeyGenerators.COOKIE).namespace(), cookieKey.namespace());
        assertNotEquals("minecraft", cookieKey.namespace());
        assertEquals(key, KeyGenerators.COOKIE.keyFromPacket(request));
        var foreign = new PacketReceiveEvent(user, new CookieResponseWirePacket(MinecraftKey.withDefaultNamespace(cookieKey.path()), null));
        PacketEventBus.dispatch(foreign);
        assertFalse(foreign.isCancelled());
        var reply = new PacketReceiveEvent(user, new CookieResponseWirePacket(cookieKey, null));
        assertTrue(calls.isEmpty());
        PacketEventBus.dispatch(reply);
        assertTrue(reply.isCancelled());
        var duplicate = new PacketReceiveEvent(user, reply.packet());
        PacketEventBus.dispatch(duplicate);
        assertFalse(duplicate.isCancelled());
        assertEquals(List.of("ack"), calls);
        assertEquals(0, user.meta().connection().feedbackQueue().size());
      }
    }
  }

  @Test
  void resourcePackFeedbackMatchesOnlyIntaveTaggedIdsAndConsumesOnce() throws Exception {
    for (int protocol : new int[]{764, 765, 777}) {
      setProtocol(protocol);
      assertEquals(protocol >= 765, KeyGenerators.matchingGenerators(protocol, false).contains(KeyGenerators.RESOURCE_PACK));
      if (protocol < 765) {
        continue;
      }
      List<String> calls = new ArrayList<>();
      long key = KeyGenerators.RESOURCE_PACK.next(user, Long.MIN_VALUE);
      ResourcePackPushPacket request = (ResourcePackPushPacket) KeyGenerators.RESOURCE_PACK.packetFor(user, key);
      assertEquals("", request.url());
      assertEquals("", request.hash());
      assertFalse(request.required());
      assertNull(request.prompt());
      assertEquals(key, KeyGenerators.RESOURCE_PACK.keyFromPacket(request));
      user.meta().connection().feedbackQueue().add(new FeedbackRequest<>(
        (player, target) -> calls.add("ack"), null, new Object(), KeyGenerators.RESOURCE_PACK, request, key,
        user.meta().connection().transactionNumCounter++, 0
      ));

      var foreign = new PacketReceiveEvent(user, new ResourcePackStatusWirePacket(UUID.randomUUID(), ResourcePackStatusPacket.INVALID_URL));
      PacketEventBus.dispatch(foreign);
      assertFalse(foreign.isCancelled());
      assertTrue(calls.isEmpty());

      var reply = NativeFeedbackTestSupport.acknowledgement(user, request);
      PacketEventBus.dispatch(reply);
      assertTrue(reply.isCancelled());
      assertEquals(List.of("ack"), calls);
      assertEquals(0, user.meta().connection().feedbackQueue().size());

      var duplicate = new PacketReceiveEvent(user, reply.packet());
      PacketEventBus.dispatch(duplicate);
      assertFalse(duplicate.isCancelled());
    }
  }

  @Test
  void oneDigitCookieKeysUseTheLastFreeSlotThenReusePendingKeys() {
    var generator = new CookieKeyGenerator(1);
    var queue = user.meta().connection().feedbackQueue();
    for (long key = 0; key < 40; key++) {
      if (key == 39) assertEquals(39, generator.next(user, 38));
      queue.add(new FeedbackRequest<>(null, null, null, generator, null, key, key, 0));
    }
    long reused = generator.next(user, 39);
    assertTrue(reused >= 0 && reused < 39);
    assertEquals(1, generator.packetFor(user, reused).key().path().length());
    queue.poll();
    assertEquals(0, generator.next(user, 0));
  }

  @Test
  void externalFeedbackUsesTheNormalQueueAndLeavesRepliesForTheSender() throws Exception {
    feedback.linker.linkSubscriptionsIn(feedback.sender);
    var connection = user.meta().connection();
    for (int protocol : new int[]{47, 755, 766}) {
      setProtocol(protocol);
      var generator = protocol == 47 ? KeyGenerators.TRANSACTION : protocol == 755 ? KeyGenerators.PING : KeyGenerators.COOKIE;
      long key = protocol == 766 ? 17L : -42L;
      Packet packet = generator.packetFor(user, key);
      PacketEventBus.dispatch(new PacketSendEvent(user, packet, true));
      assertEquals(0, connection.feedbackQueue().size());
      List<String> calls = new ArrayList<>();
      feedback.sender.synchronize(user, () -> calls.add("appended"), FeedbackOptions.APPEND);
      for (int i = 0; i < 2; i++) {
        assertEquals(List.of(packet), PacketEventBus.dispatch(new PacketSendEvent(user, packet)));
      }
      assertEquals(2, connection.feedbackQueue().size());
      assertEquals(key, connection.lastFeedbackUserKey);
      assertEquals(key, connection.feedbackQueue().peek().userKey());
      for (int i = 1; i >= 0; i--) {
        var reply = packet instanceof CookieRequestPacket cookie
          ? new PacketReceiveEvent(user, new CookieResponseWirePacket(cookie.key(), null))
          : NativeFeedbackTestSupport.acknowledgement(user, packet);
        PacketEventBus.dispatch(reply);
        assertFalse(reply.isCancelled());
        assertEquals(i, connection.feedbackQueue().size());
        assertEquals(List.of("appended"), calls);
      }
    }
  }

  @Test
  void bundledIntavePingAndExternalCopyHaveSeparateAcknowledgements() {
    feedback.linker.linkSubscriptionsIn(feedback.sender);
    var connection = user.meta().connection();
    var parent = new PacketSendEvent(user, WirePackets.createPlayPacket(Server.UPDATE_HEALTH, user.protocolVersion()));
    List<String> calls = new ArrayList<>();
    feedback.sender.synchronize(user, parent, () -> calls.add("own"));
    Packet own = PacketEventBus.dispatch(parent).get(1);
    assertEquals(1, connection.feedbackQueue().size());
    Packet copy = KeyGenerators.PING.packetFor(user, connection.lastFeedbackUserKey);
    PacketEventBus.dispatch(new PacketSendEvent(user, copy));
    assertEquals(2, connection.feedbackQueue().size());
    var ownReply = NativeFeedbackTestSupport.acknowledgement(user, own);
    PacketEventBus.dispatch(ownReply);
    assertTrue(ownReply.isCancelled());
    var externalReply = NativeFeedbackTestSupport.acknowledgement(user, copy);
    PacketEventBus.dispatch(externalReply);
    assertFalse(externalReply.isCancelled());
    assertEquals(List.of("own"), calls);
    assertEquals(0, connection.feedbackQueue().size());
  }

  @Test
  void cookieWithTheSameKeyCannotAcknowledgeAPing() {
    List<String> calls = new ArrayList<>();
    long key = 17L;
    Packet ping = KeyGenerators.PING.packetFor(user, key);
    user.meta().connection().feedbackQueue().add(new FeedbackRequest<>(
      (player, target) -> calls.add("ping"), null, new Object(), KeyGenerators.PING, ping, key, 0, 0
    ));
    PacketReceiveEvent pong = NativeFeedbackTestSupport.acknowledgement(user, ping);
    var cookie = (CookieRequestPacket) KeyGenerators.COOKIE.packetFor(user, key);
    var unrelated = new PacketReceiveEvent(user, new CookieResponseWirePacket(cookie.key(), null));
    PacketEventBus.dispatch(unrelated);
    assertFalse(unrelated.isCancelled());
    assertTrue(calls.isEmpty());
    PacketEventBus.dispatch(pong);
    assertTrue(pong.isCancelled());
    assertEquals(List.of("ping"), calls);
  }

  @Test
  void consumesOnlyTheExpectedWindowOrFullPongIdOnce() throws Exception {
    for (int protocol : new int[]{47, 755, 777}) {
      setProtocol(protocol);
      List<String> callbacks = new ArrayList<>();
      var reply = NativeFeedbackTestSupport.queueAcknowledgement(user, () -> callbacks.add("ack"));
      short key = (short) user.meta().connection().feedbackQueue().peek().userKey();
      PacketReceiveEvent unrelated = protocol == 47
        ? new PacketReceiveEvent(user, new TransactionAckWirePacket(1, key, true))
        : new PacketReceiveEvent(user, new PongWirePacket(key ^ 0x10000));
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
        connection.feedbackQueue().add(new FeedbackRequest<Object>(null, null, null, null, null, 1, 0, 0) {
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

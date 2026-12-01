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

package de.jpx3.intave.check.movement.timer;

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.MetaCheck;
import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.movement.Timer;
import de.jpx3.intave.check.world.InteractionRaytrace;
import de.jpx3.intave.check.world.interaction.Interaction;
import de.jpx3.intave.check.world.interaction.InteractionType;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.PacketContract;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.PongWirePacket;
import de.jpx3.intave.packet.wire.window.TransactionWirePacket;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Location;
import org.bukkit.event.player.PlayerJoinEvent;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.UUID;

import static de.jpx3.intave.check.world.interaction.InteractionType.INTERACT;
import static de.jpx3.intave.check.world.interaction.InteractionType.PLACE;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static org.junit.jupiter.api.Assertions.*;

final class PlayerTimeFeedbackTest {
  @Test
  void loginIsForwardedOnceBeforeItsAcknowledgementOnBothTransports() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      PlayerTime check = linkPlayerTime(feedback);
      for (int protocol : new int[]{47, 777}) {
        try (var client = new Client(protocol)) {
          var timer = (PlayerTime.PlayerTimeMeta) client.user.checkMetadata(PlayerTime.PlayerTimeMeta.class);
          var acknowledgement = client.sendLogin();
          assertNotEquals(-1, timer.time);
          client.bukkitJoin(check);
          check.receiveMovement(client.user);
          assertNull(client.channel.readOutbound());
          assertTrue(client.receive(client.unmatchedReply()));
          assertFalse(timer.gameJoinReceived);
          assertFalse(client.receive(acknowledgement));
          assertTrue(timer.gameJoinReceived);
        }
      }
    }
  }

  @Test
  void bukkitJoinWaitsForMovementAndItsReplyCannotConfirmALaterWireLogin() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(777)) {
      PlayerTime check = linkPlayerTime(feedback);
      var timer = (PlayerTime.PlayerTimeMeta) client.user.checkMetadata(PlayerTime.PlayerTimeMeta.class);
      setField(Binding.class, client.binding, "connectionState", ConnectionState.CONFIGURATION);
      client.bukkitJoin(check);
      assertNull(client.channel.readOutbound());
      client.acknowledge(ConnectionState.CONFIGURATION, FINISH_CONFIGURATION);
      check.receiveMovement(client.user);
      var fallback = client.readFeedback();
      check.receiveMovement(client.user);
      assertNull(client.channel.readOutbound());
      var login = client.sendLogin();
      assertFalse(client.receive(fallback));
      assertFalse(timer.gameJoinReceived);
      assertFalse(client.receive(login));
      assertTrue(timer.gameJoinReceived);
    }
  }

  private static PlayerTime linkPlayerTime(NativeFeedbackTestSupport feedback) throws Exception {
    // The production constructors start Bukkit tasks and load plugin configuration.
    var factory = ReflectionFactory.getReflectionFactory();
    var timer = (Timer) factory.newConstructorForSerialization(Timer.class, Object.class.getConstructor()).newInstance();
    var check = (PlayerTime) factory.newConstructorForSerialization(PlayerTime.class, Object.class.getConstructor()).newInstance();
    setField(CheckPart.class, check, "parentCheck", timer);
    setField(MetaCheckPart.class, check, "metaClass", PlayerTime.PlayerTimeMeta.class);
    feedback.linker.linkSubscriptionsIn(check);
    return check;
  }

  @Test
  void heartbeatWaitsForTheClientToFinishConfiguration() throws Exception {
    int protocol = 776; // 26.2 client on a 1.8.8 server
    try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(protocol)) {
      MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
      setField(Binding.class, client.binding, "connectionState", ConnectionState.LOGIN);
      var timer = (PlayerTime.PlayerTimeMeta) client.user.checkMetadata(PlayerTime.PlayerTimeMeta.class);
      var requests = client.user.meta().connection().feedbackQueue();
      assertHeartbeatSkipped(client, timer);

      client.acknowledge(ConnectionState.LOGIN, LOGIN_ACK);
      assertEquals(ConnectionState.CONFIGURATION, client.binding.connectionState());
      assertHeartbeatSkipped(client, timer);

      client.acknowledge(ConnectionState.CONFIGURATION, FINISH_CONFIGURATION);
      assertEquals(PLAY, client.binding.connectionState());
      PlayerTime.sendHeartbeat(client.user, timer, 100);
      assertFalse(client.receive(client.readFeedback()));
      assertEquals(0, requests.size());

      client.acknowledge(PLAY, CONFIGURATION_ACK);
      assertHeartbeatSkipped(client, timer);
    }
  }

  private static void assertHeartbeatSkipped(Client client, PlayerTime.PlayerTimeMeta timer) {
    PlayerTime.sendHeartbeat(client.user, timer, 100);
    client.channel.runPendingTasks();
    client.channel.checkException();
    assertNull(client.channel.readOutbound());
    assertEquals(0, client.user.meta().connection().feedbackQueue().size());
  }

  @Test
  void heartbeatAppliesTheTickTimestampOnTheFollowingAcknowledgement() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      for (int protocol : new int[]{47, 755}) {
        try (var client = new Client(protocol)) {
          var timer = (PlayerTime.PlayerTimeMeta) client.user.checkMetadata(PlayerTime.PlayerTimeMeta.class);
          timer.time = 10;
          timer.queuedLimit = 20;
          timer.limitToBeApplied = 30;
          PlayerTime.sendHeartbeat(client.user, timer, 100);
          var heartbeat = client.readFeedback();
          // An unrelated request can be queued before the heartbeat reply and provide the next ACK.
          Modules.feedback().synchronize(client.user, () -> {});
          var next = client.readFeedback();
          assertNull(client.channel.readOutbound());
          assertEquals(10, timer.time);
          assertEquals(20, timer.queuedLimit);

          assertFalse(client.receive(heartbeat));
          assertEquals(10, timer.time);
          assertEquals(20, timer.queuedLimit);
          timer.limitToBeApplied = 40;
          assertTrue(client.receive(client.unmatchedReply()));
          assertEquals(10, timer.time);
          assertEquals(20, timer.queuedLimit);
          assertFalse(client.receive(next));
          assertEquals(40, timer.time);
          assertEquals(100, timer.queuedLimit);

          PlayerTime.sendHeartbeat(client.user, timer, 200);
          assertFalse(client.receive(client.readFeedback()));
          timer.time = 60;
          Modules.feedback().synchronize(client.user, () -> {});
          assertFalse(client.receive(client.readFeedback()));
          assertEquals(60, timer.time);
          assertEquals(200, timer.queuedLimit);
        }
      }
    }
  }

  @Test
  void raytraceObservesConsumedAndForwardedRepliesExactlyOnce() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      // Check construction normally loads the Bukkit plugin configuration.
      var raytrace = (InteractionRaytrace) ReflectionFactory.getReflectionFactory()
        .newConstructorForSerialization(InteractionRaytrace.class, Object.class.getConstructor()).newInstance();
      setField(MetaCheck.class, raytrace, "metaClass", InteractionRaytrace.InteractionMeta.class);
      feedback.linker.linkSubscriptionsIn(raytrace);
      for (int protocol : new int[]{47, 755, 777}) {
        MinecraftVersion.setCurrent(protocol == 777 ? MinecraftVersions.VER26_3 : MinecraftVersions.VER1_17_0);
        InteractionType expected = protocol == 777 ? PLACE : INTERACT;
        try (var client = new Client(protocol)) {
          Modules.feedback().synchronize(client.user, () -> {});
          client.assertInteractionReply(client.readFeedback(), false, expected);
          client.assertInteractionReply(client.unmatchedReply(), true, expected);
          client.assertInteractionReply(NativeFeedbackTestSupport.queueAcknowledgement(client.user, () -> {}), false, expected);
          assertEquals(0, client.user.meta().connection().feedbackQueue().size());
          assertEquals(3, client.raytraceVisits);
        }
      }
    }
  }

  private static final class Client implements AutoCloseable {
    final EmbeddedChannel channel = new EmbeddedChannel();
    final Binding binding;
    final User user;
    final int protocol;
    final InteractionRaytrace.InteractionMeta interactions;
    int raytraceVisits;

    Client(int protocol) throws Exception {
      this.protocol = protocol;
      channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
      channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
      binding = Binding.bind(channel);
      var world = FakeWorldFactory.createWorld((method, args) -> null);
      UUID id = UUID.randomUUID();
      var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
        case "getUniqueId" -> id;
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, 0, 64, 0);
        default -> null;
      });
      User delegate = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
        case "binding" -> binding;
        case "protocolVersion" -> protocol;
        default -> null;
      });
      interactions = (InteractionRaytrace.InteractionMeta) delegate.checkMetadata(InteractionRaytrace.InteractionMeta.class);
      user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class}, (proxy, method, args) -> {
        if (method.getName().equals("checkMetadata") && args[0] == InteractionRaytrace.InteractionMeta.class) {
          raytraceVisits++;
        }
        return method.invoke(delegate, args);
      });
      setField(Binding.class, binding, "user", user);
      setField(Binding.class, binding, "protocolVersion", protocol);
      setField(Binding.class, binding, "connectionState", PLAY);
      int delimiter = PacketTypeRegistries.clientbound().idOf(PLAY, PacketType.Server.BUNDLE_DELIMITER, protocol);
      if (delimiter >= 0) {
        setField(Binding.class, binding, "bundleDelimiterId", delimiter);
        setField(Binding.class, binding, "bundleDelimiter", WirePackets.createPlayPacket(PacketType.Server.BUNDLE_DELIMITER, protocol));
      }
    }

    void bukkitJoin(PlayerTime check) {
      var player = user.player();
      UserRepository.manuallyRegisterUser(player, user);
      try {
        check.on(new PlayerJoinEvent(player, ""));
      } finally {
        UserRepository.unregisterUser(player);
      }
    }

    PacketReceiveEvent sendLogin() {
      ByteBuf login = channel.alloc().buffer();
      VARINT.encode(login, PacketTypeRegistries.clientbound().idOf(PLAY, PacketType.Server.LOGIN, protocol));
      login.writeInt(123456);
      // Include arbitrary world data to catch a lossy decode or re-encode.
      login.writeBytes(new byte[]{1, -1, 0, 3, 5, 65, 66, 67, 68, 69, 0});
      byte[] expected = ByteBufUtil.getBytes(login);
      assertTrue(channel.writeOutbound(login));
      int delimiter = PacketTypeRegistries.clientbound().idOf(PLAY, PacketType.Server.BUNDLE_DELIMITER, protocol);
      if (delimiter >= 0) readDelimiter(delimiter);
      ByteBuf forwarded = channel.readOutbound();
      try {
        assertArrayEquals(expected, ByteBufUtil.getBytes(forwarded));
      } finally {
        forwarded.release();
      }
      var reply = readFeedback();
      if (delimiter >= 0) readDelimiter(delimiter);
      assertNull(channel.readOutbound());
      return reply;
    }

    private void readDelimiter(int id) {
      ByteBuf bytes = channel.readOutbound();
      try {
        assertEquals(id, VARINT.decode(bytes));
        assertFalse(bytes.isReadable());
      } finally {
        bytes.release();
      }
    }

    PacketReceiveEvent readFeedback() {
      channel.runPendingTasks();
      ByteBuf bytes = channel.readOutbound();
      assertNotNull(bytes);
      try {
        PacketContract packet = WirePackets.decodePacket(CLIENTBOUND, PLAY, protocol, bytes);
        var type = protocol < 755 ? PacketType.Server.TRANSACTION_OUT : PacketType.Server.PING;
        return NativeFeedbackTestSupport.acknowledgement(user, packet.typedTo(type));
      } finally {
        bytes.release();
      }
    }

    void acknowledge(ConnectionState state, PacketType.Client type) {
      int id = PacketTypeRegistries.serverbound().idOf(state, type, protocol);
      assertTrue(id >= 0);
      ByteBuf packet = channel.alloc().buffer();
      VARINT.encode(packet, id);
      assertTrue(channel.writeInbound(packet));
      channel.<ByteBuf>readInbound().release();
    }

    PacketReceiveEvent unmatchedReply() {
      return protocol < 755
        ? new PacketReceiveEvent(user, TRANSACTION_IN, new TransactionWirePacket(2, (short) 1, true))
        : new PacketReceiveEvent(user, PONG, new PongWirePacket(1));
    }

    void assertInteractionReply(PacketReceiveEvent reply, boolean forwarded, InteractionType expected) {
      var placement = new Interaction(0, null, null, user.player(), null, 0,
        PLACE, null, null, null, null, 0, 0, 0, 0);
      interactions.speculativeInteraction = placement;
      int previousVisits = raytraceVisits;
      assertEquals(forwarded, receive(reply));
      assertEquals(previousVisits + 1, raytraceVisits);
      assertNull(interactions.speculativeInteraction);
      assertEquals(expected, placement.type());
    }

    boolean receive(PacketReceiveEvent reply) {
      ByteBuf bytes = channel.alloc().buffer();
      WirePackets.encodePacket(PLAY, reply.packetId(), protocol, reply.packet(), bytes);
      boolean forwarded = channel.writeInbound(bytes);
      if (forwarded) channel.<ByteBuf>readInbound().release();
      return forwarded;
    }

    @Override
    public void close() {
      binding.close();
      channel.finishAndReleaseAll();
    }
  }

  private static void setField(Class<?> owner, Object object, String name, Object value) throws ReflectiveOperationException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    field.set(object, value);
  }
}

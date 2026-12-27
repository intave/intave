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

import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.module.feedback.analysis.*;
import de.jpx3.intave.module.feedback.key.CookieKeyGenerator;
import de.jpx3.intave.module.feedback.key.KeyGenerators;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.CookieRequestPacket;
import de.jpx3.intave.packet.contract.immutable.PongPacket;
import de.jpx3.intave.packet.contract.immutable.ResourcePackPushPacket;
import de.jpx3.intave.packet.contract.immutable.ResourcePackStatusPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.contract.mutable.MutableExplosionPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.PongWirePacket;
import de.jpx3.intave.packet.wire.connection.ResourcePackStatusWirePacket;
import de.jpx3.intave.packet.wire.cookie.CookieResponseWirePacket;
import de.jpx3.intave.packet.wire.window.TransactionAckWirePacket;
import de.jpx3.intave.player.FaultKicks;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Proxy;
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
  void velocityContextsSnapshotTheSourceAndMeasureArrivalBeforeCallbacks() {
    var stream = user.meta().connection().feedback();
    var queued = new ArrayList<FeedbackEvent>();
    var results = new ArrayList<FeedbackResult>();
    var callbacks = new ArrayList<Long>();
    var windows = new ArrayList<FeedbackWindow>();
    stream.subscribe(new FeedbackSubscriber() {
      @Override public void queued(FeedbackEvent context) { queued.add(context); }
    });
    stream.onReply(Server.ENTITY_VELOCITY, results::add);
    stream.onWindow(Server.ENTITY_VELOCITY, 2, 1, windows::add);
    MutableEntityVelocityPacket velocity = WirePackets.createPlayPacket(Server.ENTITY_VELOCITY, user.protocolVersion());
    velocity.setEntityId(31);
    velocity.setMotion(new Motion(0.25, 0.4, -0.5));
    var expected = velocity.motionSnapshot();
    var packet = new PacketSendEvent(user, velocity);
    feedback.sender.doubleSynchronize(user, packet, () -> callbacks.add(System.nanoTime()),
      () -> callbacks.add(System.nanoTime()), FeedbackOptions.TRACER_ENTITY_IS_NEAR);
    assertEquals(2, queued.size());
    assertEquals(2, stream.pendingCount());
    assertSame(queued.get(0), stream.oldestPending());
    assertEquals(FeedbackPosition.BEFORE, queued.get(0).position());
    assertEquals(FeedbackPosition.AFTER, queued.get(1).position());
    assertEquals(queued.get(0).groupId(), queued.get(1).groupId());
    assertTrue(queued.get(0).entityNear());
    assertEquals(0, queued.get(0).sequence());
    assertEquals(1, queued.get(1).sequence());
    velocity.setEntityId(99);
    velocity.motion().setMotionX(2);
    queued.get(0).motion().setMotionY(-1);
    assertTrue(results.isEmpty());
    PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, packet.sendBefore().get(0)));
    assertTrue(windows.isEmpty());
    assertSame(queued.get(1), stream.oldestPending());
    PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, packet.sendAfter().get(0)));
    assertNull(stream.oldestPending());
    assertEquals(0, stream.pendingCount());
    assertEquals(2, results.size());
    for (int i = 0; i < results.size(); i++) {
      var result = results.get(i);
      assertSame(queued.get(i), result.context());
      assertEquals(31, result.context().entityId());
      assertEquals(expected.motionX(), result.context().motion().motionX());
      assertEquals(expected.motionY(), result.context().motion().motionY());
      assertTrue(result.receivedNanos() <= callbacks.get(i));
      assertTrue(result.rttNanos() >= 0);
    }
    assertEquals(1, windows.size());
    assertEquals(List.of(results.get(0)), windows.get(0).previous());
    assertEquals(List.of(results.get(1)), windows.get(0).following());
    assertNull(channel.readOutbound());
  }

  @Test
  void outsideProbeSharesTheVelocityGroupAndLeavesSynchronizationCallbacksOnTheInside() {
    var connection = user.meta().connection();
    var replies = new ArrayList<FeedbackResult>();
    var calls = new ArrayList<String>();
    connection.feedback().onReply(Server.ENTITY_VELOCITY, replies::add);
    connection.queueToNextTransaction(() -> calls.add("next"));
    feedback.sender.synchronize(user, () -> calls.add("appended"), FeedbackOptions.APPEND);
    long last = connection.lastSynchronization;
    var event = new PacketSendEvent(user, WirePackets.createPlayPacket(Server.ENTITY_VELOCITY, 777));
    feedback.sender.doubleSynchronize(user, event, () -> calls.add("before"), () -> calls.add("after"),
      FeedbackOptions.COMPARE_BUNDLE);
    assertEquals(3, connection.feedback().pendingCount());
    var outside = readAcknowledgement();
    assertNull(channel.readOutbound());
    PacketEventBus.dispatch(outside);
    assertTrue(outside.isCancelled());
    assertTrue(calls.isEmpty());
    assertEquals(last, connection.lastSynchronization);
    PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, event.sendBefore().get(0)));
    assertEquals(List.of("next", "appended", "before"), calls);
    PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, event.sendAfter().get(0)));
    assertEquals(List.of("next", "appended", "before", "after"), calls);
    assertTrue(connection.transactionAppendMap().isEmpty());
    assertEquals(List.of(FeedbackPosition.PRE_BUNDLE, FeedbackPosition.BEFORE, FeedbackPosition.AFTER),
      replies.stream().map(FeedbackResult::position).toList());
    assertEquals(1, replies.stream().map(reply -> reply.context().groupId()).distinct().count());
    assertEquals(3, replies.stream().map(reply -> reply.context().key()).distinct().count());
    for (var reply : replies) {
      assertEquals(FeedbackTransport.PING, reply.context().transport());
      assertEquals(reply.position() != FeedbackPosition.PRE_BUNDLE,
        FeedbackOptions.matches(FeedbackOptions.IN_BUNDLE, reply.context().options()));
    }
    assertEquals(0, connection.feedback().pendingCount());
  }

  @Test
  void reportsOnceWithoutKickingWhenTickEndSeparatesTheTwoInsideReplies() throws Exception {
    var reports = captureBundleReports(true);
    var kicks = captureKicks();
    var callbacks = new ArrayList<String>();
    var event = new PacketSendEvent(user, WirePackets.createPlayPacket(Server.ENTITY_VELOCITY, 777));
    feedback.sender.doubleSynchronize(user, event, () -> callbacks.add("before"), () -> callbacks.add("after"),
      FeedbackOptions.COMPARE_BUNDLE);
    PacketEventBus.dispatch(readAcknowledgement());
    tickEnd();
    acknowledge(event.sendBefore().get(0));
    assertTrue(reports.isEmpty());
    tickEnd();
    tickEnd();
    assertTrue(reports.isEmpty());
    acknowledge(event.sendAfter().get(0));
    assertEquals(List.of(user.id()), reports);
    assertEquals(List.of("before", "after"), callbacks);
    assertEquals(0, user.meta().connection().feedback().pendingCount());
    PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, event.sendAfter().get(0)));
    assertEquals(1, reports.size());
    assertTrue(kicks.isEmpty());
  }

  @Test
  void ignoresTickEndsOutsideBundlesAndSkippedReplies() throws Exception {
    var reports = captureBundleReports(true);
    var kicks = captureKicks();
    var first = new PacketSendEvent(user, WirePackets.createPlayPacket(Server.UPDATE_HEALTH, 777));
    var next = new PacketSendEvent(user, WirePackets.createPlayPacket(Server.UPDATE_HEALTH, 777));
    feedback.sender.doubleSynchronize(user, first, () -> {}, () -> {});
    feedback.sender.doubleSynchronize(user, next, () -> {}, () -> {});
    tickEnd();
    acknowledge(first.sendBefore().get(0));
    tickEnd();
    // Both the first AFTER and the next BEFORE are emulated.
    acknowledge(next.sendAfter().get(0));
    tickEnd();
    PacketEventBus.dispatch(NativeFeedbackTestSupport.queueAcknowledgement(user, () -> {}));
    var velocity = new PacketSendEvent(user, WirePackets.createPlayPacket(Server.ENTITY_VELOCITY, 777));
    feedback.sender.doubleSynchronize(user, velocity, () -> {}, () -> {}, FeedbackOptions.COMPARE_BUNDLE);
    PacketEventBus.dispatch(readAcknowledgement());
    tickEnd();
    acknowledge(velocity.sendBefore().get(0));
    acknowledge(velocity.sendAfter().get(0));
    tickEnd();
    assertTrue(reports.isEmpty());
    assertTrue(kicks.isEmpty());
  }

  @Test
  void reportsSplitNonVelocityBundles() throws Exception {
    var reports = captureBundleReports(true);
    var kicks = captureKicks();
    splitHealthBundle();
    assertEquals(List.of(user.id()), reports);
    assertTrue(kicks.isEmpty());
  }

  @Test
  void disabledProtocolUsesTheFeedbackFaultKickSettingForSplitBundles() throws Exception {
    var reports = captureBundleReports(false);
    var kicks = captureKicks();
    boolean previous = FaultKicks.FEEDBACK_FAULTS;
    try {
      FaultKicks.FEEDBACK_FAULTS = false;
      splitHealthBundle();
      assertTrue(reports.isEmpty());
      assertTrue(kicks.isEmpty());

      FaultKicks.FEEDBACK_FAULTS = true;
      splitHealthBundle();
      assertTrue(reports.isEmpty());
      assertEquals(List.of("Bundled feedback crossed a client tick boundary"), kicks);
    } finally {
      FaultKicks.FEEDBACK_FAULTS = previous;
    }
  }

  private void splitHealthBundle() {
    var event = new PacketSendEvent(user, WirePackets.createPlayPacket(Server.UPDATE_HEALTH, 777));
    feedback.sender.doubleSynchronize(user, event, null, () -> {});
    acknowledge(event.sendBefore().get(0));
    tickEnd();
    acknowledge(event.sendAfter().get(0));
  }

  private List<UUID> captureBundleReports(boolean enabled) throws ReflectiveOperationException {
    var protocol = (Protocol) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(Protocol.class, Object.class.getConstructor()).newInstance();
    var flag = Check.class.getDeclaredField("enabled");
    flag.setAccessible(true);
    flag.setBoolean(protocol, enabled);
    feedback.registerCheck(protocol);
    return feedback.captureReports();
  }

  private List<String> captureKicks() {
    var kicks = new ArrayList<String>();
    User delegate = user;
    user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class}, (proxy, method, args) -> {
      if (method.getName().equals("kick")) {
        kicks.add((String) args[0]);
        return null;
      }
      return method.invoke(delegate, args);
    });
    return kicks;
  }

  private void tickEnd() {
    PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777)));
  }

  private void acknowledge(Packet request) {
    var reply = NativeFeedbackTestSupport.acknowledgement(user, request);
    PacketEventBus.dispatch(reply);
    assertTrue(reply.isCancelled());
  }

  @Test
  void anAlreadyOpenServerBundleCannotSupplyAnOutsideMeasurement() {
    var delimiter = WirePackets.createPlayPacket(Server.BUNDLE_DELIMITER, 777);
    binding.sendSilently(delimiter);
    assertEquals(Server.BUNDLE_DELIMITER, readRequest().type());
    var event = new PacketSendEvent(user, WirePackets.createPlayPacket(Server.ENTITY_VELOCITY, 777));
    feedback.sender.doubleSynchronize(user, event, () -> {}, () -> {}, FeedbackOptions.COMPARE_BUNDLE);
    assertNull(channel.readOutbound());
    assertEquals(2, user.meta().connection().feedback().pendingCount());
    assertEquals(FeedbackPosition.BEFORE, user.meta().connection().feedback().oldestPending().position());
    binding.sendSilently(delimiter);
    assertEquals(Server.BUNDLE_DELIMITER, readRequest().type());
    var next = new PacketSendEvent(user, WirePackets.createPlayPacket(Server.ENTITY_VELOCITY, 777));
    feedback.sender.doubleSynchronize(user, next, () -> {}, () -> {}, FeedbackOptions.COMPARE_BUNDLE);
    assertEquals(Server.PING, readRequest().type());
  }

  @Test
  void doubleSynchronizationStillQueuesBothRequestsWithoutABeforeCallback() {
    var event = new PacketSendEvent(user, WirePackets.createPlayPacket(Server.UPDATE_HEALTH, user.protocolVersion()));
    var positions = new ArrayList<FeedbackPosition>();
    user.meta().connection().feedback().onReply(result -> positions.add(result.position()));
    feedback.sender.doubleSynchronize(user, event, null, () -> {});
    PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, event.sendBefore().get(0)));
    PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, event.sendAfter().get(0)));
    assertEquals(List.of(FeedbackPosition.BEFORE, FeedbackPosition.AFTER), positions);
  }

  @Test
  void observationPreservesWireMutationFlagsAndUsesTheAlreadyDecodedExplosionMotion() {
    var stream = user.meta().connection().feedback();
    var queued = new ArrayList<FeedbackEvent>();
    stream.subscribe(new FeedbackSubscriber() {
      @Override public void queued(FeedbackEvent context) { queued.add(context); }
    });
    MutableEntityVelocityPacket velocity = WirePackets.createPlayPacket(Server.ENTITY_VELOCITY, user.protocolVersion());
    MutableExplosionPacket explosion = WirePackets.createPlayPacket(Server.EXPLOSION, user.protocolVersion());
    assertFalse(velocity.couldHaveBeenMutated());
    assertFalse(explosion.couldHaveBeenMutated());
    feedback.sender.synchronize(user, new PacketSendEvent(user, velocity), () -> {});
    feedback.sender.synchronize(user, new PacketSendEvent(user, explosion), () -> {});
    var knockback = new Motion(-0.2, 0.1, 0.3);
    feedback.sender.doubleSynchronize(user, new PacketSendEvent(user, explosion), knockback, () -> {}, () -> {});
    knockback.setMotionX(8);
    assertFalse(velocity.couldHaveBeenMutated());
    assertFalse(explosion.couldHaveBeenMutated());
    assertEquals(4, queued.size());
    assertEquals(FeedbackPosition.AFTER, queued.get(0).position());
    assertNotNull(queued.get(0).motion());
    assertNull(queued.get(1).motion());
    assertEquals(-0.2, queued.get(2).motion().motionX());
    assertEquals(-0.2, queued.get(3).motion().motionX());
    assertNull(queued.get(3).entityId());
  }

  @Test
  void disconnectAbandonsOnlyOutstandingRequestsWithoutRunningTheirCallbacks() {
    var stream = user.meta().connection().feedback();
    var results = new ArrayList<FeedbackResult>();
    var calls = new ArrayList<String>();
    stream.subscribe(new FeedbackSubscriber() {
      @Override public void resolved(FeedbackResult result) { results.add(result); }
    });
    stream.observe().includeEmulated().subscribe(result -> calls.add("reply"));
    PacketEventBus.dispatch(NativeFeedbackTestSupport.queueAcknowledgement(user, () -> calls.add("first")));
    NativeFeedbackTestSupport.queueAcknowledgement(user, () -> calls.add("second"));
    NativeFeedbackTestSupport.queueAcknowledgement(user, () -> calls.add("third"));
    user.unregister();
    stream.close();
    assertEquals(List.of("first", "reply"), calls);
    assertEquals(List.of(FeedbackStatus.ACKNOWLEDGED, FeedbackStatus.ABANDONED, FeedbackStatus.ABANDONED),
      results.stream().map(FeedbackResult::status).toList());
    assertEquals(List.of(0L, 1L, 2L), results.stream().map(result -> result.context().sequence()).toList());
    assertFalse(results.get(1).measured());
    assertTrue(Double.isNaN(results.get(2).rttMillis()));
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
      var results = new ArrayList<FeedbackResult>();
      var subscription = connection.feedback().onReply(results::add);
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
      subscription.close();
      assertEquals(2, results.size());
      for (var result : results) {
        assertEquals(FeedbackPosition.EXTERNAL, result.position());
        assertEquals(packet.type(), result.source());
        assertEquals(key, result.context().key());
        assertEquals(FeedbackTransport.of(generator), result.context().transport());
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
    var results = new ArrayList<FeedbackResult>();
    var measured = new ArrayList<FeedbackResult>();
    connection.feedback().onReply(measured::add);
    connection.feedback().observe().includeEmulated().subscribe(results::add);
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
    assertEquals(2, results.size());
    assertEquals(FeedbackPosition.STANDALONE, results.get(0).position());
    assertNull(results.get(0).source());
    assertEquals(FeedbackStatus.EMULATED, results.get(0).status());
    assertEquals(-1L, results.get(0).rttNanos());
    assertEquals(List.of(results.get(1)), measured);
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

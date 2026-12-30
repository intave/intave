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

package de.jpx3.intave.accessbackend;

import ac.intave.access.IntaveAccessor;
import ac.intave.access.check.Check;
import ac.intave.access.check.ViolationKey;
import ac.intave.access.event.EventHandler;
import ac.intave.access.event.IntaveCorrectionEvent;
import ac.intave.access.event.IntaveViolationEvent;
import ac.intave.access.player.UnknownPlayerException;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.accessbackend.player.PlayerAccessor;
import de.jpx3.intave.block.view.MockFullBlockStaticPlane;
import de.jpx3.intave.check.CheckService;
import de.jpx3.intave.check.CheckStatistics;
import de.jpx3.intave.check.combat.Autoclicker;
import de.jpx3.intave.check.combat.Macro;
import de.jpx3.intave.check.network.timer.TimerTestSupport;
import de.jpx3.intave.cloud.Cloud;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.command.TestCommandRegistration;
import de.jpx3.intave.config.ConfigSection;
import de.jpx3.intave.config.ConfigurationService;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.actionbar.ClickFeeder;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.packetperfect.MethodHandleSubscriptionExecutor;
import de.jpx3.intave.module.trustfactor.TrustFactorTestSupport;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.immutable.ArmSwing;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.client.ClientTickEndWirePacket;
import de.jpx3.intave.packet.wire.connection.HandshakeWirePacket;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static de.jpx3.intave.packet.contract.PacketType.Client.ARM_ANIMATION;
import static org.junit.jupiter.api.Assertions.*;

final class IntaveAccessServiceTest {
  private static final int PROTOCOL = 764;
  private NativeFeedbackTestSupport modules;
  private IntavePlugin previous;
  private IntaveAccessService service;
  private Autoclicker check;
  private User user;

  @BeforeEach
  void registerHost() throws ReflectiveOperationException {
    previous = IntavePlugin.singletonInstance();
    modules = new NativeFeedbackTestSupport();
    var plugin = TrustFactorTestSupport.pluginWithBundledSettings(modules);
    setPluginField(null, "singletonInstance", plugin);
    ConfigSection config = new ConfigSection();
    config.set("check.autoclicker.enabled", true);
    config.set("check.autoclicker.speed-limit.max-cps", 50);
    config.set("check.autoclicker.speed-limit.thresholds.10", List.of("kick %player%"));
    config.set("check.autoclicker.token", "private");
    config.set("check.macro.enabled", true);
    config.set("check.macro.thresholds.40", List.of("notify %player%"));
    config.set("check.macro.statistics.30", List.of("velocity %player%"));
    setPluginField(plugin, "configService", new ConfigurationService() {
      @Override
      public ConfigSection configuration() {
        return config;
      }
    });
    setPluginField(plugin, "cloud", new Cloud());
    var checks = new CheckService(plugin);
    setPluginField(plugin, "checkService", checks);
    check = new Autoclicker();
    checks.checks().add(check);
    checks.checks().add(new Macro());
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getLocation" -> new Location(null, 0, 64, 0);
      case "getEntityId" -> 42;
      case "isOnline" -> true;
      default -> null;
    });
    var blocks = new MockFullBlockStaticPlane();
    user = UserFactory.createTestUserFor(player, (current, method) -> switch (method) {
      case "blocks" -> blocks;
      case "protocolVersion" -> PROTOCOL;
      case "latency" -> 30;
      case "latencyJitter" -> 4;
      case "trustFactor" -> TrustFactor.GREEN;
      case "joined" -> 1234L;
      case "justJoined" -> false;
      default -> null;
    });
    UserRepository.manuallyRegisterUser(player, user);
    service = new IntaveAccessService(plugin);
    IntaveAccessor.register(service);
  }

  private static void setPluginField(IntavePlugin plugin, String name, Object value) throws ReflectiveOperationException {
    var field = IntavePlugin.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(plugin, value);
  }

  @AfterEach
  void unregisterHost() throws ReflectiveOperationException {
    if (service != null) {
      IntaveAccessor.unregister(service);
    }
    if (user != null) {
      UserRepository.unregisterUser(user.player());
    }
    setPluginField(null, "singletonInstance", previous);
    modules.close();
  }

  @Test
  void accessReactionsControlPreventionWithoutAddingViolationPoints() throws ReflectiveOperationException {
    var processor = new ViolationProcessor();
    var received = new ArrayList<IntaveViolationEvent>();
    service.events().register(new Object() {
      @EventHandler
      void onViolation(IntaveViolationEvent event) {
        received.add(event);
        event.suggestReaction(received.size() == 1
          ? IntaveViolationEvent.Reaction.INTERRUPT : IntaveViolationEvent.Reaction.IGNORE);
      }
    });
    var violation = Violation.builderFor(Autoclicker.class).forUser(user)
      .withMessage("clicked").withDetails("too fast").withVL(2.5).build();
    var server = Bukkit.class.getDeclaredField("server");
    server.setAccessible(true);
    var previousServer = Bukkit.getServer();
    try {
      server.set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
        (proxy, method, args) -> method.getName().equals("getPlayer") && user.id().equals(args[0]) ? user.player() : null));
      assertTrue(processor.processViolation(violation).shouldCounterThreat());
      assertFalse(processor.processViolation(violation).shouldCounterThreat());
    } finally {
      server.set(null, previousServer);
    }
    assertEquals(2, received.size());
    for (IntaveViolationEvent event : received) {
      assertEquals(user.id(), event.playerId());
      assertEquals(Check.AUTOCLICKER, event.checkEnum());
      assertEquals("clicked (too fast)", event.message());
      assertEquals(0.0, event.violationLevelBeforeViolation());
      assertEquals(2.5, event.addedViolationPoints());
    }
    assertEquals(0.0, service.player(user.id()).violationLevel(Check.AUTOCLICKER));
  }

  @Test
  void accessListenersResolvePlayersAndVetoCorrectionsUntilShutdown() {
    var api = IntaveAccessor.unsafeAccess();
    var received = new ArrayList<IntaveCorrectionEvent>();
    api.events().register(new Object() {
      @EventHandler
      void onCorrection(IntaveCorrectionEvent event) {
        received.add(event);
        event.setCancelled(true);
      }
    });
    var correction = Correction.forUnattributedMitigation().withType(CorrectionType.DAMAGE_REDUCTION)
      .withReason("combat").withDetails("reduced").build();
    var processor = Modules.correctionProcessor();
    assertFalse(processor.apply(user, correction, () -> fail("vetoed correction")));
    assertEquals(1, received.size());
    var event = received.getFirst();
    assertSame(api.player(user.id()), event.playerAccess());
    assertEquals("mitigation", event.checkName());
    assertEquals(ac.intave.access.event.CorrectionType.DAMAGE_REDUCTION, event.type());
    assertEquals("combat", event.reason());
    assertEquals("reduced", event.details());
    modules.events.disable();
    assertFalse(processor.processCorrection(user, correction).isCancelled());
    assertEquals(1, received.size());
  }

  @Test
  void exposesTrackedSessionsAndDropsDepartedPlayers() {
    var api = IntaveAccessor.access().orElseThrow();
    assertTrue(api.trackedPlayerIds().contains(user.id()));
    assertFalse(api.isCloudActive());
    assertTrue(api.snapshot().checks().containsKey(Check.AUTOCLICKER));
    var player = api.player(user.id());
    new ClickFeeder().clientSwingUpdate(user, (ArmSwing) WirePackets.createPlayPacket(ARM_ANIMATION, PROTOCOL));
    var snapshot = player.snapshot();
    assertEquals(user.id(), snapshot.id());
    assertEquals(Instant.ofEpochMilli(1234L), snapshot.joinedAt());
    assertEquals(PROTOCOL, snapshot.protocolVersion());
    assertEquals(TrustFactor.GREEN, snapshot.trustFactor());
    assertEquals(30, snapshot.latencyMillis());
    assertEquals(4, snapshot.jitterMillis());
    assertEquals(1, snapshot.clicksLastSecond());
    UserRepository.unregisterUser(user.player());
    assertFalse(api.trackedPlayerIds().contains(user.id()));
    assertTrue(api.findPlayer(user.id()).isEmpty());
    assertThrows(UnknownPlayerException.class, () -> api.player(user.id()));
  }

  @Test
  void reconnectWithSameIdGetsFreshStatisticsAndSubscribers() {
    var previousSession = user;
    var player = user.player();
    var first = service.player(user.id());
    var updates = new ArrayList<Integer>();
    first.connection().subscribe((ping, jitter) -> updates.add(ping));
    new ClickFeeder().clientSwingUpdate(user, (ArmSwing) WirePackets.createPlayPacket(ARM_ANIMATION, PROTOCOL));
    assertEquals(1, first.clicks().clicksLastSecond());

    UserRepository.unregisterUser(player);
    user = UserFactory.createTestUserFor(player, PROTOCOL);
    UserRepository.manuallyRegisterUser(player, user);
    var second = service.player(user.id());
    assertNotSame(first, second);
    assertSame(second, PlayerAccessor.of(user));
    assertEquals(0, second.clicks().clicksLastSecond());
    PlayerAccessor.of(user).connection().pushPingJitterUpdate(25, 3);
    assertTrue(updates.isEmpty());

    PlayerAccessor.of(previousSession).clicks().recordClick(System.currentTimeMillis());
    assertSame(second, service.player(user.id()));
    assertEquals(0, second.clicks().clicksLastSecond());
  }

  @Test
  void countsConnectionTrafficAcrossClientTicks() {
    var channel = new EmbeddedChannel();
    channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
    var player = service.player(user.id());
    var dispatcher = new MovementDispatcher();
    try (var binding = Binding.bind(channel)) {
      PlayerAccessor.of(user).connection().bind(binding);
      var handshake = new HandshakeWirePacket(PROTOCOL, "localhost", 25565, ConnectionState.STATUS);
      var data = Unpooled.buffer();
      WirePackets.encodePacket(ConnectionState.HANDSHAKING, handshake, PROTOCOL, data);
      channel.writeInbound(data);
      channel.writeInbound(Unpooled.buffer().writeByte(0));
      var response = Unpooled.buffer().writeByte(0);
      ByteBufStreamCodecs.VARINT_STRING.encode(response, "{}");
      channel.writeOutbound(response);
      dispatcher.receiveClientTickEnd(user, new ClientTickEndWirePacket());
      var snapshot = player.snapshot();
      assertEquals(2, snapshot.packetsFromClient());
      assertEquals(1, snapshot.packetsToClient());
      dispatcher.receiveClientTickEnd(user, new ClientTickEndWirePacket());
      assertEquals(2, player.connection().packetSentByClient());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void isolatesFailingSubscribers() {
    var player = service.player(user.id());
    var connection = PlayerAccessor.of(user).connection();
    var updates = new ArrayList<Integer>();
    player.connection().subscribe((ping, jitter) -> {
      updates.add(-1);
      throw new IllegalStateException("subscriber failure");
    });
    player.connection().subscribe((ping, jitter) -> updates.add(ping));
    connection.pushPingJitterUpdate(42, 3);
    connection.pushPingJitterUpdate(50, 8);
    assertEquals(List.of(-1, 42, 50), updates);
  }

  @Test
  void checkAndPlayerShareCanonicalLevelsAndImmutableSnapshots() {
    var id = user.id();
    var player = service.player(id);
    var alias = service.check("ClickSpeedLimiter");
    var key = ViolationKey.AUTOCLICKER_SPEED_LIMIT;
    alias.addViolationPoints(id, 12.5);
    assertEquals(12.5, player.violationLevel(key));
    assertEquals(Map.of(id, 12.5), service.topViolations(key, 1));
    var snapshot = player.violationLevels();
    assertThrows(UnsupportedOperationException.class, snapshot::clear);
    player.addViolationPoints(key, 1000);
    assertEquals(1000, alias.violationLevelOf(id));
    assertEquals(12.5, snapshot.get(key));
    assertThrows(IllegalArgumentException.class, () -> alias.addViolationPoints(id, Double.NaN));
    alias.resetViolationLevel(id);
    assertEquals(0, player.violationLevel(key));
    assertTrue(service.findCheck("unknown").isEmpty());
  }

  @Test
  void macroIsIndependentAndOldSpearSwapLookupsUseItsCommandsAndLevel() throws ReflectiveOperationException {
    var macro = service.check(Check.MACRO);
    var autoclicker = service.check(Check.AUTOCLICKER);
    assertTrue(service.snapshot().checks().containsKey(Check.MACRO));
    assertTrue(macro.enabled());
    try (var ignored = new TestCommandRegistration("intave")) {
      var commands = Map.of(40, List.of("notify %player%"));
      assertEquals(commands, macro.thresholds().commands());
      assertEquals(commands, autoclicker.commandsOf("spear-swap.thresholds"));
    }
    macro.addViolationPoints(user.id(), 3);
    assertEquals(3, service.player(user.id()).violationLevel(ViolationKey.MACRO_SPEAR_SWAP));
    assertEquals(3, autoclicker.violationLevelOf(user.id(), "spear-swap.thresholds"));
    assertEquals(0, autoclicker.violationLevelOf(user.id()));
    assertEquals(0, service.player(user.id()).violationLevel(ViolationKey.AUTOCLICKER_SPEED_LIMIT));
  }

  @Test
  void velocityStatisticsUseMacroCommandsAndKeepTimerLookupsWorking() throws ReflectiveOperationException {
    IntavePlugin.singletonInstance().checks().checks().add(new TimerTestSupport(System::nanoTime).timer);
    var timer = service.check(Check.TIMER);
    var macro = service.check(Check.MACRO);
    var player = service.player(user.id());
    try (var ignored = new TestCommandRegistration("intave")) {
      var commands = Map.of(30, List.of("velocity %player%"));
      assertEquals(commands, service.thresholds(ViolationKey.MACRO_STATISTICS).commands());
      assertEquals(commands, timer.commandsOf("statistics"));
    }

    timer.addViolationPoints(user.id(), "statistics", 3);
    assertEquals(3, player.violationLevel(ViolationKey.MACRO_STATISTICS));
    assertEquals(3, macro.violationLevelOf(user.id(), "statistics"));
    assertEquals(0, player.violationLevel(ViolationKey.MACRO_SPEAR_SWAP));
    assertEquals(0, timer.violationLevelOf(user.id()));
    assertEquals(0, player.violationLevel(ViolationKey.TIMER_MICROBLINK));
    macro.resetViolationLevel(user.id(), "statistics");
    assertEquals(0, timer.violationLevelOf(user.id(), "statistics"));
  }

  @Test
  void suppliesEffectiveSettingsCommandsAndRealHandlerTimings() throws ReflectiveOperationException {
    var access = service.check(Check.AUTOCLICKER);
    assertTrue(access.enabled());
    assertEquals(40, access.settings().get("speed-limit.max-cps", Integer.class).orElseThrow());
    assertFalse(access.settings().values().containsKey("token"));
    try (var ignored = new TestCommandRegistration("intave")) {
      assertEquals(Map.of(10, List.of("kick %player%")), service.thresholds(ViolationKey.AUTOCLICKER_SPEED_LIMIT).commands());
    }
    assertTrue(access.performance().isEmpty());
    access.addViolationPoints(user.id(), 1);
    var executor = new MethodHandleSubscriptionExecutor(Autoclicker.class.getMethod("receiveSwing", User.class, ArmSwing.class));
    executor.invoke(check, new PacketReceiveEvent(user, WirePackets.createPlayPacket(ARM_ANIMATION, PROTOCOL)), null);
    assertTrue(access.violationLevelOf(user.id()) < 1);
    assertEquals(1, access.performance().orElseThrow().executions());
    check.statisticApply(user, CheckStatistics::increaseTotal);
    assertEquals(1, access.statistics().totalProcesses());
  }
}

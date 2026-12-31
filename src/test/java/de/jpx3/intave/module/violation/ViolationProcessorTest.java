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

package de.jpx3.intave.module.violation;

import ac.intave.access.event.IntaveCommandExecutionEvent;
import ac.intave.access.player.trust.TrustFactor;
import ac.intave.cloud.protocol.packets.ServerboundViolation;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.config.ConfigSection;
import de.jpx3.intave.config.ConfigurationService;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.metric.ServerHealth;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.MessageChannelSubscriptions;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.user.meta.ViolationMetadata;
import net.md_5.bungee.api.chat.BaseComponent;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.LongFunction;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

final class ViolationProcessorTest {
  private final ViolationProcessor processor = new ViolationProcessor();
  private final ViolationMetadata data = new ViolationMetadata();

  private ConfigSection configure(IntavePlugin plugin) throws ReflectiveOperationException {
    var settings = new ConfigSection();
    var service = IntavePlugin.class.getDeclaredField("configService");
    service.setAccessible(true);
    service.set(plugin, new ConfigurationService() {
      @Override
      public ConfigSection configuration() {
        return settings;
      }
    });
    processor.setPlugin(plugin);
    return settings;
  }

  @Test
  void onlyEnabledExperimentalViolationsReachLocalProcessing() throws ReflectiveOperationException {
    var plugin = (IntavePlugin) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(IntavePlugin.class, Object.class.getConstructor()).newInstance();
    var settings = configure(plugin);
    var player = newPlayer();
    var experimental = Violation.builderFor(Protocol.class).forPlayer(player).withMessage("test").withVL(5)
      .appendFlags(Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES).experimental().build();
    assertTrue(experimental.flagSet(Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES));

    try (var modules = new NativeFeedbackTestSupport()) {
      var reports = modules.captureReports();
      processor.enable();
      assertFalse(processor.processViolation(experimental).shouldCounterThreat());
      assertTrue(reports.isEmpty());

      settings.set("use-experimental-detections", false);
      processor.enable();
      var ignored = processor.processViolation(experimental);
      assertTrue(ignored.completed());
      assertFalse(ignored.shouldCounterThreat());
      assertEquals(0, ignored.violationLevelAfter());
      assertTrue(ignored.commands().isEmpty());
      processor.processViolation(Violation.builderFor(Protocol.class).forPlayer(player).withMessage("test")
        .experiemental().build());
      assertTrue(reports.isEmpty());

      var ordinary = Violation.builderFor(Protocol.class).forPlayer(player).withMessage("test").withVL(5)
        .appendFlags(Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES).build();
      processor.processViolation(ordinary);
      assertEquals(List.of(player.getUniqueId()), reports);
      reports.clear();

      settings.set("use-experimental-detections", true);
      processor.enable();
      processor.processViolation(experimental);
      assertEquals(List.of(player.getUniqueId()), reports);
      try (var staff = new Viewer()) {
        staff.channels.toggle(MessageChannel.VIOLATION_FINE);
        assertEquals(List.of(staff.user), processor.verboseReceivers(player, ViolationContext.of(experimental)));
      }
    }
  }

  @Test
  void disabledExperimentalFlagsReachDiagnosticsAndCloudWithoutAddingPoints() throws ReflectiveOperationException {
    var tps = ServerHealth.class.getDeclaredField("tpsAccess");
    tps.setAccessible(true);
    var previousTps = tps.get(null);
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer(); var staff = new Viewer()) {
      tps.set(null, new double[]{20, 20, 20});
      var check = (Protocol) ReflectionFactory.getReflectionFactory()
        .newConstructorForSerialization(Protocol.class, Object.class.getConstructor()).newInstance();
      var enabled = Check.class.getDeclaredField("enabled");
      enabled.setAccessible(true);
      enabled.setBoolean(check, true);
      var name = Check.class.getDeclaredField("checkName");
      name.setAccessible(true);
      name.set(check, "Protocol");
      modules.registerCheck(check);
      var settings = configure(IntavePlugin.singletonInstance());
      settings.set("layout.verbose", "{message} {details} +{vladded} -> {vl}");
      var world = FakeWorldFactory.createWorld((method, args) -> method.equals("getName") ? "world" : null);
      var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, 0, 64, 0);
        default -> null;
      });
      var target = UserFactory.createTestUserFor(player, (owner, key) -> switch (key) {
        case "protocolVersion" -> 47;
        case "trustFactor" -> TrustFactor.DARK_RED;
        case "justJoined" -> false;
        case "latency", "latencyJitter" -> 0;
        default -> null;
      });
      var cloud = new ArrayList<ServerboundViolation>();
      var user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class}, (proxy, method, args) -> {
        if (method.getName().equals("transmitCloudPacket")) {
          cloud.add((ServerboundViolation) ((LongFunction<?>) args[0]).apply(1));
          return null;
        }
        return method.invoke(target, args);
      });
      UserRepository.manuallyRegisterUser(player, user);
      try {
        var metadata = user.meta().violationLevel();
        metadata.violationLevel.put("protocol", Map.of("thresholds", 3d));
        viewer.channels.toggle(MessageChannel.DIAGNOSTIC_FLAGS);
        viewer.channels.toggle(MessageChannel.VIOLATION_FINE);
        staff.channels.toggle(MessageChannel.VIOLATION_FINE);
        var flag = Violation.builderFor(Protocol.class).forUser(user).withMessage("test").withDetails("experimental")
          .withVL(5).appendFlags(Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES).experimental().build();
        var result = processor.processViolation(flag);
        assertTrue(result.completed());
        assertFalse(result.shouldCounterThreat());
        assertTrue(result.commands().isEmpty());
        assertEquals(0, metadata.detectionCounter);
        assertEquals(3d, metadata.violationLevel.get("protocol").get("thresholds"));
        assertEquals(List.of("test (experimental) +0.00 -> 3.00"), viewer.messages);
        assertTrue(staff.messages.isEmpty());
        assertEquals(1, cloud.size());
        assertTrue(cloud.get(0).experimental());
        assertEquals(5, cloud.get(0).addedViolationPoints());
        assertEquals(3, cloud.get(0).currentVL());

        var zero = Violation.builderFor(Protocol.class).forUser(user).withMessage("test").withVL(0).experimental().build();
        processor.processViolation(zero);
        assertEquals("test +0.00 -> 3.00", viewer.messages.get(1));
        viewer.allowedDiagnostics = false;
        processor.processViolation(flag);
        viewer.channels.toggle(MessageChannel.DIAGNOSTIC_FLAGS);
        processor.processViolation(flag);
        assertEquals(2, viewer.messages.size());
        assertTrue(staff.messages.isEmpty());
        assertEquals(4, cloud.size());
      } finally {
        UserRepository.unregisterUser(player);
      }
    } finally {
      tps.set(null, previousTps);
    }
  }

  @Test
  void flagDiagnosticsIncludeZeroAndBelowThresholdReportsOnlyForTheViewer() {
    Player target = FakePlayerFactory.createPlayer();
    try (var viewer = new Viewer(); var staff = new Viewer()) {
      staff.channels.toggle(MessageChannel.VIOLATION_FINE);
      viewer.channels.toggle(MessageChannel.DIAGNOSTIC_FLAGS);
      assertEquals(List.of(viewer.user), processor.verboseReceivers(target, report(0)));

      var detection = report(1);
      detection.setViolationLevelAfter(1);
      detection.setPreventionActivation(2);
      assertEquals(List.of(viewer.user), processor.verboseReceivers(target, detection));
      viewer.allowedDiagnostics = false;
      assertTrue(processor.verboseReceivers(target, detection).isEmpty());
      detection.setPreventionActivation(0);
      assertEquals(List.of(staff.user), processor.verboseReceivers(target, detection));
    }
  }

  @Test
  void flagDiagnosticsOverrideFiltersWithoutDuplicatesAndRestoreThemOnToggle() {
    Player target = FakePlayerFactory.createPlayer();
    var alwaysVisible = ViolationContext.of(Violation.builderFor(Protocol.class).forPlayer(target)
      .withMessage("test").withVL(0).setFlags(Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES).build());
    try (var viewer = new Viewer()) {
      viewer.channels.toggle(MessageChannel.VIOLATION_FINE);
      viewer.channels.toggle(MessageChannel.DIAGNOSTIC_FLAGS);
      assertEquals(List.of(viewer.user), processor.verboseReceivers(target, alwaysVisible));
      viewer.filter = player -> player != target;
      assertEquals(List.of(viewer.user), processor.verboseReceivers(target, alwaysVisible));
      viewer.channels.toggle(MessageChannel.DIAGNOSTIC_FLAGS);
      assertTrue(processor.verboseReceivers(target, alwaysVisible).isEmpty());
      viewer.filter = null;
      assertEquals(List.of(viewer.user), processor.verboseReceivers(target, alwaysVisible));
    }
  }

  private static Player newPlayer() {
    UUID id = UUID.randomUUID();
    return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getUniqueId" -> id;
        case "getEntityId" -> id.hashCode();
        case "equals" -> proxy == args[0];
        default -> throw new AssertionError(method);
      });
  }

  private static final class Viewer implements AutoCloseable {
    private final Player player = newPlayer();
    private final List<String> messages = new ArrayList<>();
    private boolean allowedDiagnostics = true;
    private Predicate<Player> filter;
    private final User user;
    private final MessageChannelSubscriptions channels;

    Viewer() {
      user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
        (proxy, method, args) -> switch (method.getName()) {
          case "player" -> player;
          case "language" -> Language.ENGLISH;
          case "sendRichMessage" -> {
            messages.add(((BaseComponent) args[0]).toPlainText());
            yield null;
          }
          case "receives" -> receives((MessageChannel) args[0]);
          case "channelPlayerConstraint" -> filter;
          case "equals" -> proxy == args[0];
          case "unregister" -> null;
          default -> throw new AssertionError(method);
        });
      channels = new MessageChannelSubscriptions(user);
      UserRepository.manuallyRegisterUser(player, user);
    }

    private boolean receives(MessageChannel channel) {
      return channels.active(channel) && (channel != MessageChannel.DIAGNOSTIC_FLAGS || allowedDiagnostics);
    }

    @Override
    public void close() {
      channels.unregister();
      UserRepository.unregisterUser(player);
    }
  }

  @Test
  void reportsAllAcceptedCommandsBeforeDispatchingAKick() throws ReflectiveOperationException {
    var executor = Synchronizer.class.getDeclaredField("synchronizationExecutor");
    executor.setAccessible(true);
    Object previous = executor.get(null);
    List<Runnable> scheduled = new ArrayList<>();
    List<String> actions = new ArrayList<>();
    try {
      executor.set(null, (Executor) scheduled::add);
      var cancelled = processor.new CommandBatch();
      var event = new IntaveCommandExecutionEvent(UUID.randomUUID(), "warn Alice", "physics", "test", "", 10, false);
      event.setCancelled(true);
      cancelled.add("warn %player%", event);
      cancelled.schedule((raw, command) -> fail(), command -> fail());
      assertTrue(scheduled.isEmpty());
      assertTrue(cancelled.accepted().isEmpty());

      var commands = processor.new CommandBatch();
      event.setCancelled(false);
      event.setCommand("kick Alice {log-id}");
      commands.add("kick %player% {log-id}", event);
      event.setCancelled(true);
      commands.add("ban %player%", event);
      event.setCancelled(false);
      event.setCommand("intave internals staffalert Alice");
      commands.add("warn %player%", event);
      commands.schedule(
        (raw, command) -> actions.add("report " + raw + " -> " + command),
        command -> actions.add("dispatch " + command)
      );
      event.setCommand("unrelated");
      assertEquals(List.of("kick Alice {log-id}", "intave internals staffalert Alice"), commands.accepted());
      assertEquals(1, scheduled.size());
      assertTrue(actions.isEmpty());
      scheduled.get(0).run();
      assertEquals(List.of(
        "report kick %player% {log-id} -> kick Alice No Log-Id",
        "report warn %player% -> intave internals staffalert Alice",
        "dispatch kick Alice No Log-Id",
        "dispatch intave internals staffalert Alice"
      ), actions);
    } finally {
      executor.set(null, previous);
    }
  }

  @Test
  void zeroPointReportsCannotAdvanceResetOrTriggerTheSpamLimit() {
    var diagnostic = report(0);
    data.detectionCounterReset = 10_000;
    data.detectionCounter = 301;
    for (int i = 0; i < 500; i++) {
      assertFalse(processor.exceedsSpamLimit(diagnostic, data, 11_000));
    }
    assertFalse(processor.exceedsSpamLimit(diagnostic, data, 21_000));
    assertEquals(301, data.detectionCounter);
    assertEquals(10_000, data.detectionCounterReset);
  }

  @Test
  void positiveReportsKeepTheExistingPostIncrementLimitAndTenSecondWindow() {
    var detection = report(0.5);
    for (int i = 0; i < 301; i++) {
      assertFalse(processor.exceedsSpamLimit(detection, data, 20_000));
    }
    assertFalse(processor.exceedsSpamLimit(report(1).complete(), data, 20_000));
    assertEquals(301, data.detectionCounter);
    assertTrue(processor.exceedsSpamLimit(detection, data, 30_000));
    assertFalse(processor.exceedsSpamLimit(detection, data, 30_001));
    assertEquals(1, data.detectionCounter);
  }

  private ViolationContext report(double points) {
    return ViolationContext.of(Violation.builderFor(Protocol.class)
      .forPlayer(FakePlayerFactory.createPlayer()).withMessage("test").withVL(points).build());
  }
}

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
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.config.ConfigSection;
import de.jpx3.intave.config.ConfigurationService;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.MessageChannelSubscriptions;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.ViolationMetadata;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

final class ViolationProcessorTest {
  private final ViolationProcessor processor = new ViolationProcessor();
  private final ViolationMetadata data = new ViolationMetadata();

  @Test
  void onlyEnabledExperimentalViolationsReachLocalProcessing() throws ReflectiveOperationException {
    var settings = new ConfigSection();
    var plugin = (IntavePlugin) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(IntavePlugin.class, Object.class.getConstructor()).newInstance();
    var service = IntavePlugin.class.getDeclaredField("configService");
    service.setAccessible(true);
    service.set(plugin, new ConfigurationService() {
      @Override
      public ConfigSection configuration() {
        return settings;
      }
    });
    processor.setPlugin(plugin);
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
    private boolean allowedDiagnostics = true;
    private Predicate<Player> filter;
    private final User user;
    private final MessageChannelSubscriptions channels;

    Viewer() {
      user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
        (proxy, method, args) -> switch (method.getName()) {
          case "player" -> player;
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

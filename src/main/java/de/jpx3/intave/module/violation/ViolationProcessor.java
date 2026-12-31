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
import ac.intave.access.event.IntaveViolationEvent;
import ac.intave.access.player.trust.TrustFactor;
import ac.intave.cloud.protocol.packets.ServerboundViolation;
import com.google.common.collect.Sets;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.accessbackend.AccessEventDispatcher;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckStatistics;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.metric.ServerHealth;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.violation.placeholder.DetailScope;
import de.jpx3.intave.module.violation.placeholder.ViolationPlaceholderContext;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.user.meta.ViolationMetadata;
import de.jpx3.intave.user.storage.LongTermViolationStorage;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.command.CommandMap;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static ac.intave.access.check.MitigationStrategy.SILENT;
import static de.jpx3.intave.math.MathHelper.formatDouble;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DONT_PROCESS_VIOSTAT;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.EXPERIMENTAL;

public final class ViolationProcessor extends Module {
  private ViolationVerboseMode verboseMode = ViolationVerboseMode.MITIGATED;
  private boolean useExperimentalDetections;
  private CommandMap commandMap;

  @Override
  public void enable() {
    Server server = Bukkit.getServer();
    try {
      // Older Bukkit interfaces expose this method only on the server implementation.
      commandMap = (CommandMap) server.getClass().getMethod("getCommandMap").invoke(server);
    } catch (ReflectiveOperationException ignored) {
      commandMap = null;
    }
    useExperimentalDetections = plugin.settings().getBoolean("use-experimental-detections");
    String verboseMode = plugin.settings().getString("logging.verbose-mode",
      plugin.settings().getString("logging.violation-output-mode", ViolationVerboseMode.MITIGATED.name()));

    try {
      this.verboseMode = ViolationVerboseMode.valueOf(verboseMode);
    } catch (Exception exception) {
      IntaveLogger.logger().warn("Invalid verbose mode '" + verboseMode + "' in settings. Using default value '" + this.verboseMode.name() + "'");
      this.verboseMode = ViolationVerboseMode.MITIGATED;
    }
  }

  private boolean diagnosticsOnly(Violation violation) {
    return !useExperimentalDetections && violation.flagSet(EXPERIMENTAL);
  }

  public ViolationContext processViolation(Violation violation) {
    ViolationContext violationContext = ViolationContext.of(violation);
    boolean diagnosticsOnly = diagnosticsOnly(violation);
    if (!diagnosticsOnly && !violation.findPlayer().isPresent()) {
      return violationContext.counterThreatBecause("Player is not present").complete();
    }
    User user = UserRepository.userOf(violation.playerId());
    if (diagnosticsOnly && (!user.hasPlayer() || user.justJoined())) {
      return violationContext.ignoreThreatBecause("Player just joined or is not reachable").complete();
    }
    if (user.trustFactor().atLeast(TrustFactor.BYPASS)) {
      return violationContext.ignoreThreatBecause("Player has the bypass trust-factor").complete();
    }
    Check check = violation.check();
    if (!check.enabled()) {
      return violationContext.ignoreThreatBecause("Check is disabled").complete();
    }
    String checkName = check.name().toLowerCase(Locale.ROOT);
    if (diagnosticsOnly) {
      double currentVL = user.meta().violationLevel().violationLevel
        .getOrDefault(checkName, Collections.emptyMap()).getOrDefault(violation.threshold(), 0d);
      sendViolationToCloud(user, violation, checkName, currentVL);
      if (!MessageChannel.DIAGNOSTIC_FLAGS.receivers().isEmpty()) {
        // Show the unchanged level without affecting the caller's prevention decision.
        ViolationContext display = ViolationContext.of(violation);
        display.setViolationLevelBefore(currentVL);
        display.setViolationLevelAfter(currentVL);
        broadcastVerbose(user.player(), display);
      }
      return violationContext.ignoreThreatBecause("Experimental detections are disabled").complete();
    }
    if (user.justJoined() || !user.hasPlayer()) {
      if (check.mitigationStrategy() == SILENT) {
        return violationContext.ignoreThreatBecause("Player just joined or is not reachable (silent mode)");
      } else {
        return violationContext.counterThreatBecause("Player just joined or is not reachable").complete();
      }
    }
    fillInVLContext(violationContext, user, checkName);
    processViolationEvent(violationContext);
    if (!violationContext.completed()) {
      check.onViolation(user);
    }
    if (exceedsSpamLimit(violationContext, user.meta().violationLevel(), System.currentTimeMillis())) {
      user.kick("You are sending too many packets :[");
    }
    processViolationStatistics(violationContext);
    processViolationVerbose(violationContext);
    if (!violationContext.completed()) {
      user.storageOf(LongTermViolationStorage.class).noteViolation(violationContext, user);
      sendViolationToCloud(user, violation, checkName, violationContext.violationLevelAfter());
    }
    processViolationLevelIncrease(violationContext);
    lookupThresholdCommands(violationContext);
    executeCommands(user, violationContext);
    if (!violationContext.completed() && violationContext.violationLevelPassedPreventionActivation()) {
      violationContext.counterThreatBecause("Activation prevention reached");
    }
    return violationContext.complete();
  }

  private void fillInVLContext(ViolationContext violationContext, User user, String checkName) {
    if (violationContext.completed()) {
      return;
    }
    Violation violation = violationContext.violation();
    String thresholdsKey = violation.threshold();
    double violationLevelAdded = violation.addedViolationPoints();
    double violationLevelBeforeViolation = user.meta().violationLevel().violationLevel
      .computeIfAbsent(checkName, s -> new ConcurrentHashMap<>()).computeIfAbsent(thresholdsKey, s -> 0d);
    double violationLevelAfterViolation = MathHelper.minmax(0, violationLevelBeforeViolation + violationLevelAdded, 1000);
    double preventionActivation = user.trustFactorSetting(checkName + ".prevention-activation");
    violationContext.setViolationLevelAfter(reducePrecision(violationLevelAfterViolation));
    violationContext.setViolationLevelBefore(reducePrecision(violationLevelBeforeViolation));
    violationContext.setPreventionActivation(reducePrecision(preventionActivation));
  }

  private static final double REDUCE_APPLIER = 1000d;

  private double reducePrecision(double input) {
    return Math.round(input * REDUCE_APPLIER) / REDUCE_APPLIER;
  }

  private void processViolationEvent(ViolationContext violationContext) {
    AccessEventDispatcher events = Modules.events();
    if (violationContext.completed() || !events.hasListeners(IntaveViolationEvent.class)) {
      return;
    }
    Violation violation = violationContext.violation();
    IntaveViolationEvent violationEvent = new IntaveViolationEvent(violation.playerId(),
      violation.check().name().toLowerCase(Locale.ROOT), violation.message(), violation.details(),
      violationContext.violationLevelBefore(), violationContext.violationLevelAfter());
    events.fire(violationEvent);
    if (violationEvent.isCancelled()) {
      IntaveViolationEvent.Reaction response = violationEvent.reaction();
      boolean counterThreat = response == IntaveViolationEvent.Reaction.INTERRUPT && violationContext.violationLevelPassedPreventionActivation();
      if (counterThreat) {
        violationContext.counterThreatBecause("Intave access requested it");
      } else {
        violationContext.ignoreThreatBecause("Intave access requested it");
      }
      violationContext.complete();
    }
  }

  boolean exceedsSpamLimit(ViolationContext context, ViolationMetadata data, long now) {
    if (context.completed() || context.violation().addedViolationPoints() == 0) {
      return false;
    }
    if (now - data.detectionCounterReset > 10_000) {
      data.detectionCounter = 0;
      data.detectionCounterReset = now;
    }
    return data.detectionCounter++ > 300;
  }

  private void processViolationStatistics(
    ViolationContext violationContext
  ) {
    if (violationContext.completed()) {
      return;
    }
    Violation violation = violationContext.violation();
    if (violation.flagSet(DONT_PROCESS_VIOSTAT)) {
      return;
    }
    Player player = violation.findPlayer().orElseThrow(IllegalStateException::new);
    User user = UserRepository.userOf(player);
    if (user.justJoined()) {
      return;
    }
    Check check = violation.check();
    check.statisticApply(user, CheckStatistics::increaseViolations);
  }

  private static final String LOGGER_MESSAGE_LAYOUT = "%s/%s %s %s(+%s -> %s on %s)";

  private void processViolationVerbose(ViolationContext violationContext) {
    if (violationContext.completed()) {
      return;
    }
    Violation violation = violationContext.violation();
    Player player = violation.findPlayer().orElseThrow(IllegalStateException::new);
    User user = UserRepository.userOf(player);
    String checkName = violation.check().name();
    broadcastVerbose(player, violationContext);
    // console output
    String trustFactor = user.trustFactor().name().toLowerCase().replace("_", "");
    String vlAdded = formatDouble((violationContext.violationLevelAfter() - violationContext.violationLevelBefore()), 2);
    String vlAfterViolation = formatDouble(violationContext.violationLevelAfter(), 2);
    String message = violation.message().trim();
    String details = violation.details().isEmpty() ? "" : "(" + violation.details().trim() + ")" + " ";
    String consoleMessage = String.format(
      LOGGER_MESSAGE_LAYOUT, player.getName(), trustFactor,
      message, details, vlAdded, vlAfterViolation, checkName
    );
    consoleMessage += " | TPS: " + ServerHealth.stringFormattedTick() + " Ping: " + user.latency() + "ms";
    plugin.logger().violation(consoleMessage);
  }

  private void sendViolationToCloud(User user, Violation violation, String checkName, double currentVL) {
    String threshold = violation.threshold();
    String message = violation.message();
    String details = violation.details();
    double addedViolationPoints = violation.addedViolationPoints();
    boolean experimental = violation.flagSet(EXPERIMENTAL);
    user.transmitCloudPacket(playerId -> new ServerboundViolation(
      playerId, checkName, threshold,
      message, details,
      addedViolationPoints,
      currentVL, experimental
    ));
  }

  private void processViolationLevelIncrease(ViolationContext violationContext) {
    if (violationContext.completed()) {
      return;
    }
    // bad fix
    try {
      Violation violation = violationContext.violation();
      Player player = violation.findPlayer().orElseThrow(IllegalStateException::new);
      String checkName = violation.check().name().toLowerCase(Locale.ROOT);
      String threshold = violation.threshold();
      double violationLevelAfter = violationContext.violationLevelAfter();
      violationMapOf(player).computeIfAbsent(checkName, s -> new ConcurrentHashMap<>()).put(threshold, violationLevelAfter);
    } catch (Exception ignored) {
    }
  }

  private void lookupThresholdCommands(ViolationContext violationContext) {
    if (violationContext.completed()) {
      return;
    }
    Violation violation = violationContext.violation();
    Check check = violation.check();
    String threshold = violation.threshold();
    double oldVl = violationContext.violationLevelBefore();
    double newVl = violationContext.violationLevelAfter();
    Map<Integer, List<String>> thresholds = check.configuration().settings().thresholdsBy(threshold);
    for (int i = (int) oldVl + 1; i <= newVl; i++) {
      List<String> commands = thresholds.get(i);
      if (commands != null) {
        commands.forEach(violationContext::addCommand);
        violationContext.setMeetsThresholds(true);
      }
    }
  }

  private void executeCommands(User user, ViolationContext violationContext) {
    if (violationContext.completed() || violationContext.commands().isEmpty()) {
      return;
    }
    Violation violation = violationContext.violation();
    Player player = user.player();
    String checkName = violation.check().name().toLowerCase(Locale.ROOT);
    String threshold = violation.threshold();
    String message = violation.message();
    String details = violation.details();
    double afterVL = violationContext.violationLevelAfter();
    AccessEventDispatcher events = Modules.events();
    CommandBatch commands = new CommandBatch();
    ViolationPlaceholderContext placeholderContext = violationContext.placeholder(DetailScope.FULL);
    for (String rawCommand : violationContext.commands()) {
      String executedCommand = MessageFormatter.resolveCommandReplacements(player, rawCommand, placeholderContext);
      IntaveCommandExecutionEvent event = new IntaveCommandExecutionEvent(
        violation.playerId(), executedCommand, checkName, message, details, afterVL, false);
      events.fire(event);
      commands.add(rawCommand, event);
    }
    violationContext.setCommands(commands.accepted());
    commands.schedule(
      (raw, resolved) -> plugin.cloud().reportCommandExecution(user, raw, resolved, checkName, threshold),
      this::dispatchCommand
    );
  }

  private void dispatchCommand(String command) {
    try {
      plugin.logger().commandExecution(command);
      Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
    } catch (RuntimeException exception) {
      // One failing command must not prevent the remaining commands from running.
      IntaveLogger.report("Failed to dispatch violation command", exception);
    }
  }

  final class CommandBatch {
    private final List<String> rawCommands = new ArrayList<>();
    private final List<String> accepted = new ArrayList<>();

    void add(String rawCommand, IntaveCommandExecutionEvent event) {
      if (!event.isCancelled()) {
        rawCommands.add(rawCommand);
        accepted.add(event.command());
      }
    }

    List<String> accepted() {
      return accepted;
    }

    void schedule(BiConsumer<String, String> report, Consumer<String> dispatch) {
      if (accepted.isEmpty()) {
        return;
      }
      Synchronizer.synchronizeGlobal(() -> {
        // Any command can synchronously log the player out, including the first one.
        List<String> resolved = new ArrayList<>(accepted.size());
        for (int i = 0; i < accepted.size(); i++) {
          String command = MessageFormatter.formatCommand(accepted.get(i), ViolationProcessor.this::isPluginCommand);
          report.accept(rawCommands.get(i), command);
          resolved.add(command);
        }
        resolved.forEach(dispatch);
      });
    }
  }

  private boolean isPluginCommand(String label) {
    return commandMap == null ? Bukkit.getPluginCommand(label) != null
      : commandMap.getCommand(label) instanceof PluginIdentifiableCommand;
  }

  public void broadcastVerbose(Player target, ViolationContext violationContext) {
    List<User> receivers = verboseReceivers(target, violationContext);
    if (receivers.isEmpty()) {
      return;
    }
    Violation violation = violationContext.violation();
    Map<Language, String> messages = new EnumMap<>(Language.class);
    for (User receiver : receivers) {
      String message = messages.computeIfAbsent(receiver.language(), language -> {
        ViolationPlaceholderContext context = violationContext.placeholder(DetailScope.FULL, language);
        return MessageFormatter.resolveVerboseMessage(target, violation.placeholder().merge(context), ViolationOutputMode.FINE, language);
      });
      receiver.sendRichMessage(verboseComponent(message, violation.granular()));
    }
  }

  List<User> verboseReceivers(Player target, ViolationContext context) {
    boolean normalVerbose = !diagnosticsOnly(context.violation())
      && (verboseMode.doVerbose(context) || context.violation().flagSet(DISPLAY_IN_ALL_VERBOSE_MODES));
    Set<Player> candidates = MessageChannel.DIAGNOSTIC_FLAGS.receivers();
    if (normalVerbose) {
      Set<Player> subscribers = MessageChannel.VIOLATION_FINE.receivers();
      candidates = candidates.isEmpty() ? subscribers : Sets.union(candidates, subscribers);
    }
    if (candidates.isEmpty()) {
      return Collections.emptyList();
    }
    List<User> receivers = new ArrayList<>();
    for (Player player : candidates) {
      User receiver = UserRepository.userOf(player);
      if (receiver.receives(MessageChannel.DIAGNOSTIC_FLAGS)) {
        receivers.add(receiver);
      } else if (normalVerbose && receiver.receives(MessageChannel.VIOLATION_FINE)) {
        Predicate<Player> constraint = receiver.channelPlayerConstraint(MessageChannel.VIOLATION_FINE);
        if (constraint == null || constraint.test(target)) {
          receivers.add(receiver);
        }
      }
    }
    return receivers;
  }

  private TextComponent verboseComponent(String message, Map<String, String> granularInfos) {
    TextComponent textComponent = new TextComponent(TextComponent.fromLegacyText(message));
    if (!granularInfos.isEmpty()) {
      textComponent.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, formatGranularInfos(granularInfos)));
    }
    return textComponent;
  }

  private BaseComponent[] formatGranularInfos(Map<String, String> granularInfos) {
    List<BaseComponent> components = new ArrayList<>();
    for (Map.Entry<String, String> entry : granularInfos.entrySet()) {
      TextComponent keyComponent = new TextComponent(entry.getKey().toUpperCase());
      keyComponent.setColor(ChatColor.RED);
      TextComponent valueComponent = new TextComponent(entry.getValue());
      valueComponent.setColor(ChatColor.GRAY);
      TextComponent spaceComponent = new TextComponent(": ");
      spaceComponent.setColor(ChatColor.GRAY);
      components.add(keyComponent);
      components.add(spaceComponent);
      components.add(valueComponent);
      components.add(new TextComponent("\n"));
    }
    // remove last newline
    if (!components.isEmpty()) {
      components.remove(components.size() - 1);
    }
    return components.toArray(new BaseComponent[0]);
  }

  private Map<String, Map<String, Double>> violationMapOf(Player player) {
    return UserRepository.userOf(player).meta().violationLevel().violationLevel;
  }

  public ViolationVerboseMode verboseMode() {
    return verboseMode;
  }
}

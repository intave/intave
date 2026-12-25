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

import ac.intave.cloud.protocol.packets.ServerboundViolation;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.access.check.event.IntaveCommandExecutionEvent;
import de.jpx3.intave.access.check.event.IntaveViolationEvent;
import de.jpx3.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckStatistics;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.metric.ServerHealth;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.violation.placeholder.PlaceholderContext;
import de.jpx3.intave.module.violation.placeholder.ViolationPlaceholderContext;
import de.jpx3.intave.module.violation.placeholder.ViolationPlaceholderContext.DetailScope;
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
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static de.jpx3.intave.access.check.MitigationStrategy.SILENT;
import static de.jpx3.intave.math.MathHelper.formatDouble;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DONT_PROCESS_VIOSTAT;

public final class ViolationProcessor extends Module {
  private ViolationVerboseMode verboseMode;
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
    String verboseMode = plugin.settings().getString("logging.verbose-mode",
      plugin.settings().getString("logging.violation-output-mode", ViolationVerboseMode.MITIGATED.name()));

    try {
      this.verboseMode = ViolationVerboseMode.valueOf(verboseMode);
    } catch (Exception exception) {
      IntaveLogger.logger().warn("Invalid verbose mode '" + verboseMode + "' in settings. Using default value '" + this.verboseMode.name() + "'");
      this.verboseMode = ViolationVerboseMode.MITIGATED;
    }
  }

  public ViolationContext processViolation(Violation violation) {
    ViolationContext violationContext = ViolationContext.of(violation);
    Optional<Player> playerSearch = violation.findPlayer();
    if (!playerSearch.isPresent()) {
      return violationContext.counterThreatBecause("Player is not present").complete();
    }
    Player player = playerSearch.get();
    User user = UserRepository.userOf(player);
    if (user.trustFactor().atLeast(TrustFactor.BYPASS)) {
      return violationContext.ignoreThreatBecause("Player has the bypass trust-factor").complete();
    }
    Check check = violation.check();
    if (!check.enabled()) {
      return violationContext.ignoreThreatBecause("Check is disabled").complete();
    }
    if (user.justJoined() || !user.hasPlayer()) {
      if (violation.check().mitigationStrategy() == SILENT) {
        return violationContext.ignoreThreatBecause("Player just joined or is not reachable (silent mode)");
      } else {
        return violationContext.counterThreatBecause("Player just joined or is not reachable").complete();
      }
    }
    fillInVLContext(violationContext);
    processViolationEvent(violationContext);
    if (!violationContext.completed()) {
      check.onViolation(user);
    }
    if (exceedsSpamLimit(violationContext, user.meta().violationLevel(), System.currentTimeMillis())) {
      user.kick("You are sending too many packets :[");
    }
    processViolationStatistics(violationContext);
    processViolationVerbose(violationContext);
    forwardViolationToAnalytics(violationContext);
    processViolationLevelIncrease(violationContext);
    lookupThresholdCommands(violationContext);
    executeCommands(user, violationContext);
    if (!violationContext.completed() && violationContext.violationLevelPassedPreventionActivation()) {
      violationContext.counterThreatBecause("Activation prevention reached");
    }
    return violationContext.complete();
  }

  private void fillInVLContext(
    ViolationContext violationContext
  ) {
    if (violationContext.completed()) {
      return;
    }
    Violation violation = violationContext.violation();
    Player player = violation.findPlayer().orElseThrow(IllegalStateException::new);
    String checkName = violation.check().name().toLowerCase(Locale.ROOT);
    String thresholdsKey = violation.threshold();
    double violationLevelAdded = violation.addedViolationPoints();
    double violationLevelBeforeViolation = violationMapOf(player).computeIfAbsent(checkName, s -> new HashMap<>()).computeIfAbsent(thresholdsKey, s -> 0d);
    double violationLevelAfterViolation = MathHelper.minmax(0, violationLevelBeforeViolation + violationLevelAdded, 1000);
    double preventionActivation = resolvePreventionActivationThreshold(checkName, player);
    violationContext.setViolationLevelAfter(reducePrecision(violationLevelAfterViolation));
    violationContext.setViolationLevelBefore(reducePrecision(violationLevelBeforeViolation));
    violationContext.setPreventionActivation(reducePrecision(preventionActivation));
  }

  private static final double REDUCE_APPLIER = 1000d;

  private double reducePrecision(double input) {
    return Math.round(input * REDUCE_APPLIER) / REDUCE_APPLIER;
  }

  private void processViolationEvent(
    ViolationContext violationContext
  ) {
    if (violationContext.completed()) {
      return;
    }
    Violation violation = violationContext.violation();
    Player player = violation.findPlayer().orElseThrow(IllegalStateException::new);
    String checkName = violation.check().name().toLowerCase(Locale.ROOT);
    String message = violation.message();
    String details = violation.details();
    double oldVl = violationContext.violationLevelBefore();
    double newVl = violationContext.violationLevelAfter();
    IntaveViolationEvent violationEvent = Modules.eventInvoker().invokeEvent(
      IntaveViolationEvent.class,
      event -> event.copy(player, checkName, message, details, oldVl, newVl)
    );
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
    // default verbose

//    boolean doVerbose = false;

//    switch (verboseMode) {
//      case ALL:
//        doVerbose = true;
//        break;
//      case MITIGATED:
//        doVerbose = violationContext.violationLevelPassedPreventionActivation();
//        break;
//      case SELECTED:
//        doVerbose = violationContext.violationLevelPassedPreventionActivation() && SELECTED_CHECKS.contains(checkName);
//        break;
//    }
    if (verboseMode.doVerbose(violationContext) || violation.flagSet(DISPLAY_IN_ALL_VERBOSE_MODES)) {
      broadcastVerbose(player, violationContext);
    }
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

  private void forwardViolationToAnalytics(ViolationContext violationContext) {
    if (violationContext.completed()) {
      return;
    }
    Violation violation = violationContext.violation();
    Player player = violation.findPlayer().orElseThrow(IllegalStateException::new);
    User user = UserRepository.userOf(player);
    LongTermViolationStorage violationStorage = user.storageOf(LongTermViolationStorage.class);
    violationStorage.noteViolation(violationContext, user);
    String checkName = violation.check().name().toLowerCase(Locale.ROOT);
    String threshold = violation.threshold();
    String message = violation.message();
    String details = violation.details();
    double addedViolationPoints = violation.addedViolationPoints();
    double currentViolationLevel = violationContext.violationLevelAfter();
    user.transmitCloudPacket(playerId -> new ServerboundViolation(
      playerId, checkName, threshold,
      message, details,
      addedViolationPoints,
      currentViolationLevel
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
      violationMapOf(player).computeIfAbsent(checkName, s -> new HashMap<>()).put(threshold, violationLevelAfter);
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
    CommandBatch commands = new CommandBatch();
    ViolationPlaceholderContext placeholderContext = violationContext.placeholder(DetailScope.FULL);
    for (String rawCommand : violationContext.commands()) {
      String executedCommand = MessageFormatter.resolveCommandReplacements(player, rawCommand, placeholderContext);
      IntaveCommandExecutionEvent commandTriggerEvent = Modules.eventInvoker().invokeEvent(
        IntaveCommandExecutionEvent.class,
        event -> event.copy(player, executedCommand, checkName, message, details, afterVL, false)
      );
      commands.add(rawCommand, commandTriggerEvent);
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
        // The event instance is reused for the next command.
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

  private static final List<MessageChannel> VERBOSE_MESSAGE_CHANNELS =
    Arrays.asList(MessageChannel.VIOLATION_FINE/*, MessageChannel.VIOLATION_SIMPLE*/);

  public void broadcastVerbose(Player target, ViolationContext violationContext) {
    for (MessageChannel verboseMessageChannel : VERBOSE_MESSAGE_CHANNELS) {
      Collection<Player> receivers = verboseMessageChannel.receivers();
      if (receivers.isEmpty()) {
        return;
      }
      PlaceholderContext violationPlaceholder = violationContext.violation().placeholder();
      Map<String, String> granular = violationContext.violation().granular();
      ViolationOutputMode mode = verboseMessageChannel == MessageChannel.VIOLATION_SIMPLE ? ViolationOutputMode.SIMPLE : ViolationOutputMode.FINE;
      Map<Language, String> messages = new EnumMap<>(Language.class);
      for (Player receiver : receivers) {
        User receiverUser = UserRepository.userOf(receiver);
        if (!receiverUser.receives(verboseMessageChannel)) {
          continue;
        }
        Predicate<Player> constraint = receiverUser.channelPlayerConstraint(verboseMessageChannel);
        if (constraint == null || constraint.test(target)) {
          String message = messages.computeIfAbsent(receiverUser.language(), language -> {
            ViolationPlaceholderContext context = violationContext.placeholder(DetailScope.FULL, language);
            return MessageFormatter.resolveVerboseMessage(target, violationPlaceholder.merge(context), mode, language);
          });
          receiverUser.sendRichMessage(verboseComponent(message, granular));
        }
      }
    }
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

  private double resolvePreventionActivationThreshold(String checkName, Player player) {
    return plugin.trustFactorService().trustFactorSetting(checkName + ".prevention-activation", player);
  }

  public ViolationVerboseMode verboseMode() {
    return verboseMode;
  }
}

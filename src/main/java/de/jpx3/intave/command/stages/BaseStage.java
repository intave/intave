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

package de.jpx3.intave.command.stages;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.access.check.Check;
import de.jpx3.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.command.CommandStage;
import de.jpx3.intave.command.Forward;
import de.jpx3.intave.command.Optional;
import de.jpx3.intave.command.SubCommand;
import de.jpx3.intave.user.i18n.MessageRecipient;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.actionbar.ActionBarDisplayer;
import de.jpx3.intave.module.actionbar.DisplayType;
import de.jpx3.intave.module.debug.PacketTrafficSort;
import de.jpx3.intave.module.test.PhysicsTestRecorder;
import de.jpx3.intave.module.tracker.player.PlayerHandTracker;
import de.jpx3.intave.module.violation.ViolationVerboseMode;
import de.jpx3.intave.player.ActionBar;
import de.jpx3.intave.player.ProfileLookup;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import de.jpx3.intave.user.storage.LongTermViolationStorage;
import de.jpx3.intave.user.storage.PlaytimeStorage;
import de.jpx3.intave.user.storage.StorageViolationEvent;
import de.jpx3.intave.user.storage.StorageViolationEvents;
import de.jpx3.intave.version.DurationTranslator;
import de.jpx3.intave.version.IntaveVersion;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;

import static de.jpx3.intave.user.permission.IntavePermissions.ALERT_RECEIVE;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_CPS;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DEBUG;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_RECORD;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_VIEW;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_HISTORY;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_INFO;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_VERSION;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_VIOLATIONS;

public final class BaseStage extends CommandStage {
  private static BaseStage singletonInstance;

  private BaseStage() {
    super(null, "/intave");
  }

  @SubCommand(
    selectors = "alerts",
    description = "help.alerts",
    permission = ALERT_RECEIVE
  )
  public void alerts(User user) {
    user.toggleReceive(MessageChannel.ALERTS);
    user.sendTranslatedMessage(user.receives(MessageChannel.ALERTS) ? "alerts.on" : "alerts.off");
  }

/*
  @SubCommand(
    selectors = "violations",
    usage = "<player...>",
    description = "Toggle simple violation messages",
    permission = "intave.command.verbose"
  )
  public void violationCommand(User user, @Optional Player[] selectedPlayers) {
    Player player = user.player();
    if (user.receives(MessageChannel.VIOLATION_FINE)) {
      user.toggleReceive(MessageChannel.VIOLATION_FINE);
      player.sendMessage(IntavePlugin.prefix() + "You are " + ChatColor.RED + "no longer " + IntavePlugin.defaultColor() + "receiving fine violation messages");
    }

    boolean receivesSimple = user.receives(MessageChannel.VIOLATION_SIMPLE);

    if (user.receives(MessageChannel.VIOLATION_SIMPLE)) {
      if (selectedPlayers != null && !user.hasChannelConstraint(MessageChannel.VIOLATION_SIMPLE)) {
        List<UUID> uniqueIds = Arrays.stream(selectedPlayers).map(Entity::getUniqueId).distinct().collect(Collectors.toList());
        user.setChannelConstraint(MessageChannel.VIOLATION_SIMPLE, player1 -> uniqueIds.contains(player1.getUniqueId()));
        String names = ChatColor.RED + describePlayerList(Arrays.stream(selectedPlayers).map(Entity::getName).map(s -> ChatColor.RED + s).collect(Collectors.toList()));
        player.sendMessage(IntavePlugin.prefix() + "You have specified simple violation messages to " + names);
        return;
      }
    }

    user.toggleReceive(MessageChannel.VIOLATION_SIMPLE);
    user.removeChannelConstraint(MessageChannel.VIOLATION_SIMPLE);

    if (receivesSimple) {
      player.sendMessage(IntavePlugin.prefix() + "You are " + ChatColor.RED + "no longer " + IntavePlugin.defaultColor() + "receiving simple violation messages");
    } else {
      if (selectedPlayers == null) {
        String target = ChatColor.RED + "everyone";
        player.sendMessage(IntavePlugin.prefix() + "You are " + ChatColor.GREEN + "now " + IntavePlugin.defaultColor() + "receiving simple violation messages for " + target);
      } else {
        List<UUID> uniqueIds = Arrays.stream(selectedPlayers).map(Entity::getUniqueId).distinct().collect(Collectors.toList());
        user.setChannelConstraint(MessageChannel.VIOLATION_SIMPLE, player1 -> uniqueIds.contains(player1.getUniqueId()));
        String names = ChatColor.RED + describePlayerList(Arrays.stream(selectedPlayers).map(Entity::getName).map(s -> ChatColor.RED + s).collect(Collectors.toList()));
        player.sendMessage(IntavePlugin.prefix() + "You are " + ChatColor.GREEN + "now" + IntavePlugin.defaultColor() + " receiving simple violation messages for " + names);
      }
    }
  }*/

  @SubCommand(
    selectors = "verbose",
    usage = "usage.players",
    description = "help.verbose",
    permission = COMMAND_VIOLATIONS
  )
  public void verboseCommand(User user, @Optional Player[] selectedPlayers) {
    if (user.receives(MessageChannel.VIOLATION_SIMPLE)) {
      user.toggleReceive(MessageChannel.VIOLATION_SIMPLE);
      user.sendTranslatedMessage("verbose.simple.off");
    }

    boolean enabled = user.receives(MessageChannel.VIOLATION_FINE);
    boolean filterOnly = enabled && selectedPlayers != null && !user.hasChannelConstraint(MessageChannel.VIOLATION_FINE);
    if (!filterOnly) {
      user.toggleReceive(MessageChannel.VIOLATION_FINE);
      user.removeChannelConstraint(MessageChannel.VIOLATION_FINE);
      if (enabled) {
        user.sendTranslatedMessage("verbose.off");
        return;
      }
    }

    if (selectedPlayers == null) {
      user.sendTranslatedMessage("verbose.all");
      return;
    }
    List<UUID> uniqueIds = Arrays.stream(selectedPlayers).map(Entity::getUniqueId).distinct().collect(Collectors.toList());
    user.setChannelConstraint(MessageChannel.VIOLATION_FINE, player -> uniqueIds.contains(player.getUniqueId()));
    String names = describePlayerList(user, selectedPlayers);
    if (filterOnly) {
      ViolationVerboseMode mode = Modules.violationProcessor().verboseMode();
      String modeName = user.translation("verbose.mode." + mode.name().toLowerCase(Locale.ROOT));
      user.sendTranslatedMessage("verbose.filter", modeName, names);
    } else {
      user.sendTranslatedMessage("verbose.players", names);
    }
  }

  private static String describePlayerList(User user, Player[] players) {
    if (players.length == 0) return IntavePlugin.defaultColor() + user.translation("verbose.nobody");
    if (players.length == 1) return ChatColor.RED + players[0].getName();
    String color = IntavePlugin.defaultColor();
    String names = Arrays.stream(players, 0, players.length - 1)
      .map(player -> ChatColor.RED + player.getName()).collect(Collectors.joining(color + ", "));
    return user.translation("list.and", names + color, ChatColor.RED + players[players.length - 1].getName());
  }

  @SubCommand(
    selectors = "debug",
    usage = "usage.debug",
    description = "help.debug",
    permission = COMMAND_DEBUG
  )
  public void debug(User user, DebugType type, @Optional PacketTrafficSort sort) {
    if (sort == null) {
      debug(user, type);
    } else if (type != DebugType.PACKETS) {
      user.sendTranslatedMessage("debug.sort");
    } else {
      if (!user.receives(type.channel)) debug(user, type);
      if (user.receives(type.channel)) Modules.debugBoxes().sortPacketTraffic(user, sort);
    }
  }

  public void debug(User user, DebugType type) {
    boolean receivesDebug = user.receives(type.channel);
    if (type == DebugType.INPUT && !receivesDebug && user.protocolVersion() < ProtocolMetadata.VER_1_21_2) {
      user.sendTranslatedMessage("debug.input.version");
      return;
    }
    if (type.displayPanel != null && !receivesDebug && user.protocolVersion() < ProtocolMetadata.VER_1_19_4) {
      user.sendTranslatedMessage("debug.panel.version", user.translation(type.displayPanel));
      return;
    }

    user.toggleReceive(type.channel);
    user.removeChannelConstraint(type.channel);

    String cleanType = type.name().toLowerCase(Locale.ROOT).replace("_", " ");
    if (receivesDebug) {
      Modules.debugBoxes().channelDisabled(user, type.channel);
      if (type == DebugType.ACTIONS) {
        user.sendTranslatedMessage("debug.actions.off");
        return;
      }
      if (type == DebugType.POSITION) {
        if (user.protocolVersion() < ProtocolMetadata.VER_1_19_4) ActionBar.sendActionBar(user, "");
        user.sendTranslatedMessage("debug.position.off");
        return;
      }
      if (type == DebugType.REACH) {
        user.sendTranslatedMessage("debug.reach.off");
        return;
      }
      if (type == DebugType.HITBOX_CHANGES) {
        user.sendTranslatedMessage("debug.hitbox.off");
        return;
      }
      user.sendTranslatedMessage("debug.off", cleanType);
    } else if (type == DebugType.ACTIONS) {
      user.sendTranslatedMessage(user.protocolVersion() >= ProtocolMetadata.VER_1_19_4 ? "debug.actions" : "debug.actions.chat");
    } else if (type == DebugType.POSITION) {
      user.sendTranslatedMessage(user.protocolVersion() >= ProtocolMetadata.VER_1_19_4 ? "debug.position" : "debug.position.chat");
    } else if (type == DebugType.REACH) {
      user.sendTranslatedMessage(user.protocolVersion() >= ProtocolMetadata.VER_1_19_4 ? "debug.reach.panel" : "debug.reach");
    } else if (type == DebugType.CHUNKS) {
      user.sendTranslatedMessage("debug.chunks");
    } else if (type == DebugType.PING) {
      user.sendTranslatedMessage("debug.ping");
    } else if (type == DebugType.PACKETS) {
      user.sendTranslatedMessage("debug.packets");
    } else if (type == DebugType.INPUT) {
      user.sendTranslatedMessage("debug.input");
    } else if (type == DebugType.INVENTORY && user.protocolVersion() >= ProtocolMetadata.VER_1_19_4) {
      user.sendTranslatedMessage("debug.inventory");
    } else if (type == DebugType.BLOCK_CACHE && user.protocolVersion() >= ProtocolMetadata.VER_1_19_4) {
      user.sendTranslatedMessage("debug.cache");
    } else if (type == DebugType.BLOCK) {
      user.sendTranslatedMessage(user.protocolVersion() >= ProtocolMetadata.VER_1_19_4 ? "debug.block" : "debug.block.chat");
    } else if (type == DebugType.ENTITY) {
      user.sendTranslatedMessage(user.protocolVersion() >= ProtocolMetadata.VER_1_19_4 ? "debug.entity" : "debug.entity.chat");
    } else if (type == DebugType.HITBOX_CHANGES) {
      user.sendTranslatedMessage("debug.hitbox");
    } else if (type == DebugType.WATER) {
      user.sendTranslatedMessage("debug.water");
    } else if (type == DebugType.COOLDOWN) {
      user.sendTranslatedMessage("debug.cooldown");
      user.meta().inventory().playerInventory().cooldownSnapshot().forEach((group, ticks) ->
        PlayerHandTracker.sendCooldownDebug(user, group, ticks));
    } else {
      user.sendTranslatedMessage("debug.on", cleanType);
    }
  }

  public enum DebugType {
    TELEPORT(MessageChannel.DEBUG_TELEPORT),
    MOUNTS(MessageChannel.DEBUG_MOUNTS),
    INVENTORY(MessageChannel.DEBUG_INVENTORY),
    ITEM_USE(MessageChannel.DEBUG_ITEM_USE),
    BLOCK_CACHE(MessageChannel.DEBUG_BLOCK_CACHE),
    CHUNKS(MessageChannel.DEBUG_CHUNKS, "panel.chunks"),
    PING(MessageChannel.DEBUG_PING, "panel.ping"),
    PACKETS(MessageChannel.DEBUG_PACKETS, "panel.packets"),
    POSITION(MessageChannel.DEBUG_POSITION),
    REACH(MessageChannel.DEBUG_REACH),
    PACKET_HOLD(MessageChannel.DEBUG_PACKET_HOLD),
    COLLISIONS(MessageChannel.DEBUG_COLLISIONS),
    WATER(MessageChannel.DEBUG_WATER),
    BLOCK(MessageChannel.DEBUG_BLOCK),
    ENTITY(MessageChannel.DEBUG_ENTITY),
    NERFS(MessageChannel.DEBUG_NERFS),
    HITBOXES(MessageChannel.DEBUG_HITBOXES),
    HITBOX(MessageChannel.DEBUG_HITBOX),
    HITBOX_CHANGES(MessageChannel.DEBUG_HITBOX_CHANGES, "panel.hitbox"),
    HITRAY(MessageChannel.DEBUG_HITRAY),
    MOVEMENT(MessageChannel.DEBUG_MOVEMENT),
    MOTION(MessageChannel.DEBUG_MOTION),
    INPUT(MessageChannel.DEBUG_INPUT),
    CLOUD_PACKETS(MessageChannel.DEBUG_CLOUD_PACKETS),
    ACTIONS(MessageChannel.DEBUG_PLAYER_ACTIONS),
    COOLDOWN(MessageChannel.DEBUG_COOLDOWN),

    ;

    private final MessageChannel channel;
    private final String displayPanel;

    DebugType(MessageChannel channel) {
      this(channel, null);
    }

    DebugType(MessageChannel channel, String displayPanel) {
      this.channel = channel;
      this.displayPanel = displayPanel;
    }
  }

  @SubCommand(
    selectors = {"cps", "clicks"},
    permission = COMMAND_CPS,
    usage = "usage.optionalPlayers",
    description = "help.cps"
  )
  public void cpsCommand(User user, @Optional Player selectedPlayer) {
    Player player = user.player();

    if (selectedPlayer == null) {
      selectedPlayer = player;
    }

    ActionBarDisplayer actionBar = Modules.actionBar();

    if (actionBar.inSubscription(user)) {
//      boolean isSameActionTarget = Objects.equals(user.actionTarget(), selectedPlayer.getUniqueId());
//      if (isSameActionTarget) {
//      }
      actionBar.unsubscribe(user);
      user.sendTranslatedMessage("cps.off", selectedPlayer.getName());
      return;
    }

    actionBar.subscribe(user, UserRepository.userOf(selectedPlayer), DisplayType.CLICKS);
    user.sendTranslatedMessage("cps.on", selectedPlayer.getName());
  }

  @SubCommand(selectors = "dump", description = "help.dump", permission = COMMAND_DIAGNOSTICS_VIEW)
  public void dump(MessageRecipient sender) {
    String playerVersion = "";
    if (sender instanceof User) {
      ProtocolMetadata protocol = ((User) sender).meta().protocol();
      playerVersion = protocol.versionString() + "@" + protocol.protocolVersion();
      sender.sendTranslatedMessage("dump.player", playerVersion);
    } else {
      sender.sendMessage(ChatColor.GRAY + "Run this command in-game to display client version");
    }
    String intaveVersion = IntavePlugin.fullVersion();
    String serverVersion = Bukkit.getName() + "@" + Bukkit.getVersion();
    sender.sendTranslatedMessage("dump.server", serverVersion);
    sender.sendTranslatedMessage("dump.intave", intaveVersion);

    if (!(sender instanceof User)) return;
    TextComponent message = new TextComponent(sender.translation("dump.copy"));
    message.setColor(net.md_5.bungee.api.ChatColor.GRAY);
    message.setClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "Environment: `" + playerVersion + "`,`" + serverVersion + "`,`" + intaveVersion + "`"));

    ((User) sender).sendRichMessage(message);
  }

  @SubCommand(selectors = "record", description = "help.record", permission = COMMAND_DIAGNOSTICS_RECORD)
  public void recordCommand(User user) {
    PhysicsTestRecorder recorder = Modules.physicsTestRecorder();
    boolean recording = recorder.isRecording(user);
    recorder.setRecordingStatus(user, !recording);

    if (recording) {
      user.sendTranslatedMessage("record.stop");

      File file;
      File resourcesFolder = new File(IntavePlugin.singletonInstance().dataFolder(), "../../../../src/test/resources");
      if (resourcesFolder.exists()) {
        file = new File(
          resourcesFolder,
          "/physics_test_runs/pending/" + UUID.randomUUID() + ".ptr"
        );
      } else {
        file = new File(
          IntavePlugin.singletonInstance().dataFolder(),
          "/recordings/" + UUID.randomUUID() + ".ptr"
        );
      }
      file.getParentFile().mkdirs();
      try {
        recorder.saveRecordingDataTo(user, file);
      } catch (Throwable e) {
        user.sendTranslatedMessage("record.failed", e.getMessage());
        return;
      }
      try {
        user.sendTranslatedMessage("record.saved", file.getCanonicalPath());
      } catch (IOException e) {
        user.sendTranslatedMessage("record.saved", file.getAbsolutePath());
      }
    } else {
      user.sendTranslatedMessage("record.start");
    }
  }

  @SubCommand(
    selectors = {"history", "logs"},
    usage = "usage.player",
    description = "help.history",
    permission = COMMAND_HISTORY
  )
  public void historyCommand(MessageRecipient sender, String playerName) {
    Player player = Bukkit.getPlayer(playerName);
    if (isOnline(player)) {
      User targetUser = UserRepository.userOf(player);
      String name = player.getName();
      UUID id = player.getUniqueId();
      LongTermViolationStorage violationStorage = targetUser.storageOf(LongTermViolationStorage.class);
      outputHistory(sender, name, id, violationStorage);
    } else {
      sender.sendTranslatedMessage("history.loading");
      ProfileLookup.lookupIdFromName(playerName, uuid -> {
        if (uuid == null) {
          sender.sendTranslatedMessage("history.missing", playerName);
        } else {
          Modules.storage().nullableManualStorageRequest(uuid, playerStorage -> {
            if (playerStorage == null) {
              sender.sendTranslatedMessage("history.new", playerName);
            } else {
              outputHistory(sender, playerName, uuid, playerStorage.storageOf(LongTermViolationStorage.class));
            }
          });
        }
      });
    }
  }

  @SubCommand(
    selectors = "info",
    usage = "usage.player",
    description = "help.info",
    permission = COMMAND_INFO
  )
  public void infoCommand(MessageRecipient sender, Player target) {
    User targetUser = UserRepository.userOf(target);
    String versionString = targetUser.meta().protocol().versionString();
    int protocolVersion = targetUser.protocolVersion();
    int latency = targetUser.latency();
    int latencyJitter = targetUser.latencyJitter();
    TrustFactor trustFactor = targetUser.trustFactor();
    PlaytimeStorage playtimeStorage = targetUser.storageOf(PlaytimeStorage.class);
    long joins = playtimeStorage.totalJoins();
    int activePlaytime = (int) playtimeStorage.minutesPlayed();
    int afkPlaytime = (int) playtimeStorage.minutesAfk();
    boolean mitigated = !targetUser.meta().punishment().activeNerfers().isEmpty();

    String brand = targetUser.meta().protocol().clientBrand();
    String targetLocale = targetUser.meta().protocol().locale();

    UUID offlineTest = UUID.nameUUIDFromBytes(("OfflinePlayer:" + target.getName()).getBytes());
    boolean isOffline = target.getUniqueId().equals(offlineTest);

    sender.sendTranslatedMessage("info.title");
    // Name, UUID, Brand/Locale, Version, Latency, Trust, Playtime, Joins, Mitigated,
    sender.sendTranslatedMessage("info.name", target.getName());
    sender.sendTranslatedMessage("info.uuid", target.getUniqueId(), isOffline ? sender.translation("info.offline") : "");
    sender.sendTranslatedMessage("info.client", brand, targetLocale);
    sender.sendTranslatedMessage("info.version", versionString, protocolVersion);
    sender.sendTranslatedMessage("info.latency", latency, latencyJitter);
    sender.sendTranslatedMessage("info.trust", trustFactor.coloredBaseName(sender.language()));

    String activePlaytimeDisplay = DurationTranslator.translateMinutes(activePlaytime * 60 * 1000L, sender.language());
    String afkPlaytimeDisplay = DurationTranslator.translateMinutes(afkPlaytime * 60 * 1000L, sender.language());

    sender.sendTranslatedMessage("info.playtime", activePlaytimeDisplay, afkPlaytimeDisplay);
    sender.sendTranslatedMessage("info.joins", joins);
    sender.sendTranslatedMessage("info.nerfed", sender.translation(mitigated ? "info.yes" : "info.no"));
  }

  private void outputHistory(MessageRecipient sender, String name, UUID id, LongTermViolationStorage violationStorage) {
    StorageViolationEvents violations = violationStorage.violations();
    sender.sendTranslatedMessage("history.title", name);
    if (violations.isEmpty()) {
      sender.sendTranslatedMessage("history.empty");
      return;
    }
    for (Check check : Check.values()) {
      printHistory(sender, check.typeName(), violations.fromCheck(check.typeName()));
    }
  }

  private void printHistory(MessageRecipient sender, String cheat, StorageViolationEvents violations) {
    if (violations.isEmpty()) {
      return;
    }
    String age = DurationTranslator.ago(violations.newest().timePassedSince(), sender.language(), sender instanceof User);
    String summary = sender.translation(violations.size() == 1 ? "history.single" : "history.multiple", cheat, age);
    if (!(sender instanceof User)) {
      sender.sendMessage(summary);
      return;
    }
    TextComponent[] details = new TextComponent[violations.size()];
    int i = 0;
    for (StorageViolationEvent violation : violations) {
      String detail = sender.translation("history.detail", correctlyFormattedCheckName(violation.checkName()),
        violation.violationLevel(), dateFormat(violation.timestamp()));
      details[i] = new TextComponent(detail + (i == details.length - 1 ? "" : "\n"));
      i++;
    }
    TextComponent message = new TextComponent(summary);
    message.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, details));
    ((User) sender).sendRichMessage(message);
  }

  private String correctlyFormattedCheckName(String checkNameLowercase) {
    IntavePlugin plugin = IntavePlugin.singletonInstance();
    return plugin.checks().searchCheck(checkNameLowercase).name();
  }

  private final DateFormat dateFormat = new SimpleDateFormat("HH:mm dd/MM/yy");

  private String dateFormat(long input) {
    return dateFormat.format(new Date(input));
  }

  private StorageViolationEvents filterByCheck(String check, StorageViolationEvents allViolations) {
    return allViolations.filter(event -> event.checkName().equalsIgnoreCase(check));
  }

  private boolean isOnline(OfflinePlayer player) {
    return player != null && (player.isOnline() || Bukkit.getPlayer(player.getUniqueId()) != null);
  }

  @SubCommand(
    selectors = "version",
    usage = "",
    description = "help.version",
    permission = COMMAND_VERSION
  )
  public void versionCommand(MessageRecipient sender) {
    sendVersionMessage(sender, true);
  }

//  @SubCommand(
//    selectors = "ui",
//    usage = "",
//    permission = "intave.command",
//    description = "Open the Intave UI"
//  )
//  public void openUICommand(CommandSender commandSender) {
//
//  }

//  @SubCommand(
//    selectors = "proxy",
//    usage = "",
//    description = "Access proxy related features",
//    permission = "intave.command.proxy"
//  )
//  @Forward(
//    target = ProxyStage.class
//  )
//  public void proxyCommand(CommandSender sender) {
//  }

  @SubCommand(
    selectors = "cloud",
    usage = "",
    description = "help.cloud"
  )
  @Forward(
    target = CloudStage.class
  )
  public void cloudCommand(CommandSender sender) {
  }

  @SubCommand(
    selectors = "check",
    usage = "",
    description = "help.check"
  )
  @Forward(
    target = CheckStage.class
  )
  public void checkCommand(CommandSender sender) {
  }

  @SubCommand(
    selectors = "root",
    usage = "",
    description = "",
    permission = "sibyl",
    hideInHelp = true
  )
  @Forward(
    target = RootStage.class
  )
  public void rootCommand(User user) {
  }

  @SubCommand(
    selectors = "diagnostics",
    usage = "",
    description = "help.diagnostics"
  )
  @Forward(
    target = DiagnosticsStage.class
  )
  public void diagnosticsCommand(CommandSender commandSender) {
  }

  @SubCommand(
    selectors = "sample",
    usage = "",
    permission = "sibyl",
    hideInHelp = true
  )
  @Forward(
    target = SampleStage.class
  )
  public void sampleCommand(User user) {
  }

  @SubCommand(
    selectors = {"performance", "timings"},
    usage = "",
    description = "help.performance"
  )
  @Forward(
    target = PerformanceStage.class
  )
  public void performanceTools(CommandSender commandSender) {

  }

  @SubCommand(
    selectors = "internals",
    usage = "",
    description = "help.internals"
  )
  @Forward(
    target = InternalsStage.class
  )
  public void internalCommand(User user) {
  }

  @Override
  protected void showAllCommands(CommandSender sender) {
    if (hasAccessibleCommand(sender)) {
      super.showAllCommands(sender);
    } else {
      sendVersionMessage(MessageRecipient.of(sender), false);
    }
  }

  private void sendVersionMessage(MessageRecipient sender, boolean showVersion) {
    IntaveVersion versionInformation = IntavePlugin.singletonInstance().versions().versionInformation(IntavePlugin.versionTag());
    String version;
    if (!showVersion) {
      version = sender.translation("version.hidden");
    } else if (versionInformation != null) {
      String age = DurationTranslator.translateHours(System.currentTimeMillis() - versionInformation.release(), sender.language());
      version = sender.translation(versionInformation.outdated() ? "version.outdated" : "version.current", IntavePlugin.fullVersion(), age);
    } else {
      version = sender.translation("version.unknown", IntavePlugin.fullVersion());
    }

    sender.sendTranslatedMessage("version.running", version);
    sender.sendTranslatedMessage("version.about");
    sender.sendTranslatedMessage("version.visit");
  }

  public static BaseStage singletonInstance() {
    if (singletonInstance == null) {
      singletonInstance = new BaseStage();
    }
    return singletonInstance;
  }
}

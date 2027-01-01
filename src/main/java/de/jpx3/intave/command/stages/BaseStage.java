/*
 * Copyright 2027 Intave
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
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerInfoRequest;
import ac.intave.cloud.protocol.packets.player.violation.ViolationHistorySession;
import de.jpx3.intave.executor.task.Task;
import de.jpx3.intave.executor.task.Tasks;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.command.CommandStage;
import de.jpx3.intave.command.Forward;
import de.jpx3.intave.command.Optional;
import de.jpx3.intave.command.SubCommand;
import de.jpx3.intave.user.i18n.LanguagePreference;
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
import de.jpx3.intave.user.i18n.DurationTranslator;
import de.jpx3.intave.version.IntaveVersion;
import de.jpx3.intave.version.ProtocolVersions;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import static de.jpx3.intave.user.permission.IntavePermissions.ALERT_RECEIVE;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_BANS;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_CORRECTIONS;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_CPS;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DEBUG;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_RECORD;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_VIEW;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_HISTORY;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_INFO;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_LANGUAGE;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_UNBAN;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_VERSION;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_VIOLATIONS;

public final class BaseStage extends CommandStage {
  private static final String BAN_USAGE = "<player> <duration e.g. 30s, 15m, 2h, 7d, 1w>";
  private static final String UNBAN_USAGE = "<player or UUID>";
  private static final String BANS_UNAVAILABLE = "Intave Cloud bans are unavailable on this connection.";
  private static BaseStage singletonInstance;

  private BaseStage() {
  }

  @SubCommand(selectors = "ban", exactSelector = true, usage = BAN_USAGE, description = "Temporarily ban an online player")
  public void ban(ConsoleCommandSender console, String[] arguments) {
    int seconds = arguments.length == 2 ? banSeconds(arguments[1]) : 0;
    if (seconds == 0) {
      MessageRecipient.of(console).sendTranslatedMessage("command.usage", commandPath() + "ban ", BAN_USAGE);
      return;
    }
    Player player = Bukkit.getPlayerExact(arguments[0]);
    User target = UserRepository.userOf(player);
    if (!target.hasPlayer() || target.player() != player || !player.isOnline()) {
      MessageRecipient.of(console).sendTranslatedMessage("argument.player", arguments[0]);
      return;
    }
    if (!IntavePlugin.singletonInstance().cloud().banPlayer(target, seconds)) {
	    console.sendMessage(BANS_UNAVAILABLE);
    }
  }

  private static int banSeconds(String duration) {
    if (!duration.matches("[0-9]+[sSmMhHdDwW]")) {
	    return 0;
    }
    int unit;
    switch (Character.toLowerCase(duration.charAt(duration.length() - 1))) {
      case 's': unit = 1; break;
      case 'm': unit = 60; break;
      case 'h': unit = 3600; break;
      case 'd': unit = 86400; break;
      case 'w': unit = 604800; break;
      default: return 0;
    }
    try {
      return Math.multiplyExact(Integer.parseInt(duration.substring(0, duration.length() - 1)), unit);
    } catch (NumberFormatException | ArithmeticException overflow) {
      return 0;
    }
  }

  @SubCommand(
    selectors = "bans", exactSelector = true, description = "List active bans",
    permission = COMMAND_BANS, playerOrConsole = true
  )
  public void bans(MessageRecipient sender, @Optional String[] arguments) {
    if (arguments != null && arguments.length > 0) {
      sender.sendTranslatedMessage("command.usage", commandPath() + "bans", "");
      return;
    }
    if (!IntavePlugin.singletonInstance().cloud().listBans(sender)) {
	    sender.sendMessage(BANS_UNAVAILABLE);
    }
  }

  @SubCommand(
    selectors = "unban", exactSelector = true, usage = UNBAN_USAGE, description = "Remove a ban and its inherited entries",
    permission = COMMAND_UNBAN, playerOrConsole = true
  )
  public void unban(MessageRecipient sender, String[] arguments) {
    if (arguments.length != 1 || !ServerboundPlayerInfoRequest.validName(arguments[0])) {
      sender.sendTranslatedMessage("command.usage", commandPath() + "unban ", UNBAN_USAGE);
      return;
    }
    if (!IntavePlugin.singletonInstance().cloud().unbanPlayer(sender, arguments[0])) {
	    sender.sendMessage(BANS_UNAVAILABLE);
    }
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

  @SubCommand(
    selectors = {"language", "lang"}, exactSelector = true,
    description = "help.language", permission = COMMAND_LANGUAGE
  )
  public void language(User user, @Optional LanguagePreference preference) {
    boolean temporary = preference != null && !IntavePlugin.singletonInstance().cloud().setLanguage(user, preference);
    ProtocolMetadata protocol = user.meta().protocol();
    user.sendMessage(protocol.languagePreference.get().display(protocol.locale()));
    if (preference == null) {
      user.sendTranslatedMessage("usage.language");
    } else if (temporary) {
      user.sendTranslatedMessage("language.temporary");
    }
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
    filterPlayers(user, MessageChannel.VIOLATION_FINE, selectedPlayers);
    String names = describePlayerList(user, selectedPlayers);
    if (filterOnly) {
      ViolationVerboseMode mode = Modules.violationProcessor().verboseMode();
      String modeName = user.translation("verbose.mode." + mode.name().toLowerCase(Locale.ROOT));
      user.sendTranslatedMessage("verbose.filter", modeName, names);
    } else {
      user.sendTranslatedMessage("verbose.players", names);
    }
  }

  @SubCommand(
    selectors = "corrects",
    usage = "usage.players",
    description = "help.corrects",
    permission = COMMAND_CORRECTIONS
  )
  public void corrects(User user, @Optional Player[] selectedPlayers) {
    MessageChannel channel = MessageChannel.CORRECTIONS;
    boolean enabled = user.receives(channel);
    if (selectedPlayers == null) {
      user.toggleReceive(channel);
      user.removeChannelConstraint(channel);
      user.sendTranslatedMessage(enabled ? "corrects.off" : "corrects.all");
      return;
    }

    filterPlayers(user, channel, selectedPlayers);
    if (!enabled) {
      user.toggleReceive(channel);
    }
    user.sendTranslatedMessage("corrects.players", describePlayerList(user, selectedPlayers));
  }

  private static void filterPlayers(User user, MessageChannel channel, Player[] players) {
    Set<UUID> ids = Arrays.stream(players).map(Entity::getUniqueId).collect(Collectors.toSet());
    user.setChannelConstraint(channel, player -> ids.contains(player.getUniqueId()));
  }

  private static String describePlayerList(User user, Player[] players) {
    if (players.length == 0) {
	    return IntavePlugin.defaultColor() + user.translation("verbose.nobody");
    }
    if (players.length == 1) {
	    return ChatColor.RED + players[0].getName();
    }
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
      if (!user.receives(type.channel)) {
	      debug(user, type);
      }
      if (user.receives(type.channel)) {
	      Modules.debugBoxes().sortPacketTraffic(user, sort);
      }
    }
  }

  public void debug(User user, DebugType type) {
    boolean receivesDebug = user.receives(type.channel);
    if (type == DebugType.INPUT && !receivesDebug && user.protocolVersion() < ProtocolVersions.VER_1_21_2) {
      user.sendTranslatedMessage("debug.input.version");
      return;
    }
    if (type.displayPanel != null && !receivesDebug && user.protocolVersion() < ProtocolVersions.VER_1_19_4) {
      user.sendTranslatedMessage("debug.panel.version", user.translation(type.displayPanel));
      return;
    }

    user.toggleReceive(type.channel);
    user.removeChannelConstraint(type.channel);

    if (!receivesDebug && (type == DebugType.FEEDBACK || type == DebugType.PING)) {
      Modules.debugBoxes().subscribeFeedback(user, type.channel);
    }
    String cleanType = type.name().toLowerCase(Locale.ROOT).replace("_", " ");
    if (receivesDebug) {
      Modules.debugBoxes().channelDisabled(user, type.channel);
      if (type == DebugType.ACTIONS) {
        user.sendTranslatedMessage("debug.actions.off");
        return;
      }
      if (type == DebugType.POSITION) {
        if (user.protocolVersion() < ProtocolVersions.VER_1_19_4) {
	        ActionBar.sendActionBar(user, "");
        }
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
      user.sendTranslatedMessage(user.protocolVersion() >= ProtocolVersions.VER_1_19_4 ? "debug.actions" : "debug.actions.chat");
    } else if (type == DebugType.POSITION) {
      user.sendTranslatedMessage(user.protocolVersion() >= ProtocolVersions.VER_1_19_4 ? "debug.position" : "debug.position.chat");
    } else if (type == DebugType.REACH) {
      user.sendTranslatedMessage(user.protocolVersion() >= ProtocolVersions.VER_1_19_4 ? "debug.reach.panel" : "debug.reach");
    } else if (type == DebugType.CHUNKS) {
      user.sendTranslatedMessage("debug.chunks");
    } else if (type == DebugType.PING) {
      user.sendTranslatedMessage("debug.ping");
    } else if (type == DebugType.PACKETS) {
      user.sendTranslatedMessage("debug.packets");
    } else if (type == DebugType.INPUT) {
      user.sendTranslatedMessage("debug.input");
    } else if (type == DebugType.INVENTORY && user.protocolVersion() >= ProtocolVersions.VER_1_19_4) {
      user.sendTranslatedMessage("debug.inventory");
    } else if (type == DebugType.BLOCK_CACHE && user.protocolVersion() >= ProtocolVersions.VER_1_19_4) {
      user.sendTranslatedMessage("debug.cache");
    } else if (type == DebugType.BLOCK) {
      user.sendTranslatedMessage(user.protocolVersion() >= ProtocolVersions.VER_1_19_4 ? "debug.block" : "debug.block.chat");
    } else if (type == DebugType.ENTITY) {
      user.sendTranslatedMessage(user.protocolVersion() >= ProtocolVersions.VER_1_19_4 ? "debug.entity" : "debug.entity.chat");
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
    FEEDBACK(MessageChannel.DEBUG_FEEDBACK),
    PACKETS(MessageChannel.DEBUG_PACKETS, "panel.packets"),
    POSITION(MessageChannel.DEBUG_POSITION),
    REACH(MessageChannel.DEBUG_REACH),
    PACKET_HOLD(MessageChannel.DEBUG_PACKET_HOLD),
    COLLISIONS(MessageChannel.DEBUG_COLLISIONS),
    WATER(MessageChannel.DEBUG_WATER),
    BLOCK(MessageChannel.DEBUG_BLOCK),
    BLOCKS(MessageChannel.DEBUG_BLOCKS),
    PRIVATE_BLOCKS(MessageChannel.DEBUG_PRIVATE_BLOCKS),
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

  @SubCommand(selectors = "memory", usage = "", description = "help.intaveMemory", permission = COMMAND_DIAGNOSTICS_VIEW)
  public void memory(MessageRecipient sender) {
    new MemoryReport(sender).sendOverview(UserRepository.snapshot());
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

    if (!(sender instanceof User)) {
	    return;
    }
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
    usage = "usage.history",
    description = "help.history",
    permission = COMMAND_HISTORY
  )
  public void historyCommand(MessageRecipient sender, String playerName, @Optional String[] arguments) {
    HistoryView view = HistoryView.parse(arguments);
    if (view == null) {
      sender.sendTranslatedMessage("command.usage", commandPath() + "history ", sender.translation("usage.history"));
      return;
    }
    if (arguments != null && arguments.length > 0 && view.showCached(sender, playerName)) {
	    return;
    }
    Player player = Bukkit.getPlayer(playerName);
    if (isOnline(player)) {
      User targetUser = UserRepository.userOf(player);
      String name = player.getName();
      LongTermViolationStorage violationStorage = targetUser.storageOf(LongTermViolationStorage.class);
      CompletableFuture<List<ViolationHistorySession>> response = new CompletableFuture<>();
      if (!IntavePlugin.singletonInstance().cloud().tryRequestViolationHistory(targetUser, response::complete)) {
        view.showLocal(sender, name, violationStorage.violations());
        return;
      }
      sender.sendTranslatedMessage("history.loading");
      Task timeout = Tasks.delayedNamed("Violation history", () -> response.complete(null), 100).startAsync();
      response.thenAccept(sessions -> {
        timeout.cancel();
        if (sessions == null || sessions.isEmpty()) {
          if (sessions == null) {
	          sender.sendTranslatedMessage("history.localFallback");
          }
          view.showLocal(sender, name, violationStorage.violations());
        } else {
          view.showCloud(sender, name, sessions);
        }
      });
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
              view.showLocal(sender, playerName, playerStorage.storageOf(LongTermViolationStorage.class).violations());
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
  public void infoCommand(MessageRecipient sender, String query, @Optional String[] arguments) {
    boolean live = arguments != null && arguments.length == 1 && arguments[0].equalsIgnoreCase("live");
    long targetId = 0, sessionId = 0;
    try {
      if (!ServerboundPlayerInfoRequest.validName(query)) {
	      throw new IllegalArgumentException();
      }
      if (arguments != null && !live) {
        if (arguments.length > 2) {
	        throw new IllegalArgumentException();
        }
        targetId = Long.parseLong(arguments[0]);
        if (arguments.length == 2) {
	        sessionId = Long.parseLong(arguments[1]);
        }
        if (targetId <= 0 || sessionId < 0) {
	        throw new IllegalArgumentException();
        }
      }
    } catch (IllegalArgumentException invalid) {
      sender.sendTranslatedMessage("command.usage", commandPath() + "info ", sender.translation("usage.player"));
      return;
    }
    if (!live && sender instanceof User) {
      User viewer = (User) sender;
      if (sessionId != 0 && !viewer.player().hasPermission(COMMAND_HISTORY)) {
        sender.sendTranslatedMessage("command.denied");
        return;
      }
      if (IntavePlugin.singletonInstance().cloud().requestPlayerInfo(viewer, query, targetId, sessionId)) {
	      return;
      }
    }
    // The console has no cloud player ID. Keep live diagnostics available during a cloud outage, too.
    Player target = Bukkit.getPlayerExact(query);
    if (targetId != 0 || (!live && sender instanceof User && target == null)) {
      sender.sendTranslatedMessage("cloud.unavailable");
    } else if (target == null || !target.isOnline()) {
      sender.sendTranslatedMessage("argument.player", query);
    } else {
      showLiveInfo(sender, target);
    }
  }

  public void showLiveInfo(MessageRecipient sender, Player target) {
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
    sender.sendTranslatedMessage("info.trust", trustFactor.chatColor() + sender.language().text("trust." + trustFactor.baseName()));

    String activePlaytimeDisplay = DurationTranslator.translateMinutes(activePlaytime * 60 * 1000L, sender.language());
    String afkPlaytimeDisplay = DurationTranslator.translateMinutes(afkPlaytime * 60 * 1000L, sender.language());

    sender.sendTranslatedMessage("info.playtime", activePlaytimeDisplay, afkPlaytimeDisplay);
    sender.sendTranslatedMessage("info.joins", joins);
    sender.sendTranslatedMessage("info.nerfed", sender.translation(mitigated ? "info.yes" : "info.no"));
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

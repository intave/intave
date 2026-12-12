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
import net.md_5.bungee.chat.ComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.text.DateFormat;
import java.text.MessageFormat;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_CPS;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DEBUG;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_RECORD;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_VIEW;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_HISTORY;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_INFO;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_NOTIFY;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_VERSION;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_VIOLATIONS;

public final class BaseStage extends CommandStage {
  private static BaseStage singletonInstance;

  private BaseStage() {
    super(null, "/intave");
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
    usage = "<player...>",
    description = "Toggle fine violation messages",
    permission = COMMAND_VIOLATIONS
  )
  public void verboseCommand(User user, @Optional Player[] selectedPlayers) {
    if (user.receives(MessageChannel.VIOLATION_SIMPLE)) {
      user.toggleReceive(MessageChannel.VIOLATION_SIMPLE);
			user.sendMessage(IntavePlugin.prefix() + "You are " + ChatColor.RED + "no longer " + IntavePlugin.defaultColor() + "receiving simple violation messages");
    }

    boolean receivesVerbose = user.receives(MessageChannel.VIOLATION_FINE);

    ViolationVerboseMode mode = Modules.violationProcessor().verboseMode();
    String modeName = mode.name().toLowerCase();

    if (user.receives(MessageChannel.VIOLATION_FINE)) {
      if (selectedPlayers != null && !user.hasChannelConstraint(MessageChannel.VIOLATION_FINE)) {
        List<UUID> uniqueIds = Arrays.stream(selectedPlayers).map(Entity::getUniqueId).distinct().collect(Collectors.toList());
        user.setChannelConstraint(MessageChannel.VIOLATION_FINE, player1 -> uniqueIds.contains(player1.getUniqueId()));
        String names = ChatColor.RED + describePlayerList(Arrays.stream(selectedPlayers).map(Entity::getName).map(s -> ChatColor.RED + s).collect(Collectors.toList()));
				user.sendMessage(IntavePlugin.prefix() + "You have specified " + modeName + " fine violation output to " + names);
        return;
      }
    } /*else if (selectedPlayers == null && !IntavePlugin.singletonInstance().sibyl().isAuthenticated(player)) {
      player.sendMessage(IntavePlugin.prefix() + "/intave verbose <player...>");
      return;
    }*/

    user.toggleReceive(MessageChannel.VIOLATION_FINE);
    user.removeChannelConstraint(MessageChannel.VIOLATION_FINE);

    if (receivesVerbose) {
			user.sendMessage(IntavePlugin.prefix() + "You are " + ChatColor.RED + "no longer " + IntavePlugin.defaultColor() + "receiving fine violation output");
    } else {
      if (selectedPlayers == null) {
        String target = ChatColor.RED + "everyone";
				user.sendMessage(IntavePlugin.prefix() + "You are " + ChatColor.GREEN + "now " + IntavePlugin.defaultColor() + "receiving fine violation output for " + target);
      } else {
        List<UUID> uniqueIds = Arrays.stream(selectedPlayers).map(Entity::getUniqueId).distinct().collect(Collectors.toList());
        user.setChannelConstraint(MessageChannel.VIOLATION_FINE, player1 -> uniqueIds.contains(player1.getUniqueId()));
        String names = ChatColor.RED + describePlayerList(Arrays.stream(selectedPlayers).map(Entity::getName).map(s -> ChatColor.RED + s).collect(Collectors.toList()));
				user.sendMessage(IntavePlugin.prefix() + "You are " + ChatColor.GREEN + "now" + IntavePlugin.defaultColor() + " receiving fine violation output for " + names);
      }
    }
  }

  private static String describePlayerList(List<String> elements) {
    int size = elements.size();
    String defaultColor = IntavePlugin.defaultColor();
    if (size == 0) {
      return defaultColor + "nobody";
    } else if (size == 1) {
      return elements.get(0);
    } else {
      return defaultColor + String.join(defaultColor + ", ", elements.subList(0, size - 1)) + defaultColor + " and " + elements.get(size - 1);
    }
  }

  @SubCommand(
    selectors = "debug",
    usage = "<debug type> [bytes|count]",
    description = "Toggle debug messages",
    permission = COMMAND_DEBUG
  )
  public void debug(User user, DebugType type, @Optional PacketTrafficSort sort) {
    if (sort == null) {
      debug(user, type);
    } else if (type != DebugType.PACKETS) {
      user.sendMessage(IntavePlugin.prefix() + "Use /intave debug packets [bytes|count] to sort packet traffic.");
    } else {
      if (!user.receives(type.channel)) debug(user, type);
      if (user.receives(type.channel)) Modules.debugBoxes().sortPacketTraffic(user, sort);
    }
  }

  public void debug(User user, DebugType type) {
    boolean receivesDebug = user.receives(type.channel);
    if (type == DebugType.INPUT && !receivesDebug && user.protocolVersion() < ProtocolMetadata.VER_1_21_2) {
      user.sendMessage(IntavePlugin.prefix() + "The keystrokes display requires a Minecraft 1.21.2 or newer client.");
      return;
    }
    if (type.displayPanel != null && !receivesDebug && user.protocolVersion() < ProtocolMetadata.VER_1_19_4) {
      user.sendMessage(IntavePlugin.prefix() + "The " + type.displayPanel + " requires a Minecraft 1.19.4 or newer client.");
      return;
    }

    user.toggleReceive(type.channel);
    user.removeChannelConstraint(type.channel);

    String cleanType = type.name().toLowerCase().replace("_", " ");
    if (receivesDebug) {
      Modules.debugBoxes().channelDisabled(user, type.channel);
      if (type == DebugType.ACTIONS) {
        user.sendMessage(IntavePlugin.prefix() + "Action debug disabled.");
        return;
      }
      if (type == DebugType.POSITION) {
        if (user.protocolVersion() < ProtocolMetadata.VER_1_19_4) ActionBar.sendActionBar(user, "");
        user.sendMessage(IntavePlugin.prefix() + "Position debug disabled.");
        return;
      }
      if (type == DebugType.REACH) {
        user.sendMessage(IntavePlugin.prefix() + "Reach debug disabled.");
        return;
      }
      if (type == DebugType.HITBOX_CHANGES) {
        user.sendMessage(IntavePlugin.prefix() + "Hitbox change debug disabled.");
        return;
      }
			user.sendMessage(IntavePlugin.prefix() + "You are " + ChatColor.RED + "no longer " + IntavePlugin.defaultColor() + "receiving " + ChatColor.RED + cleanType + IntavePlugin.defaultColor() + " debug messages");
    } else if (type == DebugType.ACTIONS) {
      user.sendMessage(IntavePlugin.prefix() + (user.protocolVersion() >= ProtocolMetadata.VER_1_19_4
        ? "The actions panel shows sprint and sneak state and your six most recent actions, newest first."
        : "Chat shows your movement actions and their timing in ticks."));
    } else if (type == DebugType.POSITION) {
      user.sendMessage(IntavePlugin.prefix() + (user.protocolVersion() >= ProtocolMetadata.VER_1_19_4
        ? "The position panel compares Intave and server coordinates. Offset is Intave minus server on each axis."
        : "The action bar shows Intave Y, server Y and the distance between the two positions."));
    } else if (type == DebugType.REACH) {
      user.sendMessage(IntavePlugin.prefix() + "Reach debug enabled. Chat shows each attack and its reach limit."
        + (user.protocolVersion() >= ProtocolMetadata.VER_1_19_4
        ? " The histogram shows your last 4,096 measured attacks." : ""));
    } else if (type == DebugType.CHUNKS) {
      user.sendMessage(IntavePlugin.prefix() + "The cross marks your chunk. Cyan outlines the chunk and gold outlines your current section. Pending chunks are waiting for client feedback.");
    } else if (type == DebugType.PING) {
      user.sendMessage(IntavePlugin.prefix() + "The panel on your left shows feedback round-trip times. The newest reply is on the right, with the distribution below.");
    } else if (type == DebugType.PACKETS) {
      user.sendMessage(IntavePlugin.prefix() + "Look up or down to scroll. Tilt farther to scroll faster. IN is traffic from your client. Sizes are uncompressed. Use /intave debug packets [bytes|count] to sort.");
    } else if (type == DebugType.INPUT) {
      user.sendMessage(IntavePlugin.prefix() + "The keystrokes display highlights the movement keys your client reports.");
    } else if (type == DebugType.INVENTORY && user.protocolVersion() >= ProtocolMetadata.VER_1_19_4) {
      user.sendMessage(IntavePlugin.prefix() + "Inventory debug enabled. Press sneak to open or close the tracked inventory. Tan slots are unknown. The white border marks your selected hotbar slot.");
    } else if (type == DebugType.BLOCK_CACHE && user.protocolVersion() >= ProtocolMetadata.VER_1_19_4) {
      user.sendMessage(IntavePlugin.prefix() + "Block cache debug enabled. Labels above nearby blocks show recent cache events, newest first. Chat shows the full history.");
    } else if (type == DebugType.BLOCK) {
      user.sendMessage(IntavePlugin.prefix() + (user.protocolVersion() >= ProtocolMetadata.VER_1_19_4
        ? "Aim at a block. Gold marks the hit point. Orange outlines collision boxes and cyan outlines extra selection boxes. Hold sneak for details."
        : "Aim at a block. Particles mark its shape and chat shows its details."));
    } else if (type == DebugType.ENTITY) {
      user.sendMessage(IntavePlugin.prefix() + (user.protocolVersion() >= ProtocolMetadata.VER_1_19_4
        ? "Aim at an entity within reach to see its hitbox and the metadata sent to your client."
        : "Aim at an entity within reach. Particles mark its hitbox and chat shows its metadata."));
    } else if (type == DebugType.HITBOX_CHANGES) {
      user.sendMessage(IntavePlugin.prefix() + "Hitbox change debug enabled. Outlines and labels trace the nearest entity's latest hitbox changes and their causes.");
    } else if (type == DebugType.WATER) {
      user.sendMessage(IntavePlugin.prefix() + "Water debug enabled. Arrows show the current, dots mark still water.");
    } else if (type == DebugType.COOLDOWN) {
      user.sendMessage(IntavePlugin.prefix() + "§f⚔ Cooldown on  §d| certain  §6| possible  §8| §7empty. Hover for details.");
      user.meta().inventory().playerInventory().cooldownSnapshot().forEach((group, ticks) ->
        PlayerHandTracker.sendCooldownDebug(user, group, ticks));
    } else {
			user.sendMessage(IntavePlugin.prefix() + "You are " + ChatColor.GREEN + "now " + IntavePlugin.defaultColor() + "receiving " + ChatColor.RED + cleanType + IntavePlugin.defaultColor() + " debug messages");
    }
  }

  public enum DebugType {
    TELEPORT(MessageChannel.DEBUG_TELEPORT),
    MOUNTS(MessageChannel.DEBUG_MOUNTS),
    INVENTORY(MessageChannel.DEBUG_INVENTORY),
    ITEM_USE(MessageChannel.DEBUG_ITEM_USE),
    BLOCK_CACHE(MessageChannel.DEBUG_BLOCK_CACHE),
    CHUNKS(MessageChannel.DEBUG_CHUNKS, "chunk map"),
    PING(MessageChannel.DEBUG_PING, "ping graph"),
    PACKETS(MessageChannel.DEBUG_PACKETS, "packet traffic panel"),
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
    HITBOX_CHANGES(MessageChannel.DEBUG_HITBOX_CHANGES, "hitbox change display"),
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
    usage = "[<player...>]",
    description = "Display click visualizer"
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
			user.sendMessage(IntavePlugin.prefix() + "Unsubscribed from " + ChatColor.RED + selectedPlayer.getName() + IntavePlugin.defaultColor() + "'s clicks");
      return;
    }

    actionBar.subscribe(user, UserRepository.userOf(selectedPlayer), DisplayType.CLICKS);
		user.sendMessage(IntavePlugin.prefix() + "Subscribed to " + ChatColor.RED + selectedPlayer.getName() + IntavePlugin.defaultColor() + "'s clicks");
  }

  @SubCommand(
    selectors = {"alert", "alerts"},
    hideInHelp = true,
    description = "",
    permission = COMMAND_VIOLATIONS
  )
  public void redirectToVerbose(CommandSender sender) {
    sendMessage(sender, IntavePlugin.prefix() + "Did you mean verbose or notify?");
  }

  @SubCommand(
    selectors = {"notify", "notifications"},
    usage = "[<player...>]",
    description = "Toggle notifications",
    permission = COMMAND_NOTIFY
  )
  public void notifyCommand(User user, @Optional Player[] selectedPlayers) {
    boolean receivesNotify = user.receives(MessageChannel.NOTIFY);

    if (user.receives(MessageChannel.NOTIFY)) {
      if (selectedPlayers != null && !user.hasChannelConstraint(MessageChannel.NOTIFY)) {
        List<UUID> uniqueIds = Arrays.stream(selectedPlayers).map(Entity::getUniqueId).distinct().collect(Collectors.toList());
        user.setChannelConstraint(MessageChannel.NOTIFY, player1 -> uniqueIds.contains(player1.getUniqueId()));
        String names = ChatColor.RED + describePlayerList(Arrays.stream(selectedPlayers).map(Entity::getName).map(s -> ChatColor.RED + s).collect(Collectors.toList()));
				user.sendMessage(IntavePlugin.prefix() + "You have specified notifications to " + names);
        return;
      }
    }

    user.toggleReceive(MessageChannel.NOTIFY);
    user.removeChannelConstraint(MessageChannel.NOTIFY);

    if (receivesNotify) {
			user.sendMessage(IntavePlugin.prefix() + "You are " + ChatColor.RED + "no longer " + IntavePlugin.defaultColor() + "receiving notifications");
    } else {
      if (selectedPlayers == null) {
        String target = ChatColor.RED + "everyone";
				user.sendMessage(IntavePlugin.prefix() + "You are " + ChatColor.GREEN + "now " + IntavePlugin.defaultColor() + "receiving notifications for " + target);
      } else {
        List<UUID> uniqueIds = Arrays.stream(selectedPlayers).map(Entity::getUniqueId).distinct().collect(Collectors.toList());
        user.setChannelConstraint(MessageChannel.NOTIFY, player1 -> uniqueIds.contains(player1.getUniqueId()));
        String names = ChatColor.RED + describePlayerList(Arrays.stream(selectedPlayers).map(Entity::getName).map(s -> ChatColor.RED + s).collect(Collectors.toList()));
				user.sendMessage(IntavePlugin.prefix() + "You are " + ChatColor.GREEN + "now" + IntavePlugin.defaultColor() + " receiving notifications for " + names);
      }
    }
  }

  @SubCommand(selectors = "dump", description = "Display a version report", permission = COMMAND_DIAGNOSTICS_VIEW)
  public void dump(CommandSender sender) {
    Player player = null;
    String playerVersion = "";
    if (sender instanceof Player) {
      player = ((Player) sender);
      User user = UserRepository.userOf(player);
      ProtocolMetadata protocol = user.meta().protocol();
      playerVersion = protocol.versionString() + "@" + protocol.protocolVersion();
      sender.sendMessage(ChatColor.GRAY + "Player is " + ChatColor.WHITE + playerVersion);
    } else {
      sender.sendMessage(ChatColor.GRAY + "Run this command in-game to display client version");
    }
    String intaveVersion = IntavePlugin.fullVersion();
    String serverVersion = Bukkit.getName() + "@" + Bukkit.getVersion();
    sender.sendMessage(ChatColor.GRAY + "Spigot is " + ChatColor.WHITE + serverVersion);
    sender.sendMessage(ChatColor.GRAY + "Intave is " + ChatColor.WHITE + intaveVersion);

    TextComponent message = new TextComponent("[Copy report message to chat]");
    message.setColor(net.md_5.bungee.api.ChatColor.GRAY);
    message.setClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "Environment: `" + playerVersion + "`,`" + serverVersion + "`,`" + intaveVersion + "`"));

    if (player != null) {
      // Send the message to the player
      player.spigot().sendMessage(message);
    }
  }

  @SubCommand(selectors = "record", description = "Toggle physics recording", permission = COMMAND_DIAGNOSTICS_RECORD)
  public void recordCommand(User user) {
    PhysicsTestRecorder recorder = Modules.physicsTestRecorder();
    boolean recording = recorder.isRecording(user);
    recorder.setRecordingStatus(user, !recording);

    if (recording) {
			user.sendMessage(ChatColor.RED + "Stopped recording..");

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
				user.sendMessage(ChatColor.RED + "Failed to save recording: " + e.getMessage());
        return;
      }
      try {
				user.sendMessage(ChatColor.GREEN + "Saved recording to " + file.getCanonicalPath());
      } catch (IOException e) {
				user.sendMessage(ChatColor.GREEN + "Saved recording to " + file.getAbsolutePath());
			}
		} else {
			user.sendMessage(ChatColor.GREEN + "Started recording..");
    }
  }

  @SubCommand(
    selectors = {"history", "logs"},
    usage = "<player>",
    description = "Show violation history",
    permission = COMMAND_HISTORY
  )
  public void historyCommand(CommandSender sender, String playerName) {
    Player player = Bukkit.getPlayer(playerName);
    if (isOnline(player)) {
      User targetUser = UserRepository.userOf(player);
      String name = player.getName();
      UUID id = player.getUniqueId();
      LongTermViolationStorage violationStorage = targetUser.storageOf(LongTermViolationStorage.class);
      outputHistory(sender, name, id, violationStorage);
    } else {
      sender.sendMessage(IntavePlugin.prefix() + ChatColor.YELLOW + "Loading history..");
      ProfileLookup.lookupIdFromName(playerName, uuid -> {
        if (uuid == null) {
          sender.sendMessage(IntavePlugin.prefix() + ChatColor.RED + "Player \"" + playerName + "\" not found");
        } else {
          Modules.storage().nullableManualStorageRequest(uuid, playerStorage -> {
            if (playerStorage == null) {
              sender.sendMessage(IntavePlugin.prefix() + ChatColor.RED + playerName + " hasn't played yet");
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
    usage = "<player>",
    description = "Show player info",
    permission = COMMAND_INFO
  )
  public void infoCommand(CommandSender sender, Player target) {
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
    String language = targetUser.meta().protocol().locale();

    UUID offlineTest = UUID.nameUUIDFromBytes(("OfflinePlayer:" + target.getName()).getBytes());
    boolean isOffline = target.getUniqueId().equals(offlineTest);

    sender.sendMessage(IntavePlugin.prefix() + "Information");
    // Name, UUID, Brand/Locale, Version, Latency, Trust, Playtime, Joins, Mitigated,
    sender.sendMessage(ChatColor.GRAY + "Name: " + ChatColor.RED + target.getName());
    sender.sendMessage(ChatColor.GRAY + "UUID: " + ChatColor.RED + target.getUniqueId() + (isOffline ? ChatColor.GRAY + " (offline)" : ""));
    sender.sendMessage(ChatColor.GRAY + "Brand/Locale: " + ChatColor.RED + brand + ChatColor.GRAY + "/" + ChatColor.RED + language);
    sender.sendMessage(ChatColor.GRAY + "Version: " + ChatColor.RED + versionString + ChatColor.GRAY + " (" + ChatColor.RED + protocolVersion + ChatColor.GRAY + ")");
    sender.sendMessage(ChatColor.GRAY + "Latency: " + ChatColor.RED + latency + ChatColor.GRAY + "ms (+-" + ChatColor.RED + latencyJitter + ChatColor.GRAY + "ms)");
    sender.sendMessage(ChatColor.GRAY + "Trust: " + trustFactor.coloredBaseName());

    String activePlaytimeDisplay = DurationTranslator.translateMinutes(activePlaytime * 60 * 1000L);
    String afkPlaytimeDisplay = DurationTranslator.translateMinutes(afkPlaytime * 60 * 1000L);

    sender.sendMessage(ChatColor.GRAY + "Playtime (active/afk): " + ChatColor.RED + activePlaytimeDisplay + ChatColor.GRAY + "/" + ChatColor.RED + afkPlaytimeDisplay);
    sender.sendMessage(ChatColor.GRAY + "Joins: " + ChatColor.RED + joins);
    sender.sendMessage(ChatColor.GRAY + "Nerfed: " + ChatColor.RED + mitigated);
  }

  private void outputHistory(CommandSender sender, String name, UUID id, LongTermViolationStorage violationStorage) {
    StorageViolationEvents violations = violationStorage.violations();
    sender.sendMessage(String.format("%sHistory of " + ChatColor.RED + "%s%s:", IntavePlugin.prefix(), name, IntavePlugin.defaultColor()));
    if (violations.isEmpty()) {
      sender.sendMessage(IntavePlugin.prefix() + ChatColor.GREEN + "No violations found");
      return;
    }
    for (Check check : Check.values()) {
      printHistory(sender, check.typeName(), violations.fromCheck(check.typeName()));
    }
  }

  private void printHistory(CommandSender sender, String cheat, StorageViolationEvents violations) {
    if (violations.isEmpty()) {
      return;
    }
    if (violations.size() == 1) {
      StorageViolationEvent firstViolation = violations.first();
      String baseMessage = MessageFormat.format("{0}- detected for using {1}{2}{0} {3}", IntavePlugin.defaultColor(), ChatColor.RED, cheat, durationToString(firstViolation.timePassedSince()));
      String defaultColor = IntavePlugin.defaultColor();
      TextComponent textComponent = new TextComponent(baseMessage);
      textComponent.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new TextComponent[]{
        new TextComponent(defaultColor + "Check " + ChatColor.RED + correctlyFormattedCheckName(firstViolation.checkName())),
        new TextComponent(defaultColor + " reached " + ChatColor.RED + firstViolation.violationLevel() + defaultColor + "VL"),
        new TextComponent(defaultColor + " on " + ChatColor.RED + dateFormat(firstViolation.timestamp())),
      }));
      if (sender instanceof Player) {
        ((Player) sender).spigot().sendMessage(textComponent);
      } else {
        sender.sendMessage(baseMessage);
      }
      return;
    }

    String baseMessage = IntavePlugin.defaultColor() + "- detected multiple times for using " + ChatColor.RED + cheat + IntavePlugin.defaultColor() + ", last was " + durationToString(violations.newest().timePassedSince());
    String defaultColor = IntavePlugin.defaultColor();
    TextComponent newLine = new TextComponent(ComponentSerializer.parse("{text: \"\n\"}"));
    TextComponent[] textComponents = new TextComponent[violations.size()];
    int i = 0;
    for (StorageViolationEvent violation : violations) {
      TextComponent textComponent = new TextComponent(
        new TextComponent(defaultColor + "Check " + ChatColor.RED + correctlyFormattedCheckName(violation.checkName())),
        new TextComponent(defaultColor + " reached " + ChatColor.RED + violation.violationLevel() + defaultColor + "VL"),
        new TextComponent(defaultColor + " on " + ChatColor.RED + dateFormat(violation.timestamp()))
      );
      if (i != violations.size() - 1) {
        textComponent.addExtra(newLine);
      }
      textComponents[i++] = textComponent;
    }

    TextComponent textComponent = new TextComponent(baseMessage);
    textComponent.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, textComponents));
    if (sender instanceof Player) {
      ((Player) sender).spigot().sendMessage(textComponent);
    } else {
      sender.sendMessage(baseMessage);
    }
  }

  private String correctlyFormattedCheckName(String checkNameLowercase) {
    IntavePlugin plugin = IntavePlugin.singletonInstance();
    return plugin.checks().searchCheck(checkNameLowercase).name();
  }

  private final DateFormat dateFormat = new SimpleDateFormat("HH:mm dd/MM/yy");

  private String dateFormat(long input) {
    return dateFormat.format(new Date(input));
  }

  // converts milliseconds to a string like "a few days ago"
  private String durationToString(long duration) {
    long seconds = duration / 1000;
    long minutes = seconds / 60;
    long hours = minutes / 60;
    long days = hours / 24;
    if (days > 0) {
      return days + " days ago";
    }
    if (hours > 0) {
      return hours + " hours ago";
    }
    if (minutes > 0) {
      return minutes + " minutes ago";
    }
    if (seconds > 0) {
      return seconds + " seconds ago";
    }
    return "a few seconds ago";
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
    description = "Show version info",
    permission = COMMAND_VERSION
  )
  public void versionCommand(CommandSender commandSender) {
    sendVersionMessage(commandSender, true);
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
    description = "Access cloud related features"
  )
  @Forward(
    target = CloudStage.class
  )
  public void cloudCommand(CommandSender sender) {
  }

  @SubCommand(
    selectors = "check",
    usage = "",
    description = "Enable or temporarily disable checks"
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
    description = "Runtime information and diagnostics tools"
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
    description = "Performance data output"
  )
  @Forward(
    target = PerformanceStage.class
  )
  public void performanceTools(CommandSender commandSender) {

  }

  @SubCommand(
    selectors = "internals",
    usage = "",
    description = "Run internal automation commands"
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
      sendVersionMessage(sender, false);
    }
  }

  private void sendVersionMessage(CommandSender sender, boolean showVersion) {
    IntaveVersion versionInformation = IntavePlugin.singletonInstance().versions().versionInformation(IntavePlugin.versionTag());
    String version;
    if (!showVersion) {
      version = "(version hidden)";
    } else if (versionInformation != null) {
      boolean outdated = versionInformation.outdated();
      version = IntavePlugin.fullVersion() + " (" + (outdated ? "outdated, " : "") + DurationTranslator.translateHours(System.currentTimeMillis() - versionInformation.release()) + " old)";
    } else {
      version = IntavePlugin.fullVersion() + " (unknown version)";
    }

    String prefix = IntavePlugin.prefix();
		String[] messages = {
      prefix + "Running Intave " + version,
      prefix + "Serving as automated cheat-removal and defense tool",
      prefix + "Visit " + ChatColor.UNDERLINE + "intave.de" + IntavePlugin.defaultColor() + " for more information",
		};
		if (sender instanceof Player) {
			User user = UserRepository.userOf((Player) sender);
			for (String message : messages) {
				user.sendMessage(message);
			}
		} else {
			sender.sendMessage(messages);
		}
  }

  public static BaseStage singletonInstance() {
    if (singletonInstance == null) {
      singletonInstance = new BaseStage();
    }
    return singletonInstance;
  }
}

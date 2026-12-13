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

package de.jpx3.intave.module.tracker.player;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.access.IntaveInternalException;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.packet.CancellationPolicy;
import de.jpx3.intave.packet.ListenerPriority;
import de.jpx3.intave.packet.ListenerStage;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.event.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

public class PacketLogging extends Module {
  private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy-HH-mm-ss");
  private final Map<String, UUID> commandTargets = new HashMap<>();
  private final Map<UUID, Recording> recordings = new HashMap<>();
  private final Map<UUID, PrintStream> streams = new ConcurrentHashMap<>();
  private final PacketSubscription monitor = PacketSubscription.of(
    ListenerStage.MUTABLE, ListenerPriority.LAST, CancellationPolicy.RECEIVE_CANCELLED, this::logPacket
  );

  public synchronized void togglePacketLogging(CommandSender sender, Player target) {
    UUID previous = commandTargets.remove(sender.getName());
    if (previous != null) {
      if (!previous.equals(target.getUniqueId())) {
        tell(sender, ChatColor.GREEN + "You currently can only packetlog one player at the time, contact us if you need to log multiple players at the same time.");
        tell(sender, ChatColor.GREEN + "We will stop packetlogging for " + previous);
      } else {
        tell(sender, ChatColor.GREEN + "Packetlogging stopped");
      }
      stop(previous);
      return;
    }

    Recording recording = start(target);
    if (recording != null) {
      commandTargets.put(sender.getName(), target.getUniqueId());
      tell(sender, ChatColor.GREEN + "Packetlogging started for " + target.getName());
      tell(sender, "You can find it under " + recording.file.toAbsolutePath());
    }
  }

  private void tell(CommandSender sender, String message) {
    String text = IntavePlugin.prefix() + message;
    if (sender instanceof Player) {
      UserRepository.userOf((Player) sender).sendMessage(text);
    } else {
      sender.sendMessage(text);
    }
  }

  public List<String> setPacketLoggingState(Player target, boolean enabled) {
    return target == null ? Collections.emptyList() : setPacketLoggingState(target.getUniqueId(), target, enabled);
  }

  public List<String> setPacketLoggingState(UUID userId, Player target, boolean enabled) {
    Recording recording;
    synchronized (this) {
      if (userId == null) return Collections.emptyList();
      if (enabled) {
        if (target != null && userId.equals(target.getUniqueId())) start(target);
        return Collections.emptyList();
      }
      recording = stop(userId);
    }
    return recording == null ? Collections.emptyList() : recording.readLines();
  }

  public synchronized Recording startRemoteRecording(Player target) {
    UUID id = target.getUniqueId();
    if (commandTargets.containsValue(id)) return recordings.get(id);
    return start(target);
  }

  private Recording start(Player target) {
    UUID id = target.getUniqueId();
    if (streams.containsKey(id)) return null;
    try {
      Path directory = Files.createDirectories(packetLogDirectory());
      String prefix = "intave-packetlog-" + target.getName() + "-" + LocalDateTime.now().format(FILE_DATE) + "-";
      Path file = Files.createTempFile(directory, prefix, ".txt");
      PrintStream stream = new PrintStream(new BufferedOutputStream(Files.newOutputStream(file)), false, "UTF-8");
      if (streams.isEmpty()) {
        PacketEventBus.addListener(monitor, PacketType.Client.values());
        PacketEventBus.addListener(monitor, PacketType.Server.values());
      }
      Recording recording = new Recording(id, file);
      recordings.put(id, recording);
      streams.put(id, stream);
      return recording;
    } catch (IOException exception) {
      plugin.logger().warn("Unable to start packet log for " + target.getName() + ": " + exception);
      return null;
    }
  }

  Path packetLogDirectory() {
    return plugin.dataFolder().toPath().resolve("packetlogs");
  }

  private Recording stop(UUID id) {
    closeStream(id);
    commandTargets.values().removeIf(id::equals);
    return recordings.remove(id);
  }

  private void closeStream(UUID id) {
    PrintStream stream = streams.remove(id);
    if (stream != null) {
      stream.close();
      if (streams.isEmpty()) PacketEventBus.removeListener(monitor);
    }
  }

  @BukkitEventSubscription
  public synchronized void onQuit(PlayerQuitEvent event) {
    UUID id = event.getPlayer().getUniqueId();
    closeStream(id);
    // Cloud STOP can arrive after the player disconnects and still needs the file.
    if (commandTargets.values().removeIf(id::equals)) recordings.remove(id);
  }

  @Override
  public synchronized void disable() {
    PacketEventBus.removeListener(monitor);
    streams.values().forEach(PrintStream::close);
    streams.clear();
    recordings.clear();
    commandTargets.clear();
  }

  private void logPacket(PacketEvent event) {
    User user = event.user();
    PrintStream stream = streamFor(user);
    if (stream == null) return;
    boolean inbound = event instanceof PacketReceiveEvent;
    PacketType type = inbound ? ((PacketReceiveEvent) event).packetId() : ((PacketSendEvent) event).packetType();
    stream.println(System.currentTimeMillis() % 1000 + (inbound ? " --in--> " : " <--out-- ")
      + type.lookupName() + (event.isCancelled() ? " (cancelled) " : " ") + PacketLogFormatter.describe(event.packet(), user));
  }

  public void logSystemMessage(User target, Supplier<String> messageSupplier) {
    PrintStream stream = streamFor(target);
    if (stream != null) stream.println(System.currentTimeMillis() % 1000 + " " + messageSupplier.get());
  }

  private PrintStream streamFor(User user) {
    if (streams.isEmpty() || user == null || !user.hasPlayer()) return null;
    try {
      return streams.get(user.id());
    } catch (IntaveInternalException playerGone) {
      return null;
    }
  }

  public final class Recording implements AutoCloseable {
    private final UUID userId;
    private final Path file;

    private Recording(UUID userId, Path file) {
      this.userId = userId;
      this.file = file;
    }

    public UUID userId() {
      return userId;
    }

    @Override
    public void close() {
      synchronized (PacketLogging.this) {
        if (recordings.get(userId) == this) stop(userId);
      }
    }

    public List<String> readLines() {
      try {
        return Files.readAllLines(file, StandardCharsets.UTF_8);
      } catch (IOException exception) {
        plugin.logger().warn("Unable to read packet log " + file + ": " + exception);
        return Collections.emptyList();
      }
    }
  }
}

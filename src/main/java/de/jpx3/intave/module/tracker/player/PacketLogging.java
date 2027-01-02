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

package de.jpx3.intave.module.tracker.player;

import ac.intave.access.IntaveInternalException;
import ac.intave.cloud.protocol.packets.player.ServerboundPacketLog;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.packet.CancellationPolicy;
import de.jpx3.intave.packet.ListenerPriority;
import de.jpx3.intave.packet.ListenerStage;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.event.*;
import de.jpx3.intave.resource.Resource;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.i18n.MessageRecipient;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UTFDataFormatException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public class PacketLogging extends Module {
  private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy-HH-mm-ss");
  private final Map<String, UUID> commandTargets = new HashMap<>();
  private final Map<UUID, Path> recordings = new HashMap<>();
  private final Map<UUID, PrintStream> streams = new ConcurrentHashMap<>();
  private final Map<UUID, Recording> remote = new ConcurrentHashMap<>();
  private final PacketSubscription monitor = PacketSubscription.of(
    ListenerStage.MUTABLE, ListenerPriority.LAST, CancellationPolicy.RECEIVE_CANCELLED, this::logPacket
  );

  public synchronized void togglePacketLogging(MessageRecipient sender, Player target) {
    UUID previous = commandTargets.remove(sender.name());
    if (previous != null) {
      if (!previous.equals(target.getUniqueId())) {
        sender.sendTranslatedMessage("packetlog.limit");
        sender.sendTranslatedMessage("packetlog.stopping", previous);
      } else {
        sender.sendTranslatedMessage("packetlog.stop");
      }
      stop(previous);
      return;
    }

    Path recording = start(target);
    if (recording != null) {
      commandTargets.put(sender.name(), target.getUniqueId());
      sender.sendTranslatedMessage("packetlog.start", target.getName());
      sender.sendTranslatedMessage("file.location", recording.toAbsolutePath());
    }
  }

  public List<String> setPacketLoggingState(Player target, boolean enabled) {
    return target == null ? Collections.emptyList() : setPacketLoggingState(target.getUniqueId(), target, enabled);
  }

  public List<String> setPacketLoggingState(UUID userId, Player target, boolean enabled) {
    Path recording;
    synchronized (this) {
      if (userId == null) {
        return Collections.emptyList();
      }
      if (enabled) {
        if (target != null && userId.equals(target.getUniqueId())) {
          start(target);
        }
        return Collections.emptyList();
      }
      recording = stop(userId);
    }
    if (recording == null) {
      return Collections.emptyList();
    }
    return Resources.resourceFromFile(recording.toFile()).readLines();
  }

  public synchronized Recording startRemoteRecording(Player target) {
    UUID id = target.getUniqueId();
    if (remote.containsKey(id)) {
      return null;
    }
    try {
      Recording recording = new Recording(id);
      startMonitor();
      remote.put(id, recording);
      return recording;
    } catch (IOException exception) {
      plugin.logger().warn("Unable to start cloud packet log for " + target.getName() + ": " + exception);
      return null;
    }
  }

  private void startMonitor() {
    if (streams.isEmpty() && remote.isEmpty()) {
      PacketEventBus.addListener(monitor, PacketType.Client.values());
      PacketEventBus.addListener(monitor, PacketType.Server.values());
    }
  }

  private Path start(Player target) {
    UUID id = target.getUniqueId();
    if (streams.containsKey(id)) {
      return null;
    }
    try {
      Path directory = Files.createDirectories(packetLogDirectory());
      String prefix = "intave-packetlog-" + target.getName() + "-" + LocalDateTime.now().format(FILE_DATE) + "-";
      Path file = Files.createTempFile(directory, prefix, ".txt");
      PrintStream stream = new PrintStream(new BufferedOutputStream(Files.newOutputStream(file)), false, "UTF-8");
      startMonitor();
      recordings.put(id, file);
      streams.put(id, stream);
      return file;
    } catch (IOException exception) {
      plugin.logger().warn("Unable to start packet log for " + target.getName() + ": " + exception);
      return null;
    }
  }

  Path packetLogDirectory() {
    return plugin.dataFolder().toPath().resolve("packetlogs");
  }

  private Path stop(UUID id) {
    closeStream(id);
    commandTargets.values().removeIf(id::equals);
    return recordings.remove(id);
  }

  private void closeStream(UUID id) {
    PrintStream stream = streams.remove(id);
    if (stream != null) {
      stream.close();
      stopMonitorIfIdle();
    }
  }

  private void stopMonitorIfIdle() {
    if (streams.isEmpty() && remote.isEmpty()) {
      PacketEventBus.removeListener(monitor);
    }
  }

  @BukkitEventSubscription
  public synchronized void onQuit(PlayerQuitEvent event) {
    UUID id = event.getPlayer().getUniqueId();
    closeStream(id);
    // The session keeps the sealed buffer for a STOP that arrives after logout.
    Recording recording = remote.get(id);
    if (recording != null) {
      recording.close();
    }
    if (commandTargets.values().removeIf(id::equals)) {
      recordings.remove(id);
    }
  }

  @Override
  public synchronized void disable() {
    PacketEventBus.removeListener(monitor);
    streams.values().forEach(PrintStream::close);
    streams.clear();
    remote.values().forEach(Recording::seal);
    remote.clear();
    recordings.clear();
    commandTargets.clear();
  }

  private void logPacket(PacketEvent event) {
    User user = event.user();
    log(user, () -> {
      boolean inbound = event instanceof PacketReceiveEvent;
      PacketType type = inbound ? ((PacketReceiveEvent) event).packetId() : ((PacketSendEvent) event).packetType();
      return System.currentTimeMillis() % 1000 + (inbound ? " --in--> " : " <--out-- ")
        + type.lookupName() + (event.isCancelled() ? " (cancelled) " : " ") + PacketLogFormatter.describe(event.packet(), user);
    });
  }

  public void logSystemMessage(User target, Supplier<String> messageSupplier) {
    log(target, () -> System.currentTimeMillis() % 1000 + " " + messageSupplier.get());
  }

  private void log(User user, Supplier<String> message) {
    if ((streams.isEmpty() && remote.isEmpty()) || user == null || !user.hasPlayer()) {
      return;
    }
    UUID id;
    try {
      id = user.id();
    } catch (IntaveInternalException playerGone) {
      return;
    }
    PrintStream local = streams.get(id);
    Recording cloud = remote.get(id);
    if (local == null && cloud == null) {
      return;
    }
    String line = message.get();
    if (local != null) {
      local.println(line);
    }
    if (cloud != null) {
      cloud.append(line);
    }
  }

  public final class Recording implements AutoCloseable {
    // Leave room for a final UTF line, framing and compression overhead below the 50 MiB wire limit.
    private static final int MAX_BYTES = 49 * 1024 * 1024;
    private final UUID userId;
    private final Resource data = Resources.memoryResource();
    private ByteArrayOutputStream compressed = new ByteArrayOutputStream();
    private DataOutputStream stream;
    private int lines;

    private Recording(UUID userId) throws IOException {
      this.userId = userId;
      stream = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(compressed)));
    }

    private synchronized void append(String line) {
      if (stream == null) {
        return;
      }
      try {
        // Use the packet's UTF representation so the byte count also bounds the upload.
        if (lines >= ServerboundPacketLog.MAX_PACKET_LOG_LINES - 1 || stream.size() >= MAX_BYTES) {
          stream.writeUTF("[packet log truncated at upload limit]");
          lines++;
          seal();
          return;
        }
        try {
          stream.writeUTF(line);
        } catch (UTFDataFormatException tooLong) {
          stream.writeUTF("[packet log entry exceeds UTF limit]");
        }
        lines++;
      } catch (IOException failure) {
        seal();
        plugin.logger().warn("Unable to record cloud packet log for " + userId + ": " + failure);
      }
    }

    private synchronized void seal() {
      if (stream == null) {
        return;
      }
      try {
        stream.close();
        // MemoryResource copies the entire previous value on each stream write.
        data.write(compressed.toByteArray());
      } catch (IOException failure) {
        plugin.logger().warn("Unable to close cloud packet log for " + userId + ": " + failure);
      } finally {
        stream = null;
        compressed = null;
      }
    }

    public UUID userId() {
      return userId;
    }

    @Override
    public void close() {
      synchronized (PacketLogging.this) {
        if (remote.remove(userId, this)) {
          seal();
          stopMonitorIfIdle();
        }
      }
    }

    public List<String> readLines() {
      try (DataInputStream input = new DataInputStream(new BufferedInputStream(new GZIPInputStream(data.read())))) {
        List<String> result = new ArrayList<>(lines);
        for (int i = 0; i < lines; i++) {
          result.add(input.readUTF());
        }
        return result;
      } catch (IOException exception) {
        plugin.logger().warn("Unable to read cloud packet log for " + userId + ": " + exception);
        return Collections.emptyList();
      }
    }
  }
}

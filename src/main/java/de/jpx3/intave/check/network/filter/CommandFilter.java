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

package de.jpx3.intave.check.network.filter;

import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import com.google.common.collect.ImmutableSet;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.network.Filter;
import de.jpx3.intave.command.stages.BaseStage;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.immutable.OutboundChat;
import de.jpx3.intave.packet.contract.mutable.*;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.logging.Logger;

import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_19;

public final class CommandFilter extends MetaCheckPart<Filter, CommandFilter.Metadata> {
  private static final Set<String> COMMAND_LABELS = ImmutableSet.of("intave", "iac", "intave:intave", "intave:iac");
  private static final String COMMAND_HIDER_SUFFIX = "commandhider#";
  private static final long COMMAND_HIDER_LIFETIME = TimeUnit.SECONDS.toNanos(10);
  private static final int NOTICE_LIMIT = 20;
  private static final String COMMAND_HIDER_NOTICE = "You may see intavecommandhider#...# or iaccommandhider#...# in server logs. "
    + "Intave uses these markers to hide its commands from players without permission.";
  private final Deque<Long> noticeTimes = new ArrayDeque<>(NOTICE_LIMIT);
  private final Logger logger;
  private final LongSupplier nanoTime;
  private final Map<String, String> redirects = new LinkedHashMap<>();
  private final Map<String, String> shortcuts = new LinkedHashMap<>();

  public CommandFilter(Filter parent, @Nullable ConfigurationSection reroute) {
    this(parent, reroute, IntaveLogger.logger(), System::nanoTime);
  }

  public CommandFilter(Filter parent, @Nullable ConfigurationSection reroute, @Nullable Logger logger, LongSupplier nanoTime) {
    super(parent, Metadata.class);
    this.logger = logger;
    this.nanoTime = nanoTime;
    if (reroute == null) return;
    for (String key : reroute.getKeys(false)) {
      String target = reroute.getString(key);
      if (target == null || target.toLowerCase(Locale.ROOT).contains("root")) continue;
      String label = key.toLowerCase(Locale.ROOT);
      redirects.put(label, target);
      if (!label.matches("/[^/\\s]+") || !target.startsWith("/")) continue;
      String[] parts = target.substring(1).trim().split(" ", 2);
      if (COMMAND_LABELS.contains(parts[0].toLowerCase(Locale.ROOT))) {
        shortcuts.put(label, parts.length == 1 ? "" : parts[1]);
      }
    }
  }

  @OnSend
  public void sendCommands(Player player, MutableCommandsPacket packet) {
    if (!permitted(player)) {
      packet.removeServerCommandsIf(CommandFilter::isIntaveLabel);
      return;
    }
    shortcuts.forEach((label, path) -> {
      if (BaseStage.singletonInstance().canSuggest(player, path)) packet.addServerCommand(label.substring(1));
    });
  }

  @OnReceive(cancellationPolicy = RECEIVE_CANCELLED)
  public void receiveChat(User user, MutableChatInPacket packet) {
    if (user.protocolVersion() >= VER_1_19) return;
    setTextIfChanged(packet, rewriteCommand(user, packet.text()));
  }

  @OnReceive(cancellationPolicy = RECEIVE_CANCELLED)
  public void receiveCommand(User user, MutableChatCommand packet) {
    if (packet.hasSignedArguments()) return;
    rewriteSlashlessCommand(user, packet);
  }

  @OnReceive(cancellationPolicy = RECEIVE_CANCELLED)
  public void receiveCompletionRequest(User user, MutableTabCompleteRequestPacket packet) {
    boolean slashless = packet.assumeCommand() && !packet.text().startsWith("/");
    String input = slashless ? "/" + packet.text() : packet.text();
    if (!shortcuts.isEmpty()) {
      Map<Integer, Completion> pending = metaOf(user).pending;
      int id = packet.transactionId();
      pending.remove(id);
      int space = input.indexOf(' ');
      String label = (space < 0 ? input : input.substring(0, space)).toLowerCase(Locale.ROOT);
      if (space < 0 && label.startsWith("/") && shortcuts.keySet().stream().anyMatch(key -> key.startsWith(label))) {
        // Keep the typed prefix so the server can also return unrelated command names.
        pending.put(id, new Completion(label, null, slashless));
        return;
      }
      String path = shortcuts.get(label);
      if (space >= 0 && path != null) {
        String target = redirects.get(label).trim();
        if (!BaseStage.singletonInstance().canSuggest(user.player(), path)) {
          String targetLabel = target.substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
          packet.setText((slashless ? "" : "/") + createCommandHiderMarker(user, targetLabel));
          return;
        }
        pending.put(id, new Completion(label, target, slashless));
        // Preserve the empty last argument and the exact casing of partial player names.
        packet.setText((slashless ? target.substring(1) : target) + input.substring(space));
        return;
      }
    }
    if (slashless) rewriteSlashlessCommand(user, packet);
    else setTextIfChanged(packet, rewriteCommand(user, input));
  }

  private void rewriteSlashlessCommand(User user, MutableTextual packet) {
    String command = rewriteCommand(user, "/" + packet.text());
    setTextIfChanged(packet, command.startsWith("/") ? command.substring(1) : command);
  }

  private void setTextIfChanged(MutableTextual packet, String text) {
    if (!packet.text().equals(text)) packet.setText(text);
  }

  private String rewriteCommand(User user, String original) {
    String replacement = original;
    String command = original.trim().toLowerCase(Locale.ROOT);
    for (Map.Entry<String, String> entry : redirects.entrySet()) {
      if (command.startsWith(entry.getKey())) {
        if (shortcuts.containsKey(entry.getKey()) && command.length() > entry.getKey().length()
          && command.charAt(entry.getKey().length()) != ' ') continue;
        replacement = entry.getValue() + command.substring(entry.getKey().length());
        command = replacement.trim().toLowerCase(Locale.ROOT);
      }
    }
    int firstSpace = command.indexOf(' ');
    String label = firstSpace < 0 ? command : command.substring(0, firstSpace);
    if (label.startsWith("/") && COMMAND_LABELS.contains(label.substring(1)) && !permitted(user.player())) {
      replacement = "/" + createCommandHiderMarker(user, label.substring(1));
    }
    return replacement;
  }

  private String createCommandHiderMarker(User user, String label) {
    if (logger != null && reserveNotice()) logger.info(COMMAND_HIDER_NOTICE);
    String marker = label + COMMAND_HIDER_SUFFIX + UUID.randomUUID() + "#";
    long now = nanoTime.getAsLong();
    activeCommandHiderMarkers(user, now).put(marker, now);
    return marker;
  }

  // All player connections share this filter. Keep only the last 20 notice timestamps.
  private synchronized boolean reserveNotice() {
    long now = nanoTime.getAsLong();
    if (noticeTimes.size() == NOTICE_LIMIT) {
      if (now - noticeTimes.getFirst() < TimeUnit.SECONDS.toNanos(1)) return false;
      noticeTimes.removeFirst();
    }
    noticeTimes.addLast(now);
    return true;
  }

  private Map<String, Long> activeCommandHiderMarkers(User user, long now) {
    Map<String, Long> markers = metaOf(user).commandHiderMarkers;
    if (markers.isEmpty()) return markers;
    // Insertion order lets us stop at the first unexpired command.
    Iterator<Long> times = markers.values().iterator();
    while (times.hasNext() && now - times.next() >= COMMAND_HIDER_LIFETIME) times.remove();
    return markers;
  }

  @OnSend
  public void sendSystemChat(User user, MutableOutboundChat packet) {
    if (packet.channel() != OutboundChat.Channel.SYSTEM) return;
    Map<String, Long> markers = activeCommandHiderMarkers(user, nanoTime.getAsLong());
    if (markers.isEmpty()) return;
    ChatComponent original = packet.message();
    ChatComponent rewritten = original.mapStrings(text -> {
      if (!text.contains(COMMAND_HIDER_SUFFIX)) return text;
      for (String marker : markers.keySet()) {
        if (text.contains(marker)) text = text.replace(marker, marker.substring(0, marker.indexOf(COMMAND_HIDER_SUFFIX)));
      }
      return text;
    });
    if (rewritten != original) packet.setMessage(rewritten);
  }

  @OnSend(cancellationPolicy = RECEIVE_CANCELLED)
  public void sendCompletions(User user, MutableTabCompleteResponsePacket packet) {
    Player player = user.player();
    Completion request = shortcuts.isEmpty() ? null : metaOf(user).pending.remove(packet.transactionId());
    if (request != null && request.target != null) {
      if (!BaseStage.singletonInstance().canSuggest(player, shortcuts.get(request.label))) {
        packet.removeSuggestionsIf(s -> true);
        return;
      }
      int start = packet.replacementStart();
      if (start >= request.target.length()) {
        packet.setReplacementRange(start + request.label.length() - request.target.length(), packet.replacementLength());
      }
    }
    // ViaVersion can replace the command name from the start of the input or just after '/'.
    int start = packet.replacementStart();
    boolean root = start == 0 || start == 1;
    Supplier<Boolean> visible = Suppliers.memoize(() -> permitted(player));
    packet.removeSuggestionsIf(s -> {
      // Legacy replies lack a replacement range. A namespace still distinguishes a label from a player name.
      boolean command = root || s.startsWith("/") || start == -1 && s.indexOf(':') >= 0;
      if (command && isIntaveLabel(s) && !visible.get()) return true;
      if (shortcuts.isEmpty() || !root && !s.startsWith("/")) return false;
      String path = shortcuts.get((s.startsWith("/") ? s : "/" + s).toLowerCase(Locale.ROOT));
      return path != null && !BaseStage.singletonInstance().canSuggest(player, path);
    });
    if (request != null && request.target == null) {
      completeLabel(player, request, packet);
    }
  }

  private void completeLabel(Player player, Completion request, MutableTabCompleteResponsePacket packet) {
    int start = packet.replacementStart();
    boolean empty = start >= 0 && packet.suggestions().isEmpty();
    if (!empty && start > 1) return;
    for (Map.Entry<String, String> shortcut : shortcuts.entrySet()) {
      String label = shortcut.getKey();
      if (!label.startsWith(request.label) || !BaseStage.singletonInstance().canSuggest(player, shortcut.getValue())) continue;
      if (empty) {
        // An empty Brigadier result can have a zero-length range anywhere in the input.
        start = request.slashless ? 0 : 1;
        packet.setReplacementRange(start, request.label.length() - 1);
        empty = false;
      }
      packet.addSuggestion(start == 1 || request.slashless ? label.substring(1) : label);
    }
  }

  public static final class Metadata extends CheckCustomMetadata {
    private final Map<String, Long> commandHiderMarkers = new LinkedHashMap<>();
    // Modern requests may complete out of order. Legacy requests share ID zero.
    private final Map<Integer, Completion> pending = new LinkedHashMap<Integer, Completion>() {
      @Override protected boolean removeEldestEntry(Map.Entry<Integer, Completion> eldest) {
        return size() > 32;
      }
    };
  }

  private static final class Completion {
    final String label;
    final String target;
    final boolean slashless;

    Completion(String label, @Nullable String target, boolean slashless) {
      this.label = label;
      this.target = target;
      this.slashless = slashless;
    }
  }

  private static boolean isIntaveLabel(String label) {
    String name = label.startsWith("/") ? label.substring(1) : label;
    return COMMAND_LABELS.contains(name.toLowerCase(Locale.ROOT));
  }

  private static boolean permitted(Player player) {
    return BaseStage.singletonInstance().hasAccessibleCommand(player);
  }
}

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

import ac.intave.cloud.protocol.packets.player.violation.ViolationAggregation;
import ac.intave.cloud.protocol.packets.player.violation.ViolationHistorySession;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.i18n.MessageRecipient;
import de.jpx3.intave.user.storage.StorageViolationEvent;
import de.jpx3.intave.user.storage.StorageViolationEvents;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

final class HistoryView {
  private static final int PAGE_SIZE = 8;
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());
  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
  private static final DateTimeFormatter PRECISE_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z", Locale.ROOT);
  private static final DateTimeFormatter PRECISE_TIME = DateTimeFormatter.ofPattern("HH:mm:ss z", Locale.ROOT);
  // The cloud supplies session lists without IDs. Keep the numbering stable while a viewer pages through a list.
  private static final Cache<List<String>, List<Session>> RECENT = CacheBuilder.newBuilder()
    .maximumSize(128).expireAfterAccess(5, TimeUnit.MINUTES).build();
  private final int session;
  private final int page;

  private HistoryView(int session, int page) {
    this.session = session;
    this.page = page;
  }

  static HistoryView parse(String[] args) {
    if (args == null || args.length == 0) return new HistoryView(0, 1);
    int index = 0, session = 0, page = 1;
    try {
      if (args[index].equalsIgnoreCase("session") && args.length >= 2) {
        session = Integer.parseInt(args[1]);
        if (session < 1) return null;
        index += 2;
      }
      if (index < args.length) {
        if (!args[index].equalsIgnoreCase("page") || args.length != index + 2) return null;
        page = Integer.parseInt(args[index + 1]);
      }
      return page > 0 ? new HistoryView(session, page) : null;
    } catch (NumberFormatException ignored) {
      return null;
    }
  }

  void showCloud(MessageRecipient sender, String name, List<ViolationHistorySession> history) {
    List<Session> sessions = new ArrayList<>();
    for (ViolationHistorySession source : history) {
      Session group = new Session();
      group.label = source.violationAggregates().stream().map(ViolationAggregation::checkName)
        .distinct().limit(2).collect(Collectors.joining(", "));
      if (source.startedAtMillis() != null) group.describeTiming(sender, source);
      for (ViolationAggregation entry : source.violationAggregates()) {
        group.rows.add(sender.translation("history.aggregate", entry.checkName(), entry.cumulativeCount(), entry.checkMessage()));
        group.count += entry.cumulativeCount();
      }
      sessions.add(group);
    }
    show(sender, name, sessions);
  }

  void showLocal(MessageRecipient sender, String name, StorageViolationEvents history) {
    Map<Long, Session> sessions = new TreeMap<>(Collections.reverseOrder());
    history.stream().sorted(Comparator.comparingLong(StorageViolationEvent::timestamp).reversed()).forEach(entry -> {
      Session group = sessions.computeIfAbsent(entry.sessionStart(), start -> {
        Session session = new Session();
        session.undated = start == 0;
        if (!session.undated) session.label = date(start);
        return session;
      });
      group.rows.add(sender.translation("history.localEntry", date(entry.timestamp()), entry.checkName(),
        entry.violationLevel(), entry.details()));
      group.count++;
    });
    show(sender, name, new ArrayList<>(sessions.values()));
  }

  private void show(MessageRecipient sender, String name, List<Session> sessions) {
    RECENT.put(cacheKey(sender, name), sessions);
    render(sender, name, sessions);
  }

  boolean showCached(MessageRecipient sender, String name) {
    List<Session> sessions = RECENT.getIfPresent(cacheKey(sender, name));
    if (sessions == null) return false;
    render(sender, name, sessions);
    return true;
  }

  private List<String> cacheKey(MessageRecipient sender, String name) {
    return Arrays.asList(sender.name(), sender.language().name(), name.toLowerCase(Locale.ROOT));
  }

  private void render(MessageRecipient sender, String name, List<Session> sessions) {
    if (sessions.isEmpty()) {
      sender.sendTranslatedMessage("history.emptyFor", name);
      return;
    }
    if (session > sessions.size()) {
      sender.sendTranslatedMessage("history.noSession", session, sessions.size());
      return;
    }
    String command = "/intave history " + name;
    Session selected = session == 0 ? null : sessions.get(session - 1);
    int size = selected == null ? sessions.size() : selected.rows.size();
    int pages = Math.max(1, (size + PAGE_SIZE - 1) / PAGE_SIZE);
    if (page > pages) {
      sender.sendTranslatedMessage("history.noPage", page, pages);
      return;
    }
    if (selected == null) {
      sender.sendTranslatedMessage("history.sessions", name, page, pages);
    } else {
      sender.sendTranslatedMessage("history.sessionTitle", name, selected.title(sender, session), selected.label, page, pages);
      selected.details.forEach(sender::sendMessage);
      command += " session " + session;
      if (size == 0) sender.sendTranslatedMessage("history.empty");
    }
    int first = (page - 1) * PAGE_SIZE;
    for (int i = first; i < Math.min(size, first + PAGE_SIZE); i++) {
      if (selected == null) {
        Session group = sessions.get(i);
        String row = sender.translation("history.sessionRow", group.title(sender, i + 1), group.summary(), group.count);
        link(sender, row, command + " session " + (i + 1), group.hover());
      } else {
        sender.sendMessage(selected.rows.get(i));
      }
    }
    if (page > 1) link(sender, sender.translation("history.previous"), command + " page " + (page - 1));
    if (page < pages) link(sender, sender.translation("history.next"), command + " page " + (page + 1));
    if (selected != null) link(sender, sender.translation("history.back"), "/intave history " + name + " page " + ((session - 1) / PAGE_SIZE + 1));
  }

  private static String date(long time) {
    return DATE.format(Instant.ofEpochMilli(time));
  }

  private static void link(MessageRecipient sender, String label, String command) {
    link(sender, label, command, null);
  }

  private static void link(MessageRecipient sender, String label, String command, String hover) {
    if (sender instanceof User) {
      TextComponent text = new TextComponent(TextComponent.fromLegacyText(label));
      text.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command));
      if (hover != null) {
        text.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, TextComponent.fromLegacyText(hover)));
      }
      ((User) sender).sendRichMessage(text);
    } else {
      sender.sendMessage(label + "  " + command);
    }
  }

  private static final class Session {
    String label = "";
    String timeSummary;
    List<String> details = Collections.emptyList();
    boolean undated;
    long count;
    final List<String> rows = new ArrayList<>();

    void describeTiming(MessageRecipient sender, ViolationHistorySession source) {
      ZonedDateTime start = Instant.ofEpochMilli(source.startedAtMillis()).atZone(DATE.getZone());
      String period;
      String preciseEnd;
      if (source.stoppedAtMillis() == null) {
        preciseEnd = "§a" + sender.translation("history.ongoing");
        period = start.format(DATE) + "  " + preciseEnd;
      } else {
        ZonedDateTime stop = Instant.ofEpochMilli(source.stoppedAtMillis()).atZone(DATE.getZone());
        boolean sameDay = start.toLocalDate().equals(stop.toLocalDate());
        period = start.format(DATE) + "–" + stop.format(sameDay ? TIME : DATE);
        preciseEnd = stop.format(sameDay ? PRECISE_TIME : PRECISE_DATE);
      }
      String total = playtime(source.playtimeTicks());
      timeSummary = period + "  §b" + total;
      details = Arrays.asList(
        sender.translation("history.period", start.format(PRECISE_DATE), preciseEnd, source.joins()),
        sender.translation("history.playtime", total, playtime(source.activeTicks()), playtime(source.passiveTicks()))
      );
    }

    String summary() {
      return timeSummary == null ? label : timeSummary;
    }

    String hover() {
      return details.isEmpty() ? null : "§b" + label + "\n" + String.join("\n", details);
    }

    private String playtime(long ticks) {
      if (ticks <= 0) return "0s";
      if (ticks < 20) return "<1s";
      long seconds = ticks / 20;
      StringJoiner parts = new StringJoiner(" ");
      if (seconds >= 3600) parts.add(seconds / 3600 + "h");
      if (seconds / 60 % 60 != 0) parts.add(seconds / 60 % 60 + "m");
      if (seconds % 60 != 0) parts.add(seconds % 60 + "s");
      return parts.toString();
    }

    String title(MessageRecipient sender, int number) {
      return undated ? sender.translation("history.undated") : sender.translation("history.session", number);
    }
  }
}

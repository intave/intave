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
import de.jpx3.intave.IntavePlugin;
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
    .maximumSize(128)
    .expireAfterAccess(5, TimeUnit.MINUTES)
    .build();

  private final int sessionNumber;
  private final int page;

  private HistoryView(int sessionNumber, int page) {
    this.sessionNumber = sessionNumber;
    this.page = page;
  }

  static HistoryView parse(String[] args) {
    if (args == null || args.length == 0) {
      return new HistoryView(0, 1);
    }
    int index = 0;
    int sessionNumber = 0;
    int page = 1;
    try {
      if (args.length >= 2 && args[0].equalsIgnoreCase("session")) {
        sessionNumber = Integer.parseInt(args[1]);
        if (sessionNumber < 1) {
          return null;
        }
        index = 2;
      }
      if (index < args.length) {
        if (args.length != index + 2 || !args[index].equalsIgnoreCase("page")) {
          return null;
        }
        page = Integer.parseInt(args[index + 1]);
      }
      return page > 0 ? new HistoryView(sessionNumber, page) : null;
    } catch (NumberFormatException ignored) {
      return null;
    }
  }

  void showCloud(MessageRecipient sender, String name, List<ViolationHistorySession> history) {
    List<Session> sessions = new ArrayList<>(history.size());
    for (ViolationHistorySession source : history) {
      sessions.add(new Session(sender, source));
    }
    show(sender, name, sessions);
  }

  void showLocal(MessageRecipient sender, String name, StorageViolationEvents history) {
    Map<Long, Session> sessions = new TreeMap<>(Collections.reverseOrder());
    history.stream()
      .sorted(Comparator.comparingLong(StorageViolationEvent::timestamp).reversed())
      .forEach(entry -> sessions.computeIfAbsent(entry.sessionStart(), Session::new).addLocalEntry(sender, entry));
    show(sender, name, new ArrayList<>(sessions.values()));
  }

  private void show(MessageRecipient sender, String name, List<Session> sessions) {
    RECENT.put(cacheKey(sender, name), sessions);
    render(sender, name, sessions);
  }

  boolean showCached(MessageRecipient sender, String name) {
    List<Session> sessions = RECENT.getIfPresent(cacheKey(sender, name));
    if (sessions == null) {
      return false;
    }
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
    if (sessionNumber > sessions.size()) {
      sender.sendTranslatedMessage("history.noSession", sessionNumber, sessions.size());
      return;
    }

    Session selected = sessionNumber == 0 ? null : sessions.get(sessionNumber - 1);
    int size = selected == null ? sessions.size() : selected.rows.size();
    int pages = Math.max(1, (size + PAGE_SIZE - 1) / PAGE_SIZE);
    if (page > pages) {
      sender.sendTranslatedMessage("history.noPage", page, pages);
      return;
    }

    String historyCommand = IntavePlugin.command().path() + " history " + name;
    String pageCommand = historyCommand;
    int first = (page - 1) * PAGE_SIZE;
    int end = Math.min(size, first + PAGE_SIZE);
    if (selected == null) {
      sender.sendTranslatedMessage("history.sessions", name, page, pages);
      for (int i = first; i < end; i++) {
        Session session = sessions.get(i);
        String row = sender.translation("history.sessionRow", session.title(sender, i + 1), session.summary(), session.count);
        link(sender, row, historyCommand + " session " + (i + 1), session.hover());
      }
    } else {
      pageCommand += " session " + sessionNumber;
      sender.sendTranslatedMessage("history.sessionTitle", name, selected.title(sender, sessionNumber), selected.label, page, pages);
      selected.details.forEach(sender::sendMessage);
      if (selected.rows.isEmpty()) {
        sender.sendTranslatedMessage("history.empty");
      } else {
        selected.rows.subList(first, end).forEach(sender::sendMessage);
      }
    }

    if (page > 1) {
      link(sender, sender.translation("history.previous"), pageCommand + " page " + (page - 1));
    }
    if (page < pages) {
      link(sender, sender.translation("history.next"), pageCommand + " page " + (page + 1));
    }
    if (selected != null) {
      int listPage = (sessionNumber - 1) / PAGE_SIZE + 1;
      link(sender, sender.translation("history.back"), historyCommand + " page " + listPage);
    }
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
    private final String label;
    private final boolean undated;
    private final List<String> rows = new ArrayList<>();
    private List<String> details = Collections.emptyList();
    private String timeSummary;
    private long count;

    private Session(long startedAt) {
      undated = startedAt == 0;
      label = undated ? "" : date(startedAt);
    }

    private Session(MessageRecipient sender, ViolationHistorySession source) {
      undated = false;
      label = source.violationAggregates().stream()
        .map(ViolationAggregation::checkName)
        .distinct()
        .limit(2)
        .collect(Collectors.joining(", "));
      if (source.startedAtMillis() != null) {
        describeTiming(sender, source);
      }
      for (ViolationAggregation entry : source.violationAggregates()) {
        rows.add(sender.translation("history.aggregate", entry.checkName(), entry.cumulativeCount(), entry.checkMessage()));
        count += entry.cumulativeCount();
      }
    }

    private void addLocalEntry(MessageRecipient sender, StorageViolationEvent entry) {
      rows.add(sender.translation("history.localEntry", date(entry.timestamp()), entry.checkName(),
        entry.violationLevel(), entry.details()));
      count++;
    }

    private void describeTiming(MessageRecipient sender, ViolationHistorySession source) {
      ZonedDateTime start = Instant.ofEpochMilli(source.startedAtMillis()).atZone(DATE.getZone());
      String period;
      String preciseEnd;
      if (source.stoppedAtMillis() == null) {
        preciseEnd = sender.translation("history.ongoing");
        period = start.format(DATE) + "  " + preciseEnd;
      } else {
        ZonedDateTime stop = Instant.ofEpochMilli(source.stoppedAtMillis()).atZone(DATE.getZone());
        boolean sameDay = start.toLocalDate().equals(stop.toLocalDate());
        period = start.format(DATE) + "–" + stop.format(sameDay ? TIME : DATE);
        preciseEnd = stop.format(sameDay ? PRECISE_TIME : PRECISE_DATE);
      }
      String total = playtime(source.playtimeTicks());
      timeSummary = period + "  " + total;
      details = Arrays.asList(
        sender.translation("history.period", start.format(PRECISE_DATE), preciseEnd, source.joins()),
        sender.translation("history.playtime", total, playtime(source.activeTicks()), playtime(source.passiveTicks()))
      );
    }

    private String summary() {
      return timeSummary == null ? label : timeSummary;
    }

    private String hover() {
      if (details.isEmpty()) {
        return null;
      }
      String timing = String.join("\n", details);
      return label.isEmpty() ? timing : IntavePlugin.defaultColor() + label + "\n" + timing;
    }

    private String playtime(long ticks) {
      if (ticks <= 0) {
        return "0s";
      }
      if (ticks < 20) {
        return "<1s";
      }
      long seconds = ticks / 20;
      StringJoiner parts = new StringJoiner(" ");
      if (seconds >= 3600) {
        parts.add(seconds / 3600 + "h");
      }
      if (seconds / 60 % 60 != 0) {
        parts.add(seconds / 60 % 60 + "m");
      }
      if (seconds % 60 != 0) {
        parts.add(seconds % 60 + "s");
      }
      return parts.toString();
    }

    private String title(MessageRecipient sender, int number) {
      return undated ? sender.translation("history.undated") : sender.translation("history.session", number);
    }
  }
}

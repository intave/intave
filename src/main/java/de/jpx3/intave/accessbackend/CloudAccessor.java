package de.jpx3.intave.accessbackend;

import ac.intave.access.cloud.CloudAccess;
import ac.intave.access.cloud.Playtime;
import ac.intave.access.cloud.ViolationAggregate;
import ac.intave.access.cloud.ViolationHistorySession;
import ac.intave.cloud.protocol.packets.player.playtime.PlaytimeOfDay;
import de.jpx3.intave.cloud.Cloud;
import de.jpx3.intave.user.UserRepository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class CloudAccessor {
  private CloudAccessor() {
  }

  static CloudAccess create(Cloud cloud) {
    return new CloudAccess(cloud::isConnected, cloud::supports,
      id -> cloud.violationHistory(UserRepository.userOf(id)).thenApply(CloudAccessor::sessions),
      id -> cloud.playtimeHistory(UserRepository.userOf(id)).thenApply(CloudAccessor::days));
  }

  private static List<ViolationHistorySession> sessions(
    List<ac.intave.cloud.protocol.packets.player.violation.ViolationHistorySession> history
  ) {
    List<ViolationHistorySession> result = new ArrayList<>(history.size());
    history.forEach(session -> {
      List<ViolationAggregate> rows = new ArrayList<>();
      session.violationAggregates().forEach(entry ->
        rows.add(new ViolationAggregate(entry.checkName(), entry.checkMessage(), entry.cumulativeCount())));
      if (session.startedAtMillis() == null) {
        result.add(new ViolationHistorySession(rows));
      } else {
        Instant start = Instant.ofEpochMilli(session.startedAtMillis());
        Instant stop = session.stoppedAtMillis() == null ? null : Instant.ofEpochMilli(session.stoppedAtMillis());
        result.add(new ViolationHistorySession(start, stop, session.activeTicks(), session.passiveTicks(), session.joins(), rows));
      }
    });
    return result;
  }

  private static Map<LocalDate, Playtime> days(PlaytimeOfDay[] entries) {
    Map<LocalDate, Playtime> days = new TreeMap<>();
    for (PlaytimeOfDay entry : entries) {
      days.merge(LocalDate.parse(entry.date()), new Playtime(entry.activeTicks(), entry.passiveTicks()), Playtime::plus);
    }
    return days;
  }
}

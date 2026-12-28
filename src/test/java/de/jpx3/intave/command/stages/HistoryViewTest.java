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
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.command.TestCommandRegistration;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.user.i18n.MessageRecipient;
import de.jpx3.intave.user.storage.LongTermViolationStorage;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.ChatColor;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class HistoryViewTest {
  private final List<String> messages = new ArrayList<>();
  private final MessageRecipient console = new MessageRecipient() {
    public String name() { return "Console"; }
    public Language language() { return Language.ENGLISH; }
    public void sendMessage(String message) { messages.add(message); }
  };

  @Test
  void cloudPagesOpenTheRequestedSessionAndPreserveAggregateCounts() {
    var session = new ViolationHistorySession(List.of(new ViolationAggregation("Movement", "Moved too quickly", 3)));
    var history = Collections.nCopies(10, session);
    HistoryView.parse(new String[]{"page", "2"}).showCloud(console, "Ava", history);
    assertTrue(messages.getFirst().startsWith(IntavePlugin.prefix()));
    assertTrue(messages.get(1).startsWith(IntavePlugin.defaultColor() + "- "));
    assertTrue(messages.stream().anyMatch(s -> s.endsWith("/intave history Ava session 9")));
    assertTrue(messages.stream().map(ChatColor::stripColor).anyMatch(s -> s.contains("3 recorded")));
    assertTrue(messages.stream().anyMatch(s -> s.contains("Movement")));
    assertFalse(messages.stream().anyMatch(s -> s.contains("ongoing") || s.contains("1970")));
    assertTrue(messages.stream().noneMatch(s -> s.endsWith("session 8")));
    messages.clear();
    HistoryView.parse(new String[]{"session", "9", "page", "1"}).showCloud(console, "Ava", history);
    assertTrue(messages.stream().anyMatch(s -> s.contains("×3") && s.contains("Moved too quickly")));
    assertTrue(messages.stream().anyMatch(s -> s.endsWith("/intave history Ava page 2")));
  }

  @Test
  void sessionPagesUseTheServerLayoutAndKeepNavigationWithinTheSession() {
    var entry = new ViolationAggregation("Movement", "Invalid jump", 3);
    var session = new ViolationHistorySession(Collections.nCopies(9, entry));
    String color = IntavePlugin.defaultColor();
    HistoryView.parse(new String[]{"session", "1"}).showCloud(console, "Ava", List.of(session));
    assertTrue(messages.getFirst().startsWith(IntavePlugin.prefix() + ChatColor.RED + "Ava" + color));
    assertEquals(color + "- " + ChatColor.RED + "Movement" + color + "  ×3  Invalid jump", messages.get(1));
    assertTrue(messages.stream().anyMatch(s -> s.endsWith("/intave history Ava session 1 page 2")));

    messages.clear();
    assertTrue(HistoryView.parse(new String[]{"session", "1", "page", "2"}).showCached(console, "Ava"));
    assertEquals(1, messages.stream().filter(s -> s.contains("Invalid jump")).count());
    assertTrue(messages.stream().anyMatch(s -> s.endsWith("/intave history Ava session 1 page 1")));
    assertEquals(color + "[" + ChatColor.RED + "All sessions" + color + "]  /intave history Ava page 1", messages.getLast());
  }

  @Test
  void completedSessionsShowBothDatesAndRecordedPlaytimeAcrossMidnight() {
    long start = LocalDateTime.of(2026, 2, 2, 23, 40, 15).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    long stop = LocalDateTime.of(2026, 2, 3, 1, 10, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    var session = new ViolationHistorySession(start, stop, 72_000, 6_300, 2,
      List.of(new ViolationAggregation("Movement", "Invalid jump", 7)));
    HistoryView.parse(null).showCloud(console, "Ava", List.of(session));
    assertTrue(messages.stream().map(ChatColor::stripColor).anyMatch(s ->
      s.contains("2026-02-02 23:40–2026-02-03 01:10") && s.contains("1h 5m 15s") && s.contains("7 recorded")));
    messages.clear();
    assertTrue(HistoryView.parse(new String[]{"session", "1"}).showCached(console, "Ava"));
    assertTrue(messages.stream().map(ChatColor::stripColor).anyMatch(s ->
      s.contains("2026-02-02 23:40:15") && s.contains("2026-02-03 01:10:30") && s.contains("Joins 2")));
    assertTrue(messages.stream().map(ChatColor::stripColor).anyMatch(s ->
      s.contains("Playtime 1h 5m 15s") && s.contains("Active 1h  AFK 5m 15s")));
    assertTrue(messages.stream().anyMatch(s -> s.contains("×7") && s.contains("Invalid jump")));
  }

  @Test
  void shortSameDaySessionsUseCompactTimesAndLocalizedDetails() {
    MessageRecipient german = new MessageRecipient() {
      public String name() { return "Review"; }
      public Language language() { return Language.GERMAN; }
      public void sendMessage(String message) { messages.add(ChatColor.stripColor(message)); }
    };
    long start = LocalDateTime.of(2026, 2, 2, 10, 15).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    var session = new ViolationHistorySession(start, start + 60_000, 10, 0, 1,
      List.of(new ViolationAggregation("Speed", "Sprint", 1)));
    HistoryView.parse(null).showCloud(german, "Ava", List.of(session));
    assertTrue(messages.stream().anyMatch(s -> s.contains("Sitzung 1") && s.contains("2026-02-02 10:15–10:16")));
    assertTrue(HistoryView.parse(new String[]{"session", "1"}).showCached(german, "Ava"));
    assertTrue(messages.stream().anyMatch(s -> s.contains("Spielzeit <1s") && s.contains("Aktiv <1s  AFK 0s")));
  }

  @Test
  void playerLinksKeepTheDisplayedSessionsAvailableForNavigation() throws Exception {
    List<BaseComponent> links = new ArrayList<>();
    User viewer = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "name" -> "Reviewer";
        case "language" -> Language.ENGLISH;
        case "sendRichMessage" -> links.add((BaseComponent) args[0]);
        case "sendMessage" -> messages.add((String) args[0]);
        default -> InvocationHandler.invokeDefault(proxy, method, args);
      });
    var session = new ViolationHistorySession(1_770_000_000_000L, null, 300, 100, 1,
      List.of(new ViolationAggregation("Interaction", "Mining", 4)));
    HistoryView.parse(null).showCloud(viewer, "Ava", List.of(session));
    assertTrue(links.get(0).toPlainText().contains("ongoing"));
    assertTrue(links.get(0).toPlainText().contains("20s"));
    HoverEvent event = links.get(0).getHoverEvent();
    assertEquals(HoverEvent.Action.SHOW_TEXT, event.getAction());
    Text content = assertInstanceOf(Text.class, event.getContents().getFirst());
    String hover = BaseComponent.toLegacyText(assertInstanceOf(BaseComponent[].class, content.getValue()));
    assertTrue(hover.contains(IntavePlugin.defaultColor() + "Interaction"));
    assertTrue(hover.contains(IntavePlugin.defaultColor() + "Playtime"));
    var click = links.get(0).getClickEvent();
    assertEquals(ClickEvent.Action.RUN_COMMAND, click.getAction());
    assertEquals("/intave history Ava session 1", click.getValue());
    var detail = HistoryView.parse(new String[]{"session", "1"});
    try (var registration = new TestCommandRegistration("guard")) {
      assertTrue(detail.showCached(viewer, "Ava"));
      assertEquals("/guard history Ava page 1", links.getLast().getClickEvent().getValue());
    }
    assertFalse(detail.showCached(viewer, "Bea"));
    assertTrue(messages.stream().map(ChatColor::stripColor).anyMatch(s -> s.contains("ongoing") && s.contains("Joins 1")));
    assertTrue(messages.stream().map(ChatColor::stripColor).anyMatch(s -> s.contains("Active 15s") && s.contains("AFK 5s")));
    assertTrue(messages.stream().anyMatch(s -> s.contains("×4") && s.contains("Mining")));
  }

  @Test
  void localRecordsAreGroupedByLoginEvenWhenTheCheckMatches() {
    long now = System.currentTimeMillis();
    var storage = new LongTermViolationStorage();
    storage.noteViolation("Movement", 13, now - 60_000);
    storage.noteViolation("Movement", 27, now);
    HistoryView.parse(null).showLocal(console, "Ava", storage.violations());
    assertTrue(messages.stream().anyMatch(s -> s.endsWith("/intave history Ava session 2")));
    messages.clear();
    HistoryView.parse(new String[]{"session", "1"}).showLocal(console, "Ava", storage.violations());
    assertTrue(messages.get(1).startsWith(IntavePlugin.defaultColor() + "- "));
    assertTrue(messages.stream().anyMatch(s -> s.contains("27 VL")));
    assertTrue(messages.stream().noneMatch(s -> s.contains("13 VL")));
  }

  @Test
  void malformedAndOutOfRangeSelectionsShowActionableFeedback() {
    assertNull(HistoryView.parse(new String[]{"session", "0"}));
    assertNull(HistoryView.parse(new String[]{"page", "1", "extra"}));
    assertNull(HistoryView.parse(new String[]{"session"}));
    var history = List.of(new ViolationHistorySession(Collections.emptyList()));
    HistoryView.parse(new String[]{"page", "2147483647"}).showCloud(console, "Ava", history);
    assertTrue(messages.get(0).contains("unavailable"));
    messages.clear();
    HistoryView.parse(null).showCloud(console, "Ava", Collections.emptyList());
    assertTrue(messages.get(0).contains("No recorded violations"));
  }
}

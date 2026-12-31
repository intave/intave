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

import de.jpx3.intave.command.CommandStage;
import de.jpx3.intave.command.TestCommandRegistration;
import de.jpx3.intave.diagnostic.timings.Timings;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.i18n.Language;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class TimingChatOutputTest {
  private final List<BaseComponent> rows = new ArrayList<>();
  private final List<String> messages = new ArrayList<>();
  private final User viewer = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
    (proxy, method, args) -> switch (method.getName()) {
      case "language" -> Language.ENGLISH;
      case "sendRichMessage" -> rows.add((BaseComponent) args[0]);
      case "sendMessage" -> messages.add((String) args[0]);
      default -> InvocationHandler.invokeDefault(proxy, method, args);
    });

  @Test
  void timingsKeepTheCommandPathAndUnitsForEachView() throws Exception {
    Timings.SERVER.recordDuration(50);
    try (var registration = new TestCommandRegistration("guard")) {
      PerformanceStage.singletonInstance().timingsCommand(viewer, new String[]{"ns"});
      assertRow("/guard performance histogram Exe/Server", "ns/c");

      rows.clear();
      new DiagnosticsStage(new CommandStage() {}, null).timingsCommand(viewer, null);
      assertRow("/guard diagnostics histogram Exe/Server", "ms/c");
    }
  }

  @Test
  void packetRowsLinkToTheMatchingHistogram() {
    var stage = PerformanceStage.singletonInstance();
    Timings.packetTimingOf(PacketType.Server.KEEP_ALIVE_OUT).recordDuration(10);
    stage.packetTimingsCommand(viewer, new String[]{"keepalive"});

    assertRow("/intave performance histogram Packet/Send/KeepAlive", "ms/c");
    assertTrue(rows.stream().allMatch(row -> row.toPlainText().startsWith("Packet/")));
    stage.histogramCommand(viewer, new String[]{"packet/send/keepalive"});
    assertTrue(messages.stream().anyMatch(message -> message.contains("Samples")));
  }

  private void assertRow(String command, String unit) {
    var row = rows.stream().filter(entry -> entry.getClickEvent().getValue().equals(command)).findFirst().orElseThrow();
    assertEquals(ClickEvent.Action.RUN_COMMAND, row.getClickEvent().getAction());
    assertEquals(HoverEvent.Action.SHOW_TEXT, row.getHoverEvent().getAction());
    assertTrue(row.toPlainText().contains(unit));
    assertTrue(row.toPlainText().contains("p99"));
  }
}

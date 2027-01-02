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

package de.jpx3.intave.command;

import de.jpx3.intave.command.stages.BaseStage;
import de.jpx3.intave.command.stages.CheckStage;
import de.jpx3.intave.command.stages.InternalsStage;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.i18n.Language;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.RemoteConsoleCommandSender;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.util.*;

import static de.jpx3.intave.user.permission.IntavePermissions.*;
import static org.junit.jupiter.api.Assertions.*;

final class CommandPermissionsTest {
  @Test
  void packagedRoleHierarchyHasExplicitDefaultsAndIndependentTrust() throws Exception {
    Map<String, Permission> nodes = new HashMap<>();
    try (InputStream descriptor = getClass().getResourceAsStream("/plugin.yml")) {
      assertNotNull(descriptor);
      for (Permission permission : new PluginDescriptionFile(descriptor).getPermissions()) {
        nodes.put(permission.getName(), permission);
      }
    }

    Set<String> opDefaults = new HashSet<>();
    for (Permission node : nodes.values()) {
      if (node.getDefault() == PermissionDefault.OP) opDefaults.add(node.getName());
      assertFalse(node.getDefault().getValue(false), node.getName());
      assertTrue(nodes.keySet().containsAll(node.getChildren().keySet()), node.getName());
    }
    assertEquals(Set.of(ADMIN, TRUST_GREEN), opDefaults);
    Set<String> staff = grants(nodes, STAFF);
    assertEquals(Set.of(STAFF, ALERT_RECEIVE, COMMAND_VERSION, COMMAND_INFO, COMMAND_CPS, COMMAND_HISTORY,
      COMMAND_VIOLATIONS, COMMAND_CORRECTIONS, COMMAND_BANS, COMMAND_UNBAN, COMMAND_LANGUAGE), staff);
    var player = sender(org.bukkit.entity.Player.class, staff, new ArrayList<>());
    CommandStage root = BaseStage.singletonInstance();
    assertTrue(root.tabComplete(player, "").containsAll(List.of("bans", "unban")));
    assertFalse(root.canSuggest(player, "ban"));
    assertTrue(grants(nodes, COMMAND_INTERNALS).contains(ALERT_SEND));
    assertFalse(nodes.containsKey("intave.command.internals.animation"));
    assertFalse(nodes.containsKey("intave.command.notify"));
    assertFalse(nodes.containsKey("intave.command.internals.sendnotify"));

    Set<String> admin = grants(nodes, ADMIN);
    assertTrue(admin.containsAll(staff));
    assertTrue(admin.containsAll(Set.of(COMMAND_DEBUG, COMMAND_CHECK_ENABLE, COMMAND_CHECK_DISABLE,
      COMMAND_CLOUD_STATUS, COMMAND_CLOUD_COMMAND, COMMAND_DIAGNOSTICS_VIEW, COMMAND_DIAGNOSTICS_FLAGS, COMMAND_DIAGNOSTICS_MODIFY,
      COMMAND_DIAGNOSTICS_RECORD, COMMAND_DIAGNOSTICS_LOGS, COMMAND_DIAGNOSTICS_STATS, COMMAND_DIAGNOSTICS_LOOTCHEST,
      COMMAND_DIAGNOSTICS_INVENTORY, COMMAND_DIAGNOSTICS_CRYSTALITEMS, NOTICES_SYSTEM)));
    assertFalse(grants(nodes, COMMAND_DIAGNOSTICS).contains(COMMAND_DIAGNOSTICS_INVENTORY));
    assertFalse(grants(nodes, COMMAND_DIAGNOSTICS).contains(COMMAND_DIAGNOSTICS_CRYSTALITEMS));
    assertFalse(grants(nodes, COMMAND_DIAGNOSTICS_PERFORMANCE).contains(COMMAND_DIAGNOSTICS_LOOTCHEST));
    assertFalse(grants(nodes, COMMAND_INTERNALS).contains(COMMAND_INTERNALS_STORELOG));
    assertFalse(admin.stream().anyMatch(node -> node.contains(".internals") || node.contains(".trust.")
      || node.equals(BYPASS) || node.equals(COMMAND_NOUPDATE)));
    assertEquals(Set.of(COMMAND_VERBOSE, COMMAND_VIOLATIONS, COMMAND_INFO, COMMAND_DEBUG), grants(nodes, COMMAND_VERBOSE));
    assertEquals(COMMAND_VIOLATIONS, MessageChannel.VIOLATION_FINE.permission());
    assertEquals(COMMAND_CORRECTIONS, MessageChannel.CORRECTIONS.permission());
    assertEquals(COMMAND_DIAGNOSTICS_FLAGS, MessageChannel.DIAGNOSTIC_FLAGS.permission());
    assertEquals(COMMAND_DEBUG, MessageChannel.DEBUG_PACKETS.permission());
  }

  private static Set<String> grants(Map<String, Permission> nodes, String root) {
    Set<String> granted = new HashSet<>();
    Deque<String> pending = new ArrayDeque<>();
    pending.add(root);
    while (!pending.isEmpty()) {
      String name = pending.remove();
      if (granted.add(name)) {
        nodes.get(name).getChildren().forEach((child, grant) -> {
          assertTrue(grant, child);
          pending.add(child);
        });
      }
    }
    return granted;
  }

  @Test
  void correctsHasAnIndependentPlayerPermission() {
    CommandStage root = BaseStage.singletonInstance();
    var permissions = Set.of(COMMAND_CORRECTIONS);
    var staff = sender(org.bukkit.entity.Player.class, permissions, new ArrayList<>());
    assertEquals(List.of("corrects"), root.tabComplete(staff, ""));
    assertFalse(root.canSuggest(sender(ConsoleCommandSender.class, permissions, new ArrayList<>()), "corrects"));
    var verbose = sender(org.bukkit.entity.Player.class, Set.of(COMMAND_VIOLATIONS), new ArrayList<>());
    assertFalse(root.canSuggest(verbose, "corrects"));
  }

  @Test
  void languageIsAnIndependentPlayerPermissionWithLocaleSuggestions() {
    CommandStage root = BaseStage.singletonInstance();
    var permissions = Set.of(COMMAND_LANGUAGE);
    var player = sender(org.bukkit.entity.Player.class, permissions, new ArrayList<>());
    assertEquals(List.of("language"), root.tabComplete(player, ""));
    assertTrue(root.canSuggest(player, "lang"));
    var options = root.tabComplete(player, "language ");
    assertTrue(options.contains("auto"));
    for (Language language : Language.values()) {
      assertTrue(options.contains(language.locale()), language.name());
    }
    assertEquals(options, root.tabComplete(player, "lang "));
    assertFalse(root.canSuggest(sender(ConsoleCommandSender.class, permissions, new ArrayList<>()), "language"));
    assertTrue(root.tabComplete(sender(org.bukkit.entity.Player.class, Set.of(), new ArrayList<>()), "language ").isEmpty());
  }

  @Test
  void onlyTheServerConsoleCanBanAndOnlyPlayersCanUseDelegatedBanPermissions() {
    CommandStage root = BaseStage.singletonInstance();
    var permissions = Set.of(ADMIN, STAFF, "intave.command.ban", COMMAND_BANS, COMMAND_UNBAN);
    var messages = new ArrayList<String>();
    var console = sender(ConsoleCommandSender.class, Set.of(), messages);
    var player = sender(org.bukkit.entity.Player.class, permissions, messages);
    var viewer = sender(org.bukkit.entity.Player.class, Set.of(COMMAND_BANS), messages);
    assertEquals(List.of("bans"), root.tabComplete(viewer, ""));
    assertFalse(root.canSuggest(viewer, "unban"));
    for (String selector : List.of("ban", "bans", "unban")) {
      assertTrue(root.canSuggest(console, selector));
      assertTrue(root.tabComplete(console, "").contains(selector));
      assertEquals(!selector.equals("ban"), root.canSuggest(player, selector));
      assertEquals(!selector.equals("ban"), root.tabComplete(player, "").contains(selector));
      for (var type : List.of(RemoteConsoleCommandSender.class,
          org.bukkit.command.BlockCommandSender.class, CommandSender.class)) {
        var sender = sender(type, permissions, messages);
        assertFalse(root.canSuggest(sender, selector));
        assertFalse(root.tabComplete(sender, "").contains(selector));
      }
    }
    var remote = sender(RemoteConsoleCommandSender.class, permissions, messages);
    for (String command : List.of("ban Alice 10m", "bans", "unban Alice")) {
      root.execute(remote, command);
      assertTrue(messages.remove(0).contains("do not have permission"));
    }
    for (String command : List.of("bann Alice 10m", "banss", "unbann Alice")) {
      root.execute(console, command);
      assertTrue(messages.remove(0).contains("Did you mean"), command);
    }
    for (String command : List.of("ban", "ban list", "bans extra", "ban Alice", "ban Alice 0s", "ban Alice -5m", "ban Alice 10",
        "ban Alice 2147483647d", "ban Alice 99999999999s", "ban Alice 2h extra", "unban", "unban Alice extra")) {
      root.execute(console, command);
      assertTrue(messages.remove(0).contains("Usage:"), command);
    }
  }

  @Test
  void onlyTheServerConsoleCanSeeAndRunAnimation() {
    CommandStage root = BaseStage.singletonInstance();
    InternalsStage.singletonInstance();
    var permissions = Set.of(COMMAND_INTERNALS, COMMAND_INTERNALS_COLLECTIVEKICK, "intave.command.internals.animation");
    var messages = new ArrayList<String>();
    var player = sender(org.bukkit.entity.Player.class, permissions, messages);
    var console = sender(ConsoleCommandSender.class, Set.of(), messages);
    var remote = sender(RemoteConsoleCommandSender.class, permissions, messages);
    assertTrue(root.tabComplete(console, "internals ").contains("animation"));
    assertFalse(root.tabComplete(player, "internals ").contains("animation"));
    assertFalse(root.canSuggest(player, "internals animation"));
    assertFalse(root.canSuggest(remote, "internals animation"));
    root.execute(remote, "internals animation 1 Steve");
    assertTrue(messages.remove(0).contains("do not have permission"));
    for (String args : List.of("", " 1", " 2 Steve", " 1 Steve Alex")) {
      root.execute(console, "internals animation" + args);
      assertTrue(messages.remove(0).endsWith("/intave internals animation 1 <playername>"));
    }
  }

  @Test
  void onlySendPermissionExposesStaffAlert() {
    CommandStage root = BaseStage.singletonInstance();
    InternalsStage.singletonInstance();
    List<String> messages = new ArrayList<>();
    CommandSender receiver = sender(CommandSender.class, Set.of(ALERT_RECEIVE), messages);
    assertFalse(root.tabComplete(receiver, "").contains("alerts"));
    assertTrue(root.tabComplete(sender(org.bukkit.entity.Player.class, Set.of(ALERT_RECEIVE), messages), "").contains("alerts"));
    assertFalse(root.tabComplete(sender(org.bukkit.entity.Player.class, Set.of(ALERT_SEND), messages), "").contains("alerts"));
    assertTrue(root.tabComplete(receiver, "internals ").isEmpty());
    root.execute(receiver, "internals staffalert Hello");
    assertTrue(messages.get(0).contains("do not have permission"));

    CommandSender sender = sender(CommandSender.class, Set.of(ALERT_SEND), messages);
    assertEquals(List.of("internals"), root.tabComplete(sender, ""));
    assertEquals(List.of("staffalert"), root.tabComplete(sender, "internals "));
    root.execute(sender, "internals staffalert");
    assertTrue(messages.get(1).contains("/intave internals staffalert <message>"));
  }

  @Test
  void aSingleLeafControlsDispatchHelpCompletionAndRevocation() {
    CommandStage root = BaseStage.singletonInstance();
    CheckStage.singletonInstance();
    Set<String> grants = new HashSet<>(Set.of(COMMAND_CHECK_ENABLE));
    List<String> messages = new ArrayList<>();
    CommandSender sender = sender(CommandSender.class, grants, messages);
    assertEquals(List.of("check"), root.tabComplete(sender, ""));
    assertEquals(List.of("enable"), root.tabComplete(sender, "check "));
    root.execute(sender, "check");
    assertTrue(messages.stream().anyMatch(line -> line.contains("enable")));
    assertFalse(messages.stream().anyMatch(line -> line.contains("disable")));
    root.execute(sender, "check enable");
    assertTrue(messages.get(messages.size() - 1).contains("Usage:"));
    // A provider can grant a parent while explicitly denying one child.
    grants.add(COMMAND_CHECK);
    assertEquals(List.of("enable"), root.tabComplete(sender, "check "));
    root.execute(sender, "check disable");
    assertTrue(messages.get(messages.size() - 1).contains("do not have permission"));
    grants.clear();
    assertFalse(root.hasAccessibleCommand(sender));
    assertTrue(root.tabComplete(sender, "check ").isEmpty());
    root.execute(sender, "check enable");
    assertTrue(messages.get(messages.size() - 1).contains("do not have permission"));
  }

  @Test
  void consoleCanUseManagementCommandsAndRetiredCommandsStayHidden() {
    CommandStage root = BaseStage.singletonInstance();
    CheckStage.singletonInstance();
    CommandSender console = sender(ConsoleCommandSender.class, Set.of(), new ArrayList<>());
    assertEquals(List.of("disable", "enable"), root.tabComplete(console, "check "));
    List<String> commands = root.tabComplete(console, "");
    assertFalse(commands.contains("root"));
    assertFalse(commands.contains("sample"));
    assertFalse(commands.contains("debug")); // Requires an in-game user.
  }

  private static CommandSender sender(Class<? extends CommandSender> type, Set<String> grants, List<String> messages) {
    return (CommandSender) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
      switch (method.getName()) {
        case "hasPermission": return grants.contains(args[0]);
        case "sendMessage": messages.add((String) args[0]); return null;
        default: throw new AssertionError(method);
      }
    });
  }
}

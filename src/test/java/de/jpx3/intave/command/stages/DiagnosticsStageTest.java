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

import de.jpx3.intave.cleanup.GarbageCollector;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MetadataBundle;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.UUID;

import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_MODIFY;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_VIEW;
import static org.junit.jupiter.api.Assertions.*;

final class DiagnosticsStageTest {
  private final DiagnosticsStage diagnostics = new DiagnosticsStage(null, null);

  @Test
  void blockBreakToggleRequiresAnAuthorizedPlayer() {
    Player modifier = sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY);
    Player viewer = sender(Player.class, COMMAND_DIAGNOSTICS_VIEW);
    ConsoleCommandSender console = sender(ConsoleCommandSender.class, COMMAND_DIAGNOSTICS_MODIFY);
    assertTrue(diagnostics.tabComplete(modifier, "").contains("cancelblockbreak"));
    assertFalse(diagnostics.tabComplete(viewer, "").contains("cancelblockbreak"));
    assertFalse(diagnostics.tabComplete(console, "").contains("cancelblockbreak"));
  }

  @Test
  void onlyCancelsBlockBreaksForThePlayerWhoEnabledItUntilToggleOrLogout() {
    Player player = sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY);
    Player other = sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY);
    var metadata = new MetadataBundle(null, null);
    User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "id" -> player.getUniqueId();
        case "player" -> player;
        case "meta" -> metadata;
        case "sendTranslatedMessage", "translation", "language" -> InvocationHandler.invokeDefault(proxy, method, args);
        case "sendMessage" -> null;
        default -> throw new AssertionError(method);
      });

    assertFalse(breakBlock(player).isCancelled());
    diagnostics.cancelBlockBreakCommand(user);
    BlockBreakEvent cancelled = breakBlock(player);
    assertTrue(cancelled.isCancelled());
    assertFalse(breakBlock(other).isCancelled());

    diagnostics.cancelBlockBreakCommand(user);
    assertFalse(breakBlock(player).isCancelled());
    diagnostics.onBlockBreak(cancelled);
    assertTrue(cancelled.isCancelled(), "Disabling the mode must preserve existing cancellations");

    diagnostics.cancelBlockBreakCommand(user);
    assertTrue(breakBlock(player).isCancelled());
    GarbageCollector.clear(player.getUniqueId());
    assertFalse(breakBlock(player).isCancelled());
  }

  private BlockBreakEvent breakBlock(Player player) {
    BlockBreakEvent event = new BlockBreakEvent(null, player);
    diagnostics.onBlockBreak(event);
    return event;
  }

  private static <T extends CommandSender> T sender(Class<T> type, String permission) {
    UUID id = UUID.randomUUID();
    return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
      (proxy, method, args) -> switch (method.getName()) {
        case "getUniqueId" -> id;
        case "hasPermission" -> permission.equals(args[0]);
        default -> throw new AssertionError(method);
      }));
  }
}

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
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.type.BlockTypeAccess;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.player.inventory.Menu;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.ClientCommand;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.InventoryMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;

import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
import java.util.function.Function;
import java.util.function.Supplier;

import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;
import static de.jpx3.intave.packet.ListenerPriority.*;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.user.meta.InventoryMetadata.DEBUG_SEPARATOR;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_11;
import static org.bukkit.ChatColor.*;

public final class InventoryTracker extends Module {
  private static final MinecraftKey HORSE_MENU = MinecraftKey.withDefaultNamespace("horse");
  private static final MinecraftKey UNKNOWN_MENU = MinecraftKey.withDefaultNamespace("unknown");

  //////////////////////////////////////////////////////////////////////////////
  // Open Inventory
  //////////////////////////////////////////////////////////////////////////////

  /**
   * Tracks if the server forces a player to open an inventory by listening to
   * the {@link PacketType.Server#OPEN_WINDOW}
   * packet.
   */
  @OnSend(priority = LATER)
  public void sentOpenInventory(User user, OpenScreenPacket packet, PacketSendEvent event) {
    int windowId = packet.containerId();
    if (event.isCancelled()) {
      debug(user, () -> RED + "Open cancelled" + DEBUG_SEPARATOR + "window " + windowId);
      return;
    }
    InventoryMetadata inventoryData = user.meta().inventory();
    Menu menu = inventoryData.playerInventory().recordMenuOpen(windowId, menuKey(packet.menuType()));
    // Closing a beacon can omit the client close-window packet.
    if (packet.isBeaconMenu()) {
      inventoryData.forceInventoryOnClickOpen = false;
      debug(user, () -> "Beacon window " + windowId + DEBUG_SEPARATOR + "open tracking skipped");
      return;
    }
    Modules.feedback().synchronize(user, event, () -> {
      if (menu.acknowledgeOpen()) {
        openInventory(user, GREEN + "Open confirmed", windowId);
      }
    });
    inventoryData.forceInventoryOnClickOpen = true;
    debug(user, () -> YELLOW + "Open pending" + DEBUG_SEPARATOR + "window " + windowId);
  }

  @OnSend(priority = LATER)
  public void sentHorseInventory(User user, WindowOpenPacket packet, PacketSendEvent event) {
    if (!event.isCancelled()) user.meta().inventory().playerInventory().recordMenuOpen(packet.containerId(), HORSE_MENU);
  }

  private static MinecraftKey menuKey(String name) {
    // Legacy open-window packets use the literal EntityHorse. Other vanilla menus have a namespace.
    if ("EntityHorse".equals(name)) return HORSE_MENU;
    return name.indexOf(':') >= 0 ? MinecraftKey.from(name) : UNKNOWN_MENU;
  }

  /** Clients through 1.11.2 report opening their own inventory with this command. */
  @OnReceive(priority = EARLY, stage = BEFORE)
  public void receiveClientCommand(User user, ClientCommandPacket packet) {
    if (packet.command() == ClientCommand.OPEN_INVENTORY) {
      openInventory(user, "Client open", 0);
    }
  }

  private void openInventory(User user, String source, int windowId) {
    if (inNetherPortal(user)) {
      debug(user, () -> source + DEBUG_SEPARATOR + "window " + windowId + DEBUG_SEPARATOR + "ignored in nether portal");
      return;
    }
    user.meta().inventory().updateInventoryOpenState(true);
    debug(user, () -> source + DEBUG_SEPARATOR + "window " + windowId);
  }

  /**
   * Checks whether the specified user is inside a nether portal.
   *
   * @param user The user
   * @return whether the user is inside a nether portal
   */
  private boolean inNetherPortal(User user) {
    MovementMetadata movementData = user.meta().movement();
    // 1.8 BlockPortal only sets the portal flag for unmounted entities.
    if (user.protocolVersion() == 47 && movementData.isInVehicle()) return false;
    return Collision.rasterizedTypeSearch(user, movementData.boundingBox(), BlockTypeAccess.NETHER_PORTAL);
  }

  //////////////////////////////////////////////////////////////////////////////
  // Close Inventory
  //////////////////////////////////////////////////////////////////////////////

  /**
   * Tracks if the server forces a player to close the inventory by listening to
   * the {@link PacketType.Server#CLOSE_WINDOW}
   * packet.
   */
  @OnSend(priority = LATER)
  public void sentCloseInventory(User user, WindowClose packet, PacketSendEvent event) {
    int windowId = packet.containerId();
    if (event.isCancelled()) {
      debug(user, () -> RED + "Close cancelled" + DEBUG_SEPARATOR + "window " + windowId);
      return;
    }
    Runnable close = user.meta().inventory().playerInventory().closeMenu(windowId);
    Modules.feedback().synchronize(user, event, () -> {
      user.meta().inventory().updateInventoryOpenState(false);
      track(user, close, changes -> GREEN + "Close confirmed" + DEBUG_SEPARATOR + "window " + windowId);
    });
    debug(user, () -> YELLOW + "Close pending" + DEBUG_SEPARATOR + "window " + windowId);
  }

  /**
   * Tracks if the player closes the inventory by listening to the
   * {@link PacketType.Client#CLOSE_WINDOW}
   * packet.
   */
  @OnReceive(priority = EARLY, stage = BEFORE)
  public void receiveCloseWindow(User user, WindowClose packet) {
    user.meta().inventory().updateInventoryOpenState(false);
    int windowId = packet.containerId();
    track(user, user.meta().inventory().playerInventory().closeMenu(windowId), changes -> "Client closed window " + windowId);
  }

  @OnReceive(priority = LAST, cancellationPolicy = RECEIVE_CANCELLED)
  public void receiveWindowClick(User user, Cancellable cancellable, WindowClickHeaderPacket packet) {
    PlayerInventory inventory = user.meta().inventory().playerInventory();
    track(user, () -> inventory.click(user.protocolVersion(), packet, cancellable.isCancelled(), user.meta().abilities().mayHaveInfiniteMaterials()),
      changes -> "Click" + DEBUG_SEPARATOR + packet.clickType().name().toLowerCase(Locale.ROOT).replace('_', ' ')
        + DEBUG_SEPARATOR + "window " + packet.containerId() + " #" + packet.slot() + DEBUG_SEPARATOR + "button " + packet.button()
        + (cancellable.isCancelled() ? DEBUG_SEPARATOR + RED + "cancelled" : ""));
  }

  @OnReceive
  public void receiveCreativeSlot(User user, CreativeSlotPacket packet) {
    if (!user.meta().abilities().maySendCreativeSlotEdit()) return;
    PlayerInventory inventory = user.meta().inventory().playerInventory();
    track(user, () -> inventory.creativeEdit(user.protocolVersion(), packet.slot()), changes -> "Creative edit" + DEBUG_SEPARATOR + "window 0 #" + packet.slot());
  }

  // Empty-hand drop listeners must see the hand before this prediction consumes its last item.
  @OnReceive(priority = LAST)
  public void receiveHeldItemAction(User user, BlockDigPacket packet) {
    PlayerDigAction action = packet.action();
    if (action == PlayerDigAction.DROP_ALL_ITEMS || action == PlayerDigAction.DROP_ITEM) {
      InventoryMetadata inventory = user.meta().inventory();
      int slot = inventory.handSlot();
      // The client picks before processing both drop and attack keybindings.
      if (user.protocolVersion() >= VER_1_21_11 && inventory.previousSpearThisTick() == null) {
        inventory.recordPreviousHeldItemForReach();
      }
      track(user, () -> inventory.playerInventory().drop(action == PlayerDigAction.DROP_ALL_ITEMS),
        changes -> (action == PlayerDigAction.DROP_ALL_ITEMS ? "Drop stack" : "Drop item") + DEBUG_SEPARATOR + "hotbar #" + slot);
    }
  }

  @OnSend(priority = LATER)
  public void sentRespawn(User user, RespawnPacket packet, PacketSendEvent event) {
    if (event.isCancelled()) {
      return;
    }
    Runnable reset = user.meta().inventory().playerInventory().respawn();
    Modules.feedback().synchronize(user, event, () -> {
      user.meta().inventory().updateInventoryOpenState(false);
      user.meta().inventory().clearPreviousSpearThisTick();
      track(user, reset, changes -> GREEN + "Respawn confirmed" + DEBUG_SEPARATOR + "window closed");
    });
  }

  @OnSend
  public void sentWindowItems(User user, WindowItemUpdates packet, PacketSendEvent event) {
    int container = packet.containerId();
    PacketType type = event.packetType();
    if (event.isCancelled()) {
      debug(user, () -> RED + "Sync cancelled" + DEBUG_SEPARATOR + type + DEBUG_SEPARATOR + "window " + container);
      return;
    }
    if (container == -2 && user.protocolVersion() >= 768 && type != PacketType.Server.SET_PLAYER_INVENTORY) return;
    PlayerInventory inventory = user.meta().inventory().playerInventory();
    Runnable update;
    if (type == PacketType.Server.SET_CURSOR_ITEM) {
      update = inventory.updateCursor(packet.carriedItem(), user.meta().abilities()::canOpenCreativeInventory);
    } else {
      boolean cursor = packet.hasCarriedItem() && (packet.full() || container == -1 && user.protocolVersion() < 768);
      update = inventory.update(user.protocolVersion(), container, packet.full(),
        packet.itemMap(), cursor, cursor ? packet.carriedItem() : null);
    }
    if (update == null) {
      debug(user, () -> "Sync ignored" + DEBUG_SEPARATOR + type + DEBUG_SEPARATOR + "window " + container);
      return;
    }
    int slot = packet instanceof SingleWindowItemUpdate ? ((SingleWindowItemUpdate) packet).slot() : -1;
    Modules.feedback().synchronize(user, event, () -> track(user, update, changes -> {
      if (container == -1) return GREEN + "Cursor sync";
      if (container == -2) return GREEN + "Player slot sync" + (changes.isEmpty() ? DEBUG_SEPARATOR + "#" + slot : "");
      return GREEN + (slot < 0 ? "Window sync" : "Slot sync") + DEBUG_SEPARATOR + "window " + container
        + (slot < 0 ? "" : " #" + slot);
    }));
  }

  private static void track(User user, Runnable update, Function<Map<String, String>, String> event) {
    if (!user.receives(MessageChannel.DEBUG_INVENTORY)) {
      update.run();
      return;
    }
    Map<String, String> changes = user.meta().inventory().playerInventory().applyWithDebug(update);
    sendDebug(user, event.apply(changes) + DEBUG_SEPARATOR + describeChanges(changes));
  }

  static String describeChanges(Map<String, String> changes) {
    StringJoiner details = new StringJoiner(DEBUG_SEPARATOR).setEmptyValue(GRAY + "No slot changes");
    int emptySlots = slotCount(changes, "empty");
    int unknownSlots = slotCount(changes, "unknown");
    for (Map.Entry<String, String> change : changes.entrySet()) {
      String value = change.getValue();
      boolean empty = value.equals("empty");
      boolean unknown = value.equals("unknown");
      if (!change.getKey().equals("Cursor") && ((empty && emptySlots > 3) || (unknown && unknownSlots > 3))) {
        continue;
      }
      details.add(GRAY + change.getKey() + DARK_GRAY + " → " + (unknown ? YELLOW : empty ? GRAY : WHITE) + value);
    }
    if (emptySlots > 3) details.add(GRAY + Integer.toString(emptySlots) + " empty slots");
    if (unknownSlots > 3) details.add(YELLOW + Integer.toString(unknownSlots) + " unknown slots");
    return details.toString();
  }

  private static int slotCount(Map<String, String> changes, String value) {
    return Collections.frequency(changes.values(), value) - (value.equals(changes.get("Cursor")) ? 1 : 0);
  }

  private static void debug(User user, Supplier<String> event) {
    if (user.receives(MessageChannel.DEBUG_INVENTORY)) {
      InventoryMetadata inventory = user.meta().inventory();
      sendDebug(user, event.get() + DEBUG_SEPARATOR + (inventory.inventoryOpen() ? "tracked open" : "tracked closed")
        + (inventory.forceInventoryOnClickOpen ? "" : DEBUG_SEPARATOR + YELLOW + "click check paused"));
    }
  }

  private static void sendDebug(User user, String message) {
    user.sendMessage(IntavePlugin.prefix() + InventoryMetadata.DEBUG_LABEL + message);
  }
}

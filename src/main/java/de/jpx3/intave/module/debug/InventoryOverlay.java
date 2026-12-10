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

package de.jpx3.intave.module.debug;

import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.debug.InventoryLayout.Cell;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.mutable.MutableMountEntityPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityPositionWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.packet.contract.PacketType.Server.MOUNT;

final class InventoryOverlay implements DebugOverlay.Ticking {
  private static final float PIXEL = 0.011875f;
  private static final float ITEM_DEPTH = 1.84f;
  private static final float COUNT_DEPTH = 1.71f;
  private static final float BAR_DEPTH = 1.74f;
  private static final int PARTS_PER_SLOT = 5; // Tile, item, count, durability track and fill
  private static final ChatComponent CRAFTING = ChatComponent.json("{\"translate\":\"container.crafting\",\"color\":\"#404040\"}");
  private static final ChatComponent CURSOR = ChatComponent.json("{\"text\":\"Cursor\",\"color\":\"#404040\"}");

  // All parts share the viewer's eye position. The client applies the camera billboard rotation
  // to their local offsets, keeping the rows level through yaw and pitch without rotation packets.
  private final Set<Integer> live = new LinkedHashSet<>();
  private Position anchor;
  private Map<Integer, ItemStack> previous;
  private int selected = -1;
  private int firstId, selectedId, anchorId;
  private boolean refreshContents;
  private boolean hasNewParts;

  @Override
  public IntStream entityIds() {
    return live.stream().mapToInt(Integer::intValue);
  }

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    MovementMetadata movement = user.meta().movement();
    Position eyes = movement.position().add(0, movement.eyeHeight(), 0);
    boolean first = previous == null;
    if (first) {
      firstId = allocate.applyAsInt(InventoryLayout.CELLS.size() * PARTS_PER_SLOT);
      selectedId = allocate.applyAsInt(1);
      anchor = eyes;
      drawPanel(user, allocate);
    } else if (!eyes.equals(anchor)) {
      anchor = eyes;
      PacketSender.sendSilently(user, EntityPositionWirePacket.teleport(user.protocolVersion(), anchorId, eyes));
    }

    refreshContents = !refreshContents;
    if (!refreshContents) return;
    PlayerInventory inventory = user.meta().inventory().playerInventory();
    Map<Integer, ItemStack> contents;
    int hotbar;
    synchronized (inventory) {
      contents = inventory.personalMenuContents();
      hotbar = inventory.selectedHotbarSlot();
    }
    IntStream.Builder removed = IntStream.builder();
    for (Cell cell : InventoryLayout.CELLS) {
      int id = firstId + (cell.slot + 1) * PARTS_PER_SLOT;
      boolean known = contents.containsKey(cell.slot);
      if (first || previous.containsKey(cell.slot) != known) {
        rectangle(user, id, known ? InventoryLayout.SLOT : InventoryLayout.UNKNOWN_SLOT, cell.x, cell.y, 16, 16, PANEL_DEPTH);
      }
      ItemStack stack = contents.get(cell.slot);
      ItemStack last = first ? null : previous.get(cell.slot);
      if (!ItemStack.matches(stack, last)) {
        if (stack == null) {
          hide(id + 1, removed);
          hide(id + 2, removed);
        } else {
          item(user, id + 1, stack, cell);
          if (stack.amount() == 1) {
            hide(id + 2, removed);
          } else if (last == null || stack.amount() != last.amount()) {
            String count = Integer.toString(stack.amount());
            // Digits advance six font pixels. Keep the right edge fixed as their number changes.
            float fontSize = 0.75f;
            float center = cell.x + 17 - (3 * count.length() + 1) * fontSize;
            label(user, id + 2, ChatComponent.legacy(count), center, cell.y + 17, COUNT_DEPTH, fontSize, true);
          }
        }
        updateDurability(user, id + 3, cell, stack, last, removed);
      }
      if (cell.slot == 36 + hotbar && selected != hotbar) {
        rectangle(user, selectedId, InventoryLayout.SELECTION, cell.x - 1, cell.y - 1, 18, 18, PANEL_DEPTH + 0.005f);
      }
    }
    destroy.accept(removed.build().toArray());
    if (hasNewParts) {
      MutableMountEntityPacket mount = WirePackets.createPlayPacket(MOUNT, user.protocolVersion());
      mount.setEntityId(anchorId);
      mount.setPassengerIds(entityIds().filter(id -> id != anchorId).toArray());
      PacketSender.sendSilently(user, mount);
      hasNewParts = false;
    }
    previous = contents;
    selected = hotbar;
  }

  private void drawPanel(User user, IntUnaryOperator allocate) {
    InventoryLayout.drawFrame((color, x, y, width, height, layer) ->
      rectangle(user, allocate.applyAsInt(1), color, x, y, width, height, PANEL_DEPTH + (7 - layer) * 0.006f));
    // The title exists for the entire preview. Its zero-height display seats all parts at the same origin.
    anchorId = allocate.applyAsInt(1);
    label(user, anchorId, CRAFTING, 116, 16, PANEL_DEPTH, 1, false);
    label(user, allocate.applyAsInt(1), CURSOR, 135, 74, PANEL_DEPTH, 0.85f, false);
  }

  private void updateDurability(User user, int trackId, Cell cell, ItemStack stack, ItemStack last, IntStream.Builder removed) {
    OptionalInt width = stack == null ? OptionalInt.empty() : stack.durabilityBarWidth();
    OptionalInt previousWidth = last == null ? OptionalInt.empty() : last.durabilityBarWidth();
    if (width.equals(previousWidth)) return;
    int fillId = trackId + 1;
    if (!width.isPresent()) {
      hide(trackId, removed);
      hide(fillId, removed);
      return;
    }
    int left = cell.x + 2, top = cell.y + 13;
    if (!previousWidth.isPresent()) {
      rectangle(user, trackId, 0xff000000, left, top, ItemStack.DURABILITY_BAR_PIXELS, 2, BAR_DEPTH);
    }
    int pixels = width.getAsInt();
    if (pixels == 0) {
      hide(fillId, removed);
    } else {
      int green = Math.min(255, 510 * pixels / ItemStack.DURABILITY_BAR_PIXELS);
      int red = Math.min(255, 510 * (ItemStack.DURABILITY_BAR_PIXELS - pixels) / ItemStack.DURABILITY_BAR_PIXELS);
      rectangle(user, fillId, 0xff000000 | red << 16 | green << 8, left, top, pixels, 1, BAR_DEPTH - 0.01f);
    }
  }

  private void hide(int id, IntStream.Builder removed) {
    if (live.remove(id)) removed.add(id);
  }

  private void spawn(User user, int id, boolean itemDisplay) {
    if (!live.add(id)) return;
    int protocol = user.protocolVersion();
    UUID uuid = UUID.randomUUID();
    PacketSender.sendSilently(user, itemDisplay ? EntitySpawnWirePacket.itemDisplay(protocol, id, uuid, anchor)
      : EntitySpawnWirePacket.textDisplay(protocol, id, uuid, anchor));
    hasNewParts = true;
  }

  private void rectangle(User user, int id, int color, float left, float top, float width, float height, float depth) {
    int protocol = user.protocolVersion();
    spawn(user, id, false);
    float unit = PIXEL * depth / PANEL_DEPTH;
    PacketSender.sendSilently(user, EntityMetadataWirePacket.billboardRectangle(protocol, id, color,
      (left - InventoryLayout.WIDTH / 2) * unit, (InventoryLayout.HEIGHT / 2 - top - height) * unit, -depth, width * unit, height * unit));
  }

  private void item(User user, int id, ItemStack stack, Cell cell) {
    int protocol = user.protocolVersion();
    spawn(user, id, true);
    float unit = PIXEL * ITEM_DEPTH / PANEL_DEPTH;
    PacketSender.sendSilently(user, EntityMetadataWirePacket.billboardItem(protocol, id, stack,
      (cell.x + 8 - InventoryLayout.WIDTH / 2) * unit, (InventoryLayout.HEIGHT / 2 - cell.y - 8) * unit, -ITEM_DEPTH, 16 * unit));
  }

  private void label(User user, int id, ChatComponent text, float centerX, float bottom, float depth, float fontSize, boolean shadow) {
    int protocol = user.protocolVersion();
    spawn(user, id, false);
    float unit = PIXEL * depth / PANEL_DEPTH;
    PacketSender.sendSilently(user, EntityMetadataWirePacket.billboardLabel(protocol, id, text,
      (centerX - InventoryLayout.WIDTH / 2) * unit, (InventoryLayout.HEIGHT / 2 - bottom) * unit, -depth, fontSize * unit / 0.025f, shadow));
  }
}

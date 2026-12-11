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

import com.viaversion.nbt.tag.CompoundTag;
import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.item.*;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.PlayerActionPacket;
import de.jpx3.intave.packet.contract.immutable.WindowBulkItemsPacket;
import de.jpx3.intave.packet.contract.immutable.WindowClickHeaderPacket;
import de.jpx3.intave.packet.contract.mutable.MutableCreativeSlotPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.world.GameStateChangeWirePacket;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerAction;
import de.jpx3.intave.share.WindowClickType;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.util.*;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.SET_CREATIVE_SLOT;
import static de.jpx3.intave.packet.contract.PacketType.Client.WINDOW_CLICK;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.registry;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class InventoryTrackerWindowItemsTest {
  private static final MinecraftKey GENERIC_9X1 = MinecraftKey.withDefaultNamespace("generic_9x1");
  private static final MinecraftKey GENERIC_9X3 = MinecraftKey.withDefaultNamespace("generic_9x3");
  private static final MinecraftKey FURNACE = MinecraftKey.withDefaultNamespace("furnace");

  @Test
  void elytraCapabilityFollowsTheTranslatedClientProtocol() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
      assertTrue(new ProtocolMetadata(null, 107).canUseElytra());
      assertTrue(new ProtocolMetadata(null, 777).canUseElytra());
      MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
      assertFalse(new ProtocolMetadata(null, 47).canUseElytra());
    }
  }

  @Test
  void startUsesAcknowledgedClientEquipmentFrom115Onward() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new InventoryTracker());
      var movement = new MovementDispatcher();
      PlayerActionPacket start = () -> PlayerAction.START_FALL_FLYING;
      for (int protocol : new int[]{498, 573, 767, 768, 777}) {
        User user = client(protocol);
        var inventory = user.meta().inventory();
        var elytra = new ItemStack(MinecraftKey.withDefaultNamespace("elytra"), 1, protocol);
        var equipped = send(slot(user, SET_SLOT, 0, 6, elytra));
        if (protocol == 777) MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
        movement.receiveEntityActionPacket(user, start, null);
        assertFalse(user.meta().movement().gliding);
        PacketEventBus.dispatch(equipped);
        assertTrue(inventory.hasUsableGlider());
        movement.receiveEntityActionPacket(user, start, null);
        assertEquals(protocol >= 573, user.meta().movement().gliding);

        var cleared = send(slot(user, protocol >= 768 ? SET_PLAYER_INVENTORY : SET_SLOT, -2, 38, null));
        assertTrue(inventory.hasUsableGlider());
        PacketEventBus.dispatch(cleared);
        assertFalse(inventory.hasUsableGlider());
      }
    }
  }

  @Test
  void aHandGliderFollowsTheSelectedHotbarSlotIncludingInAnotherMenu() {
    var inventory = new PlayerInventory();
    inventory.recordMenuOpen(2, MinecraftKey.withDefaultNamespace("crafter_3x3"));
    var item = new ItemStack(MinecraftKey.withDefaultNamespace("elytra"), 1, 777);
    item.setComponents(ItemComponentPatch.EMPTY.with(MinecraftKey.withDefaultNamespace("equippable"),
      ItemComponentValue.fields(Map.of("slot", ItemComponentValue.of(0)))));
    Map<Integer, ItemStack> contents = new HashMap<>();
    for (int i = 0; i < 46; i++) contents.put(i, null);
    contents.put(39, item);
    inventory.update(777, 2, true, contents, true, null).run();
    inventory.selectHotbarSlot(3);
    assertEquals(EquipmentSlot.MAIN_HAND, inventory.equipped(EquipmentSlot.MAIN_HAND).usableGliderSlot());
    inventory.selectHotbarSlot(4);
    assertNull(inventory.equipped(EquipmentSlot.MAIN_HAND));
    assertTrue(inventory.isKnown(4));
    Runnable close = inventory.closeMenu(2);
    assertNotNull(inventory.menuItem(2, 39));
    close.run();
    assertNull(inventory.menuItem(2, 39));
    assertEquals(41, PlayerInventory.slotCount(770));
    assertEquals(43, PlayerInventory.slotCount(771));
  }

  @Test
  void aClientCloseTakesPrecedenceOverPendingMenuAcknowledgements() {
    var inventory = new PlayerInventory();
    var menu = inventory.recordMenuOpen(2, GENERIC_9X1);
    var apple = new ItemStack(MinecraftKey.withDefaultNamespace("apple"), 1, 777);
    var update = inventory.update(777, 2, true, Map.of(0, apple), false, null);
    inventory.closeMenu(2).run();
    assertFalse(menu.acknowledgeOpen());
    update.run();
    assertNull(inventory.menuItem(2, 0));
  }

  @Test
  void acknowledgementsFollowIndividualOpensWhenTheServerReusesAWindowId() {
    var inventory = new PlayerInventory();
    var first = inventory.recordMenuOpen(2, GENERIC_9X1);
    var apple = new ItemStack(MinecraftKey.withDefaultNamespace("apple"), 1, 777);
    var contents = inventory.update(777, 2, true, Map.of(0, apple), false, null);
    var second = inventory.recordMenuOpen(2, GENERIC_9X3);

    assertTrue(first.acknowledgeOpen());
    contents.run();
    assertEquals(apple.type(), inventory.menuItem(2, 0).type());
    assertTrue(second.acknowledgeOpen());
    assertFalse(first.acknowledgeOpen());
    assertNull(inventory.menuItem(2, 0));
  }

  @Test
  void modernClientRecognizesAnEquippedGliderFromBulkAndSlotUpdates() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new InventoryTracker());
      User user = client(777);
      var inventory = user.meta().inventory();
      var helmet = new ItemStack(MinecraftKey.withDefaultNamespace("diamond_helmet"), 1, 777);
      helmet.setComponents(ItemComponentPatch.EMPTY.with(MinecraftKey.withDefaultNamespace("glider"), ItemComponentValue.EMPTY));
      var stacks = ItemStack.codecFor(777);
      WindowBulkItemsPacket packet = roundTrip(CLIENTBOUND, WINDOW_ITEMS, 777, out -> {
        VARINT.encode(out, 0);
        VARINT.encode(out, 0);
        VARINT.encode(out, 46);
        for (int slot = 0; slot < 46; slot++) stacks.encode(out, slot == 5 ? helmet : null);
        stacks.encode(out, null);
      });
      var equipped = send(new PacketSendEvent(user, packet));
      assertFalse(inventory.hasUsableGlider());
      PacketEventBus.dispatch(equipped);
      assertTrue(inventory.hasUsableGlider());

      var cancelled = slot(user, SET_SLOT, 0, 5, null);
      assertTrue(PacketEventBus.dispatch(new PacketSendEvent(user, cancelled.packet(), true)).isEmpty());
      assertTrue(inventory.hasUsableGlider());
      PacketEventBus.dispatch(send(slot(user, SET_PLAYER_INVENTORY, -2, 39, null)));
      PacketEventBus.dispatch(send(slot(user, SET_SLOT, 0, 6, helmet)));
      assertFalse(inventory.hasUsableGlider());
    }
  }

  @Test
  void chestPickupKeepsTheObservedStackWhenAnotherMenuReceivesACursorUpdate() {
    var inventory = new PlayerInventory();
    inventory.recordMenuOpen(2, GENERIC_9X1).acknowledgeOpen();
    var tool = new ItemStack(MinecraftKey.withDefaultNamespace("iron_pickaxe"), 1, 777);
    var damage = MinecraftKey.withDefaultNamespace("damage");
    tool.setComponents(tool.components().with(damage, ItemComponentValue.of(17)));
    var hash = new HashedItemStack(tool.type(), 1, Map.of(damage, 123), Set.of());
    Map<Integer, ItemStack> contents = new HashMap<>();
    for (int i = 0; i < 45; i++) contents.put(i, null);
    contents.put(0, tool);
    inventory.update(777, 2, true, contents, true, null).run();
    inventory.click(777, pickup(2, 0, null, hash), false, false);
    inventory.update(777, 0, true, Map.of(), true, null).run();
    inventory.click(777, pickup(2, 36, hash, null), false, false);

    assertNull(inventory.menuItem(2, 0));
    assertEquals(17, inventory.item(0).components().get(damage).number().intValue());
  }

  private static WindowClickHeaderPacket pickup(int container, int slot, HashedItemStack item, HashedItemStack carried) {
    return roundTrip(SERVERBOUND, WINDOW_CLICK, 777, out -> {
      VARINT.encode(out, container);
      VARINT.encode(out, 0);
      out.writeShort(slot).writeByte(0);
      VARINT.encode(out, 0);
      VARINT.encode(out, 1);
      out.writeShort(slot);
      var codec = HashedItemStack.codecFor(777);
      codec.encode(out, item);
      codec.encode(out, carried);
    });
  }

  @Test
  void rawPlayerSlotUpdatesStartWithThe19Client() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new InventoryTracker());
      for (int protocol : new int[]{47, 107}) {
        User user = client(protocol);
        var inventory = user.meta().inventory().playerInventory();
        var helmet = new ItemStack(MinecraftKey.withDefaultNamespace("iron_helmet"), 1, protocol);
        PacketEventBus.dispatch(send(slot(user, SET_SLOT, 0, 5, helmet)));
        var clear = slot(user, SET_SLOT, -2, 39, null);
        if (protocol == 47) {
          assertEquals(List.of(clear.packet()), PacketEventBus.dispatch(clear));
          assertEquals(helmet.type(), inventory.item(39).type());
        } else {
          var ack = send(clear);
          assertEquals(helmet.type(), inventory.item(39).type());
          PacketEventBus.dispatch(ack);
          assertTrue(inventory.isKnown(39));
          assertNull(inventory.item(39));
        }
      }
    }
  }

  @Test
  void leftAndRightChestPickupsPreserveObservedItemsOnEveryLegacyProtocol() {
    for (int protocol : registry(SERVERBOUND).supportedProtocolVersions()) {
      if (protocol >= 755) continue;
      var stack = new ItemStack(MinecraftKey.withDefaultNamespace("apple"), 5, protocol);
      var tag = new CompoundTag();
      tag.putString("owner", "chest");
      stack.setTag(tag);
      for (int button : new int[]{0, 1}) {
        var inventory = new PlayerInventory();
        MinecraftKey type = protocol >= 477 ? GENERIC_9X3 : MinecraftKey.withDefaultNamespace(button == 0 ? "chest" : "container");
        inventory.recordMenuOpen(2, type).acknowledgeOpen();
        Map<Integer, ItemStack> contents = new HashMap<>();
        for (int i = 0; i < 63; i++) contents.put(i, null);
        contents.put(0, stack);
        inventory.update(protocol, 2, true, contents, false, null).run();

        inventory.click(protocol, legacyPickup(protocol, 0, button, stack), false, false);
        inventory.click(protocol, legacyPickup(protocol, 54, 0, null), false, false);
        ItemStack moved = inventory.item(0);
        assertNotNull(moved, "protocol " + protocol);
        assertEquals(button == 0 ? 5 : 3, moved.amount());
        assertEquals(tag, moved.nbt());
        if (button == 0) assertNull(inventory.menuItem(2, 0));
        else assertEquals(2, inventory.menuItem(2, 0).amount());
      }
    }
  }

  @Test
  void legacyPickupRequiresAnObservedMatchingStackInAnOrdinaryChestSlot() {
    for (MinecraftKey type : List.of(FURNACE, GENERIC_9X3)) {
      var inventory = new PlayerInventory();
      inventory.recordMenuOpen(2, type).acknowledgeOpen();
      var apple = new ItemStack(MinecraftKey.withDefaultNamespace("apple"), 5, 754);
      inventory.update(754, 2, true, Map.of(0, apple), false, null).run();
      var reported = type.equals(FURNACE) ? apple : null;
      var changes = inventory.applyWithDebug(() -> inventory.click(754, legacyPickup(754, 0, 0, reported), false, false));
      assertEquals("unknown", changes.get("Cursor"));
      assertEquals("unknown", changes.get("Window 2 #0"));
    }
  }

  private static WindowClickHeaderPacket legacyPickup(int protocol, int slot, int button, ItemStack clicked) {
    return roundTrip(SERVERBOUND, WINDOW_CLICK, protocol, out -> {
      out.writeByte(2).writeShort(slot).writeByte(button).writeShort(1);
      if (protocol < 107) out.writeByte(0);
      else VARINT.encode(out, 0);
      ItemStack.codecFor(protocol).encode(out, clicked);
    });
  }

  @Test
  void dragAndCollectUseTheTranslatedClientProtocol() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new InventoryTracker());
      for (int protocol : registry(CLIENTBOUND).supportedProtocolVersions()) {
        User user = client(protocol);
        user.meta().abilities().setGameMode(GameMode.SURVIVAL);
        var inv = user.meta().inventory().playerInventory();
        var contents = new HashMap<Integer, ItemStack>();
        for (int i = 0; i <= 45; i++) contents.put(i, null);
        var pearl = new ItemStack(MinecraftKey.withDefaultNamespace("ender_pearl"), 15, protocol);
        for (int slot : new int[]{36, 37}) contents.put(slot, pearl);
        inv.update(protocol, 0, true, contents, true, pearl).run();
        click(user, WindowClickType.QUICK_CRAFT, -999, 4);
        click(user, WindowClickType.QUICK_CRAFT, 39, 5);
        click(user, WindowClickType.QUICK_CRAFT, 40, 5);
        assertTrue(inv.isKnown(3));
        click(user, WindowClickType.QUICK_CRAFT, -999, 6);
        assertFalse(inv.isKnown(3));
        assertFalse(inv.isKnown(4));
        assertEquals(15, inv.item(0).amount());
        inv.update(protocol, 0, true, contents, true, pearl).run();
        click(user, WindowClickType.PICKUP_ALL, 9, 0);
        assertFalse(inv.isKnown(0));
        assertEquals(15, inv.item(1).amount(), "stack limit on protocol " + protocol);
        assertTrue(inv.isKnown(3));
      }
    }
  }

  private static void click(User user, WindowClickType type, int slot, int button) {
    int protocol = user.protocolVersion();
    WindowClickHeaderPacket packet = roundTrip(SERVERBOUND, WINDOW_CLICK, protocol, out -> {
      out.writeByte(0);
      if (protocol >= 756) VARINT.encode(out, 0);
      out.writeShort(slot).writeByte(button);
      if (protocol < 755) out.writeShort(1);
      VARINT.encode(out, type.ordinal());
      if (protocol >= 755) VARINT.encode(out, 0);
      if (protocol >= 770) out.writeBoolean(false);
      else ItemStack.codecFor(protocol).encode(out, null);
    });
    PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
  }

  @Test
  void creativeEditsFollowClientPermissionsAcrossAcknowledgements() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new InventoryTracker());
      feedback.linker.linkSubscriptionsIn(new AbilityTracker());
      for (int protocol : registry(CLIENTBOUND).supportedProtocolVersions()) {
        User user = client(protocol);
        var abilities = user.meta().abilities();
        abilities.setGameMode(GameMode.SURVIVAL);
        var inventory = user.meta().inventory().playerInventory();
        var stack = new ItemStack(MinecraftKey.withDefaultNamespace("stone"), 2, protocol);
        inventory.restoreContents(Map.of(0, stack, 1, stack));
        MutableCreativeSlotPacket edit = WirePackets.createPlayPacket(SET_CREATIVE_SLOT, protocol);
        edit.setSlot(36);
        Runnable editHotbar = () -> PacketEventBus.dispatch(new PacketReceiveEvent(user, edit));
        editHotbar.run();
        assertTrue(inventory.isKnown(0));

        var flag = roundTrip(CLIENTBOUND, ABILITIES_OUT, protocol,
          out -> out.writeByte(8).writeFloat(0.05F).writeFloat(0.1F));
        var flagAck = send(new PacketSendEvent(user, flag));
        editHotbar.run();
        assertEquals(protocol < 770, inventory.isKnown(0), "ability flag on protocol " + protocol);
        assertFalse(abilities.canOpenCreativeInventory());
        var revoke = send(gameMode(user, GameMode.SURVIVAL));
        var grant = send(gameMode(user, GameMode.CREATIVE));
        PacketEventBus.dispatch(flagAck);
        PacketEventBus.dispatch(revoke);
        assertFalse(abilities.canOpenCreativeInventory());
        inventory.restoreContents(Map.of(0, stack, 1, stack));
        editHotbar.run();
        assertFalse(inventory.isKnown(0), "pending game mode on protocol " + protocol);

        PacketEventBus.dispatch(grant);
        assertTrue(abilities.canOpenCreativeInventory());
        var leaveCreative = send(gameMode(user, GameMode.SURVIVAL));
        inventory.restoreContents(Map.of(0, stack, 1, stack));
        editHotbar.run();
        assertFalse(inventory.isKnown(0));
        PacketEventBus.dispatch(leaveCreative);
        inventory.restoreContents(Map.of(0, stack, 1, stack));
        editHotbar.run();
        assertTrue(inventory.isKnown(0));
        assertEquals(2, inventory.item(1).amount());
      }
    }
  }

  private static PacketSendEvent gameMode(User user, GameMode mode) {
    return new PacketSendEvent(user, new GameStateChangeWirePacket(
      de.jpx3.intave.share.GameStateChangeType.CHANGE_GAME_MODE.id(), mode.id()));
  }

  @Test
  void cursorUpdatesUseTheAcknowledgedAbilitiesAndTheMenuAddressedAtSendTime() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new InventoryTracker());
      feedback.linker.linkSubscriptionsIn(new AbilityTracker());
      for (int protocol : new int[]{768, 769, 770, 777}) {
        User user = client(protocol);
        var inventory = user.meta().inventory().playerInventory();
        user.meta().abilities().setGameMode(GameMode.SURVIVAL);
        PacketEventBus.dispatch(send(contents(user, 0, "stone")));
        var apple = new ItemStack(MinecraftKey.withDefaultNamespace("apple"), 1, protocol);
        var abilities = roundTrip(CLIENTBOUND, ABILITIES_OUT, protocol,
          out -> out.writeByte(8).writeFloat(0.05F).writeFloat(0.1F));
        var enable = send(new PacketSendEvent(user, abilities));
        var cursor = send(cursor(user, apple));
        PacketEventBus.dispatch(enable);
        assertEquals(protocol >= 770 ? "unknown" : "apple",
          inventory.applyWithDebug(() -> PacketEventBus.dispatch(cursor)).get("Cursor"));

        user.meta().abilities().setGameMode(GameMode.CREATIVE);
        PacketEventBus.dispatch(send(contents(user, 0, "stone")));
        var personalCursor = send(cursor(user, apple));
        var chest = inventory.recordMenuOpen(2, GENERIC_9X1);
        assertEquals("unknown", inventory.applyWithDebug(() -> PacketEventBus.dispatch(personalCursor)).get("Cursor"));
        chest.acknowledgeOpen();
        var chestCursor = send(cursor(user, apple));
        var close = inventory.closeMenu(2);
        assertEquals("apple", inventory.applyWithDebug(() -> PacketEventBus.dispatch(chestCursor)).get("Cursor"));
        close.run();
        user.meta().abilities().setGameMode(GameMode.SURVIVAL);
        assertEquals("apple", inventory.applyWithDebug(() -> PacketEventBus.dispatch(send(cursor(user, apple)))).get("Cursor"));
      }
    }
  }

  private static PacketSendEvent cursor(User user, ItemStack stack) {
    int protocol = user.protocolVersion();
    Packet packet = roundTrip(CLIENTBOUND, SET_CURSOR_ITEM, protocol,
      out -> ItemStack.codecFor(protocol).encode(out, stack));
    return new PacketSendEvent(user, packet);
  }

  @Test
  void shiftClickMovesTheObservedArmorWithoutAnInventoryResend() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new InventoryTracker());
      User user = client(777);
      var inventory = user.meta().inventory().playerInventory();
      var helmet = new ItemStack(MinecraftKey.withDefaultNamespace("diamond_helmet"), 1, 777);
      var damage = MinecraftKey.withDefaultNamespace("damage");
      helmet.setComponents(ItemComponentPatch.EMPTY.with(damage, ItemComponentValue.of(17)));
      PacketEventBus.dispatch(send(slot(user, SET_SLOT, 0, 9, helmet)));
      PacketEventBus.dispatch(send(slot(user, SET_SLOT, 0, 5, null)));
      var hash = new HashedItemStack(helmet.type(), 1, Map.of(damage, 123), Set.of());
      Packet click = roundTrip(SERVERBOUND, WINDOW_CLICK, 777, out -> {
        VARINT.encode(out, 0);
        VARINT.encode(out, 0);
        out.writeShort(9).writeByte(0);
        VARINT.encode(out, 1); // QUICK_MOVE
        VARINT.encode(out, 2);
        out.writeShort(9).writeBoolean(false);
        out.writeShort(5);
        HashedItemStack.codecFor(777).encode(out, hash);
        out.writeBoolean(false);
      });
      PacketEventBus.dispatch(new PacketReceiveEvent(user, click));
      assertTrue(inventory.isKnown(9));
      assertNull(inventory.item(9));
      var equipped = inventory.equipped(EquipmentSlot.HEAD);
      assertEquals(17, equipped.components().get(damage).number().intValue());
      equipped.setAmount(2);
      assertEquals(1, inventory.item(39).amount());
      assertFalse(user.meta().inventory().hasUsableGlider());
    }
  }

  private static PacketSendEvent slot(User user, PacketType.Server type, int container, int slot, ItemStack stack) {
    int protocol = user.protocolVersion();
    Packet packet = roundTrip(CLIENTBOUND, type, protocol, out -> {
      if (type == SET_PLAYER_INVENTORY) {
        VARINT.encode(out, slot);
      } else {
        if (protocol >= 768) VARINT.encode(out, container);
        else out.writeByte(container);
        if (protocol >= 756) VARINT.encode(out, 0);
        out.writeShort(slot);
      }
      ItemStack.codecFor(protocol).encode(out, stack);
    });
    return new PacketSendEvent(user, packet);
  }

  @Test
  void predictedClickInvalidatesOnlyItsSlotsEvenWithAcknowledgementsInFlight() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new InventoryTracker());
      User user = client(777);
      var inventory = user.meta().inventory();
      var elytra = new ItemStack(MinecraftKey.withDefaultNamespace("elytra"), 1, 777);
      var equip = send(slot(user, SET_SLOT, 0, 6, elytra));
      var helmet = new ItemStack(MinecraftKey.withDefaultNamespace("iron_helmet"), 1, 777);
      helmet.setComponents(ItemComponentPatch.EMPTY.with(MinecraftKey.withDefaultNamespace("glider"), ItemComponentValue.EMPTY));
      var equipHead = send(slot(user, SET_SLOT, 0, 5, helmet));
      Packet click = roundTrip(SERVERBOUND, WINDOW_CLICK, 777, out -> {
        VARINT.encode(out, 0);
        VARINT.encode(out, 0);
        out.writeShort(6).writeByte(0);
        VARINT.encode(out, 0);
        VARINT.encode(out, 1);
        out.writeShort(6).writeBoolean(false);
        out.writeBoolean(false);
      });
      PacketEventBus.dispatch(new PacketReceiveEvent(user, click));
      PacketEventBus.dispatch(equip);
      assertFalse(inventory.hasUsableGlider());
      PacketEventBus.dispatch(equipHead);
      assertTrue(inventory.hasUsableGlider());
      PacketEventBus.dispatch(send(slot(user, SET_SLOT, 0, 5, null)));
      assertFalse(inventory.hasUsableGlider());
      PacketEventBus.dispatch(send(slot(user, SET_SLOT, 0, 6, elytra)));
      assertTrue(inventory.hasUsableGlider());
      assertEquals(elytra.type(), inventory.playerInventory().item(38).type());
    }
  }

  @Test
  void debugUsesVisibleWindowSlotsAndPrintsOnlyChanges() {
    var inventory = new PlayerInventory();
    inventory.recordMenuOpen(2, GENERIC_9X1).acknowledgeOpen();
    var tool = new ItemStack(MinecraftKey.withDefaultNamespace("iron_pickaxe"), 1, 777);
    var damage = MinecraftKey.withDefaultNamespace("damage");
    tool.setComponents(tool.components().with(damage, ItemComponentValue.of(17)));
    Map<Integer, ItemStack> contents = new HashMap<>();
    for (int i = 0; i < 45; i++) contents.put(i, null);
    contents.put(1, tool);
    contents.put(2, new ItemStack(MinecraftKey.withDefaultNamespace("oak_planks"), 32, 777));
    var changes = inventory.applyWithDebug(inventory.update(777, 2, true, contents, true, tool));
    assertEquals("Cursor → iron pickaxe (damage 17) | Window 2 #1 → iron pickaxe (damage 17) | Window 2 #2 → oak planks ×32 | 43 empty slots",
      ChatColor.stripColor(InventoryTracker.describeChanges(changes)));
    changes = inventory.applyWithDebug(() -> inventory.creativeEdit(777, 36));
    assertEquals("Hotbar #0 → unknown", ChatColor.stripColor(InventoryTracker.describeChanges(changes)));
    assertTrue(InventoryTracker.describeChanges(changes).contains(ChatColor.YELLOW + "unknown"));
    assertTrue(inventory.applyWithDebug(() -> inventory.creativeEdit(777, 36)).isEmpty());
  }

  @Test
  void appliesEachInventorySnapshotOnlyAfterItsNativeAcknowledgement() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new InventoryTracker());
      for (int protocol : new int[]{47, 777}) {
        User user = client(protocol);
        var inventory = user.meta().inventory();
        var slots = inventory.playerInventory();
        assertFalse(slots.isKnown(0));

        var cancelled = contents(user, 0, "stone", true);
        assertTrue(PacketEventBus.dispatch(cancelled).isEmpty());
        var otherWindow = contents(user, 1, "stone");
        assertEquals(List.of(otherWindow.packet()), PacketEventBus.dispatch(otherWindow));
        assertEquals(0, user.meta().connection().feedbackQueue().size());

        var first = send(contents(user, 0, "stone"));
        String nextItem = protocol == 47 ? "apple" : "totem_of_undying";
        var second = send(contents(user, 0, nextItem));
        assertNull(slots.menuItem(0, 1));

        PacketEventBus.dispatch(first);
        assertTrue(first.isCancelled());
        assertEquals("stone", slots.menuItem(0, 1).type().path());
        PacketEventBus.dispatch(second);
        assertTrue(second.isCancelled());
        assertEquals(nextItem, slots.menuItem(0, 1).type().path());
        assertEquals(0, user.meta().connection().feedbackQueue().size());
      }
    }
  }

  private static PacketReceiveEvent send(PacketSendEvent event) {
    var sent = PacketEventBus.dispatch(event);
    assertEquals(2, sent.size());
    assertSame(event.packet(), sent.get(0));
    NativeFeedbackTestSupport.assertFeedbackType(event.user().protocolVersion(), sent.get(1).type(), true);
    return NativeFeedbackTestSupport.acknowledgement(event.user(), sent.get(1));
  }

  private static PacketSendEvent contents(User user, int containerId, String item) {
    return contents(user, containerId, item, false);
  }

  private static PacketSendEvent contents(User user, int containerId, String item, boolean cancelled) {
    int protocol = user.protocolVersion();
    var stacks = ItemStack.codecFor(protocol);
    WindowBulkItemsPacket packet = roundTrip(CLIENTBOUND, WINDOW_ITEMS, protocol, out -> {
      if (protocol == 47) {
        out.writeByte(containerId).writeShort(2);
      } else {
        VARINT.encode(out, containerId);
        VARINT.encode(out, 0);
        VARINT.encode(out, 2);
      }
      stacks.encode(out, null);
      stacks.encode(out, new ItemStack(MinecraftKey.withDefaultNamespace(item), 1, protocol));
      if (protocol >= 756) stacks.encode(out, null);
    });
    return new PacketSendEvent(user, packet, cancelled);
  }

  private static User client(int protocol) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    UUID id = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      case "getUniqueId" -> id;
      default -> null;
    });
    return UserFactory.createTestUserFor(player, protocol);
  }
}

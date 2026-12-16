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

package de.jpx3.intave.player.inventory;

import de.jpx3.intave.item.*;
import de.jpx3.intave.packet.contract.immutable.HashedWindowClickPacket;
import de.jpx3.intave.packet.contract.immutable.WindowClickHeaderPacket;
import de.jpx3.intave.packet.contract.immutable.WindowClickPacket;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.WindowClickType;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.*;

import static de.jpx3.intave.share.WindowClickType.*;
import static org.junit.jupiter.api.Assertions.*;

final class PlayerInventoryClickTest {
  private static final MinecraftKey GENERIC_9X1 = MinecraftKey.withDefaultNamespace("generic_9x1");
  private static final MinecraftKey FURNACE = MinecraftKey.withDefaultNamespace("furnace");
  private static final MinecraftKey STONE = MinecraftKey.withDefaultNamespace("stone");
  private static final MinecraftKey HELMET = MinecraftKey.withDefaultNamespace("iron_helmet");
  private static final MinecraftKey DAMAGE = MinecraftKey.withDefaultNamespace("damage");

  @TestFactory
  List<DynamicTest> pickingUpAndPlacingStacksConservesItems() {
    List<DynamicTest> tests = new ArrayList<>();
    for (Format format : Format.values()) {
      for (int button : new int[]{0, 1}) {
        tests.add(DynamicTest.dynamicTest(format + " pickup button " + button, () -> {
          for (int count = 1; count <= 64; count++) {
            var inv = new PlayerInventory();
            Menu chest = inv.recordMenuOpen(1, GENERIC_9X1);
            Map<Integer, ItemStack> contents = emptySlots(45);
            contents.put(0, format.stone(count));
            inv.update(format.protocol, 1, true, contents, false, null).run();
            int taken = button == 0 ? count : (count + 1) / 2;
            inv.click(format.protocol, format.click(1, PICKUP, 0, button, format.stone(count),
              Collections.singletonMap(0, format.stone(count - taken)), format.stone(taken)), false, false);
            assertCount(count - taken, inv.menuItem(1, 0));
            assertTrue(chest.cursor.isKnown());
            assertCount(taken, chest.cursor.item());

            int placed = button == 0 ? taken : 1;
            inv.click(format.protocol, format.click(1, PICKUP, 36, button, null, Map.of(36, format.stone(placed)),
              format.stone(taken - placed)), false, false);
            assertTrue(inv.isKnown(0));
            assertCount(placed, inv.item(0));
            assertTrue(chest.cursor.isKnown());
            assertCount(taken - placed, chest.cursor.item());
          }
        }));
      }
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> noClickTypeCanSupplyAnUnobservedItem() {
    List<DynamicTest> tests = new ArrayList<>();
    for (Format format : Format.values()) {
      for (WindowClickType type : WindowClickType.values()) {
        tests.add(DynamicTest.dynamicTest(format + " " + type, () -> {
          var inv = new PlayerInventory();
          inv.restoreContents(Map.of(17, format.stone(3)));
          var helmet = new ItemStack(HELMET, 1, format.protocol);
          inv.click(format.protocol, format.click(0, type, 9, 0, helmet, Map.of(5, helmet), helmet), false, false);
          assertNull(inv.equipped(EquipmentSlot.HEAD));
          assertFalse(inv.hasEquipped((slot, item) -> true));
          for (var item : inv.contents().values()) {
            if (item != null) {
              assertEquals(STONE, item.type());
              assertEquals(3, item.amount());
            }
          }
        }));
      }
    }
    return tests;
  }

  @Test
  void cancelledClicksAndCreativeEditsWaitForAuthoritativeEquipment() {
    for (Format format : Format.values()) {
      var inv = new PlayerInventory();
      var helmet = new ItemStack(HELMET, 1, format.protocol);
      var contents = emptySlots(46);
      contents.put(9, helmet);
      inv.update(format.protocol, 0, true, contents, true, null).run();
      var observed = inv.update(format.protocol, 0, false, Map.of(5, helmet), false, null);
      var changed = new HashMap<Integer, ItemStack>();
      changed.put(9, null);
      changed.put(5, helmet);
      inv.click(format.protocol, format.click(0, QUICK_MOVE, 9, 0, helmet, changed, null), true, false);
      observed.run();
      assertFalse(inv.isKnown(39));
      inv.update(format.protocol, 0, false, Map.of(5, helmet), false, null).run();
      assertEquals(HELMET, inv.equipped(EquipmentSlot.HEAD).type());
      inv.creativeEdit(format.protocol, 5);
      assertFalse(inv.isKnown(39));
      assertNull(inv.equipped(EquipmentSlot.HEAD));
    }
  }

  @Test
  void pickupSwapsDistinctElytrasBeforeTheChestSlotIsConfirmed() {
    // Delayed GameTest, 26.3. The next glide starts three frames before the slot update.
    for (int protocol : new int[]{774, 777}) {
      var inventory = new PlayerInventory();
      var fresh = new ItemStack(MinecraftKey.withDefaultNamespace("elytra"), 1, protocol);
      var worn = fresh.copy();
      worn.setComponents(worn.components().with(DAMAGE, ItemComponentValue.of(17)));
      var contents = emptySlots(46);
      contents.put(6, worn);
      contents.put(9, fresh);
      inventory.update(protocol, 0, true, contents, true, null).run();
      inventory.click(protocol, Format.HASH.click(0, PICKUP, 9, 0, fresh,
        Collections.singletonMap(9, null), fresh), false, false);
      inventory.click(protocol, Format.HASH.click(0, PICKUP, 6, 0, worn, Map.of(6, fresh), worn), false, false);
      inventory.click(protocol, Format.HASH.click(0, PICKUP, 9, 0, null, Map.of(9, worn), null), false, false);
      inventory.closeMenu(0).run();

      assertTrue(ItemStack.matches(fresh, inventory.equipped(EquipmentSlot.CHEST)));
      assertTrue(ItemStack.matches(worn, inventory.item(9)));
    }
  }

  @Test
  void equipmentMovesKeepOnlyTheServerObservedComponents() {
    for (Format format : new Format[]{Format.STACK, Format.HASH}) {
      var inv = new PlayerInventory();
      var helmet = new ItemStack(HELMET, 1, format.protocol);
      helmet.setComponents(helmet.components().with(DAMAGE, ItemComponentValue.of(17)));
      var contents = emptySlots(46);
      contents.put(9, helmet);
      inv.update(format.protocol, 0, true, contents, true, null).run();
      var report = helmet.copy();
      report.setComponents(report.components().with(DAMAGE, ItemComponentValue.of(1)));
      var changed = new HashMap<Integer, ItemStack>();
      changed.put(9, null);
      changed.put(5, report);
      inv.click(format.protocol, format.click(0, QUICK_MOVE, 9, 0, null, changed, null), false, false);
      assertTrue(inv.isKnown(9));
      assertNull(inv.item(9));
      assertEquals(17, inv.equipped(EquipmentSlot.HEAD).components().get(DAMAGE).number().intValue());
    }
  }

  @Test
  void hotbarAndOffhandSwapsExchangeBothObservedStacks() {
    for (Format format : Format.values()) {
      for (int button : new int[]{0, 8, 40}) {
        var inv = new PlayerInventory();
        int menuSlot = button == 40 ? 45 : 36 + button;
        var contents = emptySlots(46);
        contents.put(12, format.stone(7));
        contents.put(menuSlot, format.stone(3));
        inv.update(format.protocol, 0, true, contents, true, null).run();
        inv.click(format.protocol, format.click(0, SWAP, 12, button, null,
          Map.of(12, format.stone(3), menuSlot, format.stone(7)), null), false, false);
        assertCount(3, inv.item(12));
        assertCount(7, inv.item(button));
        assertTrue(inv.isKnown(11));
        assertNull(inv.item(11));
      }
    }
  }

  @Test
  void shiftClickUsesTheFirstVanillaDestinationAndWaitsForUnknownSlots() {
    for (Format format : new Format[]{Format.STACK, Format.HASH}) {
      for (boolean firstSlotKnown : new boolean[]{true, false}) {
        var inv = new PlayerInventory();
        var contents = emptySlots(46);
        contents.put(9, format.stone(2));
        if (!firstSlotKnown) contents.remove(36);
        inv.update(format.protocol, 0, true, contents, true, null).run();
        var changed = new HashMap<Integer, ItemStack>();
        changed.put(9, null);
        changed.put(firstSlotKnown ? 36 : 37, format.stone(2));
        inv.click(format.protocol, format.click(0, QUICK_MOVE, 9, 0, null, changed, null), false, false);
        if (firstSlotKnown) {
          assertCount(2, inv.item(0));
          assertTrue(inv.isKnown(9));
          assertNull(inv.item(9));
        } else {
          assertNull(inv.item(1));
          assertFalse(inv.isKnown(9));
        }
      }
    }
  }

  @Test
  void shiftClickScansChestsForwardAndPlayerStorageBackward() {
    for (Format format : new Format[]{Format.STACK, Format.HASH}) {
      var inv = new PlayerInventory();
      inv.recordMenuOpen(1, GENERIC_9X1);
      var contents = emptySlots(45);
      contents.put(4, format.stone(5));
      inv.update(format.protocol, 1, true, contents, true, null).run();
      var changed = new HashMap<Integer, ItemStack>();
      changed.put(4, null);
      changed.put(44, format.stone(5));
      inv.click(format.protocol, format.click(1, QUICK_MOVE, 4, 0, null, changed, null), false, false);
      assertCount(5, inv.item(8));
      assertNull(inv.menuItem(1, 4));
      changed.clear();
      changed.put(44, null);
      changed.put(0, format.stone(5));
      inv.click(format.protocol, format.click(1, QUICK_MOVE, 44, 1, null, changed, null), false, false);
      assertCount(5, inv.menuItem(1, 0));
      assertTrue(inv.isKnown(8));
      assertNull(inv.item(8));
    }
  }

  @Test
  void aPossibleMergePreventsAWholeStackShiftClickPrediction() {
    for (Format format : new Format[]{Format.STACK, Format.HASH}) {
      var inv = new PlayerInventory();
      var contents = emptySlots(46);
      contents.put(9, format.stone(3));
      contents.put(44, format.stone(1));
      inv.update(format.protocol, 0, true, contents, true, null).run();
      var changed = new HashMap<Integer, ItemStack>();
      changed.put(9, null);
      changed.put(36, format.stone(3));
      inv.click(format.protocol, format.click(0, QUICK_MOVE, 9, 0, null, changed, null), false, false);
      assertNull(inv.item(0));
      assertFalse(inv.isKnown(9));
    }
  }

  @Test
  void workstationResultSlotsRequireServerConfirmation() {
    for (Format format : Format.values()) {
      var inv = new PlayerInventory();
      var menu = inv.recordMenuOpen(1, FURNACE);
      var contents = emptySlots(39);
      contents.put(2, format.stone(3));
      inv.update(format.protocol, 1, true, contents, true, null).run();
      inv.click(format.protocol, format.click(1, PICKUP, 2, 0, format.stone(3), Collections.singletonMap(2, null),
        format.stone(3)), false, false);
      assertFalse(menu.cursor.isKnown());
      assertTrue(inv.isKnown(0));
      inv.update(format.protocol, 1, false, Map.of(2, format.stone(2)), true, format.stone(1)).run();
      assertCount(2, inv.menuItem(1, 2));
      assertCount(1, menu.cursor.item());
    }
  }

  @Test
  void anUnconfirmedPickupCanOnlyInvalidateItsOwnSlotAndCursor() {
    for (Format format : new Format[]{Format.STACK, Format.HASH}) {
      for (Map<Integer, ItemStack> report : List.of(Map.<Integer, ItemStack>of(), Map.of(5, format.stone(2)))) {
        var inv = new PlayerInventory();
        var contents = emptySlots(46);
        contents.put(9, format.stone(3));
        contents.put(5, new ItemStack(HELMET, 1, format.protocol));
        inv.update(format.protocol, 0, true, contents, true, null).run();
        inv.click(format.protocol, format.click(0, PICKUP, 9, 0, null, report, format.stone(3)), false, false);
        assertFalse(inv.isKnown(9));
        assertTrue(inv.isKnown(39));
        assertEquals(HELMET, inv.item(39).type());
      }
    }
  }

  @Test
  void cloningOnlyMakesTheCursorUnknown() {
    for (Format format : Format.values()) {
      var inv = new PlayerInventory();
      var menu = inv.recordMenuOpen(1, GENERIC_9X1);
      var contents = emptySlots(45);
      contents.put(36, format.stone(1));
      contents.put(37, format.stone(2));
      inv.update(format.protocol, 1, true, contents, true, null).run();
      inv.click(format.protocol, format.click(1, CLONE, 36, 2, null, Map.of(37, format.stone(3)), format.stone(64)), false, false);
      assertFalse(menu.cursor.isKnown());
      assertCount(1, inv.item(0));
      assertCount(2, inv.item(1));
    }
  }

  @Test
  void unknownArmorRemovalPermissionsRequireFreshEquipmentEvidence() {
    for (Format format : Format.values()) {
      var inv = new PlayerInventory();
      var helmet = new ItemStack(HELMET, 1, format.protocol);
      helmet.setEnchantments(ItemEnchantments.of(Map.of(MinecraftKey.withDefaultNamespace("binding_curse"), 1)));
      var contents = emptySlots(46);
      contents.put(5, helmet);
      inv.update(format.protocol, 0, true, contents, true, null).run();
      inv.click(format.protocol, format.click(0, PICKUP, 5, 0, helmet, Collections.singletonMap(5, null), helmet), false, false);
      inv.click(format.protocol, format.click(0, PICKUP, 36, 0, null, Map.of(36, helmet), null), false, false);
      assertFalse(inv.isKnown(39));
      assertNull(inv.item(0));
      inv.update(format.protocol, 0, false, Map.of(5, helmet), false, null).run();
      assertEquals(HELMET, inv.item(39).type());
    }
  }

  @Test
  void outsideClicksCanOnlyDropFromTheCursor() {
    for (Format format : Format.values()) {
      for (WindowClickType type : new WindowClickType[]{PICKUP, QUICK_MOVE, SWAP, CLONE, THROW, PICKUP_ALL}) {
        var inv = new PlayerInventory();
        inv.recordMenuOpen(1, GENERIC_9X1);
        var contents = emptySlots(45);
        contents.put(0, format.stone(8));
        contents.put(36, format.stone(4));
        inv.update(format.protocol, 1, true, contents, true, format.stone(2)).run();
        int button = type == CLONE ? 2 : 0;
        var click = format.click(1, type, -999, button, null, Map.of(), null);
        var changes = inv.applyWithDebug(() -> inv.click(format.protocol, click, false, false));
        assertEquals(type == PICKUP || type == QUICK_MOVE ? Map.of("Cursor", "unknown") : Map.of(),
          changes, format + " " + type);
      }
    }
  }

  @Test
  void unsupportedButtonsAndSlotAddressesLeaveObservedItemsIntact() {
    for (Format format : Format.values()) {
      var inv = new PlayerInventory();
      var contents = emptySlots(46);
      contents.put(9, format.stone(5));
      inv.update(format.protocol, 0, true, contents, true, null).run();
      for (var type : new WindowClickType[]{PICKUP, QUICK_MOVE, SWAP, THROW}) {
        inv.click(format.protocol, format.click(0, type, 9, -1, format.stone(5), Map.of(), null), false, false);
        inv.click(format.protocol, format.click(0, type, 46, 0, null, Map.of(), null), false, false);
        assertCount(5, inv.item(9));
      }
    }
  }

  @Test
  void splittingAStackRoundsUpWithoutCountOverflow() {
    var inv = new PlayerInventory();
    var contents = emptySlots(46);
    contents.put(9, Format.HASH.stone(Integer.MAX_VALUE));
    inv.update(777, 0, true, contents, true, null).run();
    inv.click(777, Format.HASH.click(0, PICKUP, 9, 1, null, Map.of(9, Format.HASH.stone(1_073_741_823)),
      Format.HASH.stone(1_073_741_824)), false, false);
    assertCount(1_073_741_823, inv.item(9));
  }

  @Test
  void aReusedWindowIdRequiresFreshEvidenceForSharedSlots() {
    var inv = new PlayerInventory();
    var format = Format.LEGACY;
    inv.recordMenuOpen(1, GENERIC_9X1);
    var smallChest = emptySlots(45);
    smallChest.put(10, format.stone(5));
    smallChest.put(36, format.stone(1));
    inv.update(format.protocol, 1, true, smallChest, false, null).run();

    inv.recordMenuOpen(1, MinecraftKey.withDefaultNamespace("generic_9x3"));
    var largeChest = emptySlots(63);
    var pending = inv.update(format.protocol, 1, true, largeChest, false, null);
    inv.click(format.protocol, format.click(1, SWAP, 10, 0, null, Map.of(), null), false, false);
    assertFalse(inv.isKnown(0));
    assertFalse(inv.isKnown(10));
    pending.run();
    assertFalse(inv.isKnown(0));
    inv.update(format.protocol, 1, false, Map.of(54, format.stone(4)), false, null).run();
    assertCount(4, inv.item(0));
  }

  @Test
  void clicksBeforeTheOpenAcknowledgementCannotCommitASwap() {
    var inv = new PlayerInventory();
    var format = Format.LEGACY;
    inv.restoreContents(Map.of(0, format.stone(1), 9, format.stone(4)));
    var menu = inv.recordMenuOpen(1, GENERIC_9X1);
    var pending = inv.update(format.protocol, 1, true, emptySlots(45), false, null);
    inv.click(format.protocol, format.click(1, SWAP, 9, 0, null, Map.of(), null), false, false);
    assertFalse(inv.isKnown(0));
    assertFalse(inv.isKnown(9));
    assertTrue(menu.acknowledgeOpen());
    pending.run();
    assertFalse(inv.isKnown(0));
    assertFalse(inv.isKnown(9));
    assertTrue(inv.isKnown(10));
  }

  @Test
  void dragOnlyInvalidatesSelectedCompatibleSlotsOnRelease() {
    for (Format format : Format.values()) {
      for (int mode : new int[]{0, 1, 2}) {
        var inv = new PlayerInventory();
        var menu = inv.recordMenuOpen(1, GENERIC_9X1);
        var contents = emptySlots(45);
        contents.put(37, format.stone(1));
        contents.put(38, new ItemStack(HELMET, 1, format.protocol));
        contents.put(39, format.stone(64));
        contents.put(40, format.stone(3));
        inv.update(format.protocol, 1, true, contents, true, format.stone(5)).run();
        var changes = inv.applyWithDebug(() -> {
          drag(inv, format, 1, -999, mode * 4, true);
          for (int index : new int[]{36, 36, 37, 38, 39}) drag(inv, format, 1, index, mode * 4 + 1, true);
        });
        assertTrue(changes.isEmpty());
        drag(inv, format, 1, -999, mode * 4 + 2, true);
        assertFalse(inv.isKnown(0));
        assertFalse(inv.isKnown(1));
        assertFalse(menu.cursor.isKnown());
        assertEquals(HELMET, inv.item(2).type());
        assertCount(64, inv.item(3));
        assertCount(3, inv.item(4));
        assertTrue(inv.isKnown(5));
      }
    }
  }

  @Test
  void incompleteInterruptedAndUnauthorizedDragsLeaveInventoryIntact() {
    for (Format format : Format.values()) {
      var inv = new PlayerInventory();
      var contents = emptySlots(46);
      contents.put(5, new ItemStack(HELMET, 1, format.protocol));
      inv.update(format.protocol, 0, true, contents, true, format.stone(3)).run();
      var changes = inv.applyWithDebug(() -> {
        drag(inv, format, 0, 36, 1, false);
        drag(inv, format, 0, -999, 2, false);
        drag(inv, format, 0, -999, 8, false);
        drag(inv, format, 0, 36, 9, false);
        drag(inv, format, 0, -999, 10, false);
        drag(inv, format, 0, -999, 0, false);
        drag(inv, format, 0, 36, 1, false);
        inv.click(format.protocol, format.click(0, PICKUP, 36, 0, null, Map.of(), null), false, false);
        drag(inv, format, 0, -999, 2, false);
        drag(inv, format, 0, -999, 4, false);
        drag(inv, format, 0, 5, 5, false);
        drag(inv, format, 0, 0, 5, false);
        drag(inv, format, 0, -999, 6, false);
      });
      assertTrue(changes.isEmpty());
    }
  }

  @Test
  void aDragCannotSelectMoreOrdinarySlotsThanTheCursorCanSupplyOrSurviveMenuReuse() {
    for (Format format : Format.values()) {
      var inv = new PlayerInventory();
      inv.recordMenuOpen(1, GENERIC_9X1);
      inv.update(format.protocol, 1, true, emptySlots(45), true, format.stone(1)).run();
      drag(inv, format, 1, -999, 0, false);
      drag(inv, format, 1, 36, 1, false);
      drag(inv, format, 1, 37, 1, false);
      drag(inv, format, 1, -999, 2, false);
      assertFalse(inv.isKnown(0));
      assertTrue(inv.isKnown(1));

      inv.update(format.protocol, 1, true, emptySlots(45), true, format.stone(3)).run();
      drag(inv, format, 1, -999, 0, false);
      drag(inv, format, 1, 36, 1, false);
      inv.closeMenu(1).run();
      inv.recordMenuOpen(1, GENERIC_9X1);
      inv.update(format.protocol, 1, true, emptySlots(45), true, format.stone(3)).run();
      assertTrue(inv.applyWithDebug(() -> drag(inv, format, 1, -999, 2, false)).isEmpty());
    }
  }

  @Test
  void doubleClickRespectsStackIdentityScanDirectionAndRemainingCapacity() {
    for (Format format : Format.values()) {
      for (int direction : new int[]{0, 1}) {
        var inv = new PlayerInventory();
        var contents = emptySlots(46);
        contents.put(36, format.stone(64));
        contents.put(37, format.stone(2));
        contents.put(38, format.stone(4));
        contents.put(39, format.stone(2));
        var different = format.stone(1);
        if (format.protocol < 766) {
          different.setTag(new com.viaversion.nbt.tag.CompoundTag(Map.of("marked", new com.viaversion.nbt.tag.IntTag(1))));
        } else {
          different.setComponents(different.components().with(DAMAGE, ItemComponentValue.of(1)));
        }
        contents.put(40, different);
        contents.put(41, new ItemStack(HELMET, 1, format.protocol));
        inv.update(format.protocol, 0, true, contents, true, format.stone(62)).run();
        inv.click(format.protocol, format.click(0, PICKUP_ALL, 9, direction, null, Map.of(41, format.stone(2)), null), true, false);
        assertTrue(inv.isKnown(9));
        assertCount(64, inv.item(0));
        assertEquals(direction == 1, inv.isKnown(1));
        assertCount(4, inv.item(2));
        assertEquals(direction == 0, inv.isKnown(3));
        assertCount(1, inv.item(4));
        assertEquals(HELMET, inv.item(5).type());
      }
    }
  }

  @Test
  void doubleClickLeavesFullAndEmptyCursorsAndOccupiedClickOriginsAlone() {
    for (Format format : Format.values()) {
      var inv = new PlayerInventory();
      var contents = emptySlots(46);
      contents.put(36, format.stone(1));
      for (int count : new int[]{0, 64, 1}) {
        inv.update(format.protocol, 0, true, contents, true, format.stone(count)).run();
        int origin = count == 1 ? 36 : 9;
        var click = format.click(0, PICKUP_ALL, origin, 0, null, Map.of(36, format.stone(2)), null);
        assertTrue(inv.applyWithDebug(() -> inv.click(format.protocol, click, false, false)).isEmpty());
      }
    }
  }

  @Test
  void earlierCloseFeedbackCannotInterruptANewerPersonalDrag() {
    var inv = new PlayerInventory();
    var format = Format.HASH;
    var earlierClose = inv.closeMenu(0);
    inv.update(format.protocol, 0, true, emptySlots(46), true, format.stone(3)).run();
    drag(inv, format, 0, -999, 0, false);
    drag(inv, format, 0, 36, 1, false);
    earlierClose.run();
    drag(inv, format, 0, -999, 2, false);
    assertFalse(inv.isKnown(0));
    assertTrue(inv.isKnown(1));
  }

  @Test
  void dragHonorsWorkstationInputsAndKeepsUnrelatedOutputsKnown() {
    for (Format format : Format.values()) {
      var inv = new PlayerInventory();
      var menu = inv.recordMenuOpen(1, MinecraftKey.withDefaultNamespace("enchantment"));
      inv.update(format.protocol, 1, true, emptySlots(38), true, format.stone(3)).run();
      drag(inv, format, 1, -999, 0, false);
      drag(inv, format, 1, 1, 1, false);
      drag(inv, format, 1, 29, 1, false);
      drag(inv, format, 1, -999, 2, false);
      assertTrue(menu.slots()[1].isKnown());
      assertTrue(menu.slots()[0].isKnown());
      assertFalse(inv.isKnown(0));
      inv.closeMenu(1).run();
      menu = inv.recordMenuOpen(2, MinecraftKey.withDefaultNamespace("grindstone"));
      var contents = emptySlots(39);
      contents.put(2, format.stone(1));
      inv.update(format.protocol, 2, true, contents, true, format.stone(3)).run();
      drag(inv, format, 2, -999, 0, false);
      drag(inv, format, 2, 30, 1, false);
      drag(inv, format, 2, -999, 2, false);
      assertCount(1, menu.slots()[2].item());
    }
  }

  @Test
  void singleSlotDragUsesTheStacksVisibleAtRelease() {
    for (Format format : Format.values()) {
      var inv = new PlayerInventory();
      inv.update(format.protocol, 0, true, emptySlots(46), true, format.stone(3)).run();
      drag(inv, format, 0, -999, 0, false);
      drag(inv, format, 0, 36, 1, false);
      var replacement = new ItemStack(HELMET, 1, format.protocol);
      inv.update(format.protocol, 0, false, Map.of(36, replacement), false, null).run();
      drag(inv, format, 0, -999, 2, false);
      assertEquals(format.protocol < 755, inv.isKnown(0));
      assertTrue(inv.isKnown(1));
    }
  }

  @Test
  void doubleClickWithAnUnknownCursorProtectsEmptyAndUnstackableSlots() {
    for (Format format : Format.values()) {
      var inv = new PlayerInventory();
      var contents = emptySlots(46);
      contents.put(36, format.stone(63));
      contents.put(37, new ItemStack(HELMET, 1, format.protocol));
      contents.put(39, format.stone(2));
      inv.update(format.protocol, 0, true, contents, false, null).run();
      inv.click(format.protocol, format.click(0, PICKUP_ALL, 9, 0, null, Map.of(), null), false, false);
      assertFalse(inv.isKnown(0));
      assertEquals(HELMET, inv.item(1).type());
      assertTrue(inv.isKnown(2));
      assertCount(2, inv.item(3));
      assertTrue(inv.isKnown(9));
    }
  }

  @Test
  void doubleClickAccountsForSlotUpdatesAlreadySentToTheClient() {
    for (Format format : Format.values()) {
      var inv = new PlayerInventory();
      var contents = emptySlots(46);
      inv.update(format.protocol, 0, true, contents, true, format.stone(63)).run();
      var pending = inv.update(format.protocol, 0, false, Map.of(36, format.stone(2)), false, null);
      inv.click(format.protocol, format.click(0, PICKUP_ALL, 9, 0, null, Map.of(), null), false, false);
      pending.run();
      assertFalse(inv.isKnown(0));
      assertTrue(inv.isKnown(1));
      inv.update(format.protocol, 0, false, Map.of(36, format.stone(1)), false, null).run();
      assertCount(1, inv.item(0));
    }
  }

  private static void drag(PlayerInventory inventory, Format format, int menu, int slot, int button, boolean infiniteMaterials) {
    var click = format.click(menu, QUICK_CRAFT, slot, button, null, Map.of(40, format.stone(17)), null);
    inventory.click(format.protocol, click, false, infiniteMaterials);
  }

  @Test
  void emptyShiftClickCannotFillADestination() {
    for (Format format : Format.values()) {
      var inv = new PlayerInventory();
      inv.update(format.protocol, 0, true, emptySlots(46), true, null).run();
      inv.click(format.protocol, format.click(0, QUICK_MOVE, 9, 0, null, Map.of(36, format.stone(2)), null), false, false);
      assertNull(inv.item(0));
      assertNull(inv.item(9));
    }
  }

  @Test
  void shiftClickReconciliationPreservesOccupiedEquipment() {
    for (Format format : new Format[]{Format.STACK, Format.HASH}) {
      var inv = new PlayerInventory();
      var contents = emptySlots(46);
      contents.put(5, new ItemStack(HELMET, 1, format.protocol));
      contents.put(9, format.stone(3));
      inv.update(format.protocol, 0, true, contents, true, null).run();
      inv.click(format.protocol, format.click(0, QUICK_MOVE, 9, 0, null, Collections.singletonMap(5, null), null), false, false);
      assertEquals(HELMET, inv.equipped(EquipmentSlot.HEAD).type());
      assertFalse(inv.isKnown(9));
    }
  }

  @Test
  void legacyWorkstationSwapInvalidatesBothPotentialParticipants() {
    var format = Format.LEGACY;
    var inv = new PlayerInventory();
    var menu = inv.recordMenuOpen(1, FURNACE);
    var contents = emptySlots(39);
    contents.put(2, format.stone(1));
    contents.put(30, format.stone(2));
    inv.update(format.protocol, 1, true, contents, false, null).run();
    inv.click(format.protocol, format.click(1, SWAP, 2, 0, null, Map.of(), null), false, false);
    assertFalse(menu.slot(1, 2).isKnown());
    assertFalse(inv.isKnown(0));
    assertTrue(inv.isKnown(1));
    assertTrue(menu.cursor.isKnown());
  }

  @Test
  void mismatchingCountsAndEquipmentTypesDoNotCommitAPartialMove() {
    for (Format format : new Format[]{Format.STACK, Format.HASH}) {
      var inv = new PlayerInventory();
      Map<Integer, ItemStack> contents = emptySlots(46);
      contents.put(9, format.stone(5));
      inv.update(format.protocol, 0, true, contents, true, null).run();
      inv.click(format.protocol, format.click(0, PICKUP, 9, 1, null, Map.of(9, format.stone(1)), format.stone(3)), false, false);
      assertFalse(inv.isKnown(9));
      assertTrue(inv.isKnown(10));

      inv.update(format.protocol, 0, true, contents, true, format.stone(1)).run();
      inv.click(format.protocol, format.click(0, PICKUP, 5, 0, null, Map.of(5, format.stone(1)), null), false, false);
      assertNull(inv.equipped(EquipmentSlot.HEAD));
      assertCount(5, inv.item(9));
    }
  }

  @Test
  void ambiguousMergesAndOutsideClicksLeaveUnrelatedSlotsAlone() {
    for (Format format : Format.values()) {
      var inv = new PlayerInventory();
      Map<Integer, ItemStack> contents = emptySlots(46);
      contents.put(9, format.stone(4));
      contents.put(10, format.stone(1));
      inv.update(format.protocol, 0, true, contents, true, format.stone(3)).run();
      inv.click(format.protocol, format.click(0, PICKUP, 9, 0, format.stone(4), Map.of(9, format.stone(7)), null), false, false);
      assertFalse(inv.isKnown(9));
      inv.click(format.protocol, format.click(0, PICKUP, -999, 0, null, Map.of(), null), false, false);
      assertCount(1, inv.item(10));
      inv.click(format.protocol, format.click(3, PICKUP, 10, 0, format.stone(1), Map.of(), null), false, false);
      assertCount(1, inv.item(10));
    }
  }

  private static Map<Integer, ItemStack> emptySlots(int size) {
    Map<Integer, ItemStack> slots = new HashMap<>();
    for (int i = 0; i < size; i++) slots.put(i, null);
    return slots;
  }

  private static void assertCount(int count, ItemStack stack) {
    if (count == 0) assertNull(stack);
    else {
      assertNotNull(stack);
      assertEquals(STONE, stack.type());
      assertEquals(count, stack.amount());
    }
  }

  private enum Format {
    LEGACY(754), STACK(769), HASH(777);

    final int protocol;
    Format(int protocol) { this.protocol = protocol; }

    ItemStack stone(int count) { return count == 0 ? null : new ItemStack(STONE, count, protocol); }

    WindowClickHeaderPacket click(int menu, WindowClickType type, int slot, int button,
                                  ItemStack before, Map<Integer, ItemStack> after, ItemStack carried) {
      if (this == HASH) {
        Map<Integer, HashedItemStack> changes = new HashMap<>();
        after.forEach((index, stack) -> changes.put(index, hash(stack)));
        return new HashClick(menu, type, slot, button, changes, hash(carried));
      }
      boolean predictions = this == STACK;
      return new StackClick(menu, type, slot, button, predictions, predictions ? null : before,
        predictions ? after : Map.of(), predictions ? carried : null);
    }

    private static HashedItemStack hash(ItemStack stack) {
      return stack == null ? null : new HashedItemStack(stack.type(), stack.amount(), Map.of(), Set.of());
    }
  }

  private record StackClick(int containerId, WindowClickType clickType, int slot, int button,
                            boolean hasSlotPredictions, ItemStack clickedItem, Map<Integer, ItemStack> itemMap,
                            ItemStack carriedItem) implements WindowClickPacket {
    @Override public boolean hasClickedItem() { return !hasSlotPredictions; }
    @Override public boolean hasCarriedItem() { return hasSlotPredictions; }
    @Override public OptionalInt revision() { return OptionalInt.of(0); }
  }

  private record HashClick(int containerId, WindowClickType clickType, int slot, int button,
                           Map<Integer, HashedItemStack> hashedItemMap, HashedItemStack hashedCarriedItem)
      implements HashedWindowClickPacket {
    @Override public OptionalInt revision() { return OptionalInt.of(0); }
  }
}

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

import com.google.gson.JsonParser;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemEnchantments;
import de.jpx3.intave.item.ItemRegistry;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.MinecraftKey;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static de.jpx3.intave.share.PlayerHand.MAIN_HAND;
import static de.jpx3.intave.share.PlayerHand.OFF_HAND;
import static org.junit.jupiter.api.Assertions.*;

final class ElytraEquipTest {
  private static final MinecraftKey ELYTRA = MinecraftKey.withDefaultNamespace("elytra");
  private static final MinecraftKey CHESTPLATE = MinecraftKey.withDefaultNamespace("diamond_chestplate");
  private static final MinecraftKey EQUIPPABLE = MinecraftKey.withDefaultNamespace("equippable");
  private static final MinecraftKey BINDING = MinecraftKey.withDefaultNamespace("binding_curse");

  @Test
  void emptyChestAndCreativeCopyFollowTheClientRelease() {
    for (int protocol : ItemRegistry.supportedProtocolVersions()) {
      for (boolean creative : new boolean[]{false, true}) {
        var held = new ItemStack(ELYTRA, 1, protocol);
        var inventory = inventory(held, null);
        assertEquals(protocol >= 107, inventory.predictElytraEquip(protocol, MAIN_HAND, creative, creative), "protocol " + protocol);
        assertTrue(ItemStack.matches(protocol >= 107 ? held : null, inventory.item(38)));
        boolean keepsItem = protocol < 107 || creative && protocol >= 766;
        assertTrue(ItemStack.matches(keepsItem ? held : null, inventory.item(0)), "protocol " + protocol);
      }
    }
  }

  @Test
  void ordinaryEnchantmentsAllowSwappingStartingIn1_19_4() {
    for (int protocol : new int[]{761, 762, 763, 764, 765, 766, 767, 768, 774, 777, 778, 779}) {
      var armor = new ItemStack(CHESTPLATE, 1, protocol);
      armor.setEnchantments(ItemEnchantments.of(Map.of(MinecraftKey.withDefaultNamespace("protection"), 4)));
      assertSwap(armor, false, protocol >= 762);
      assertSwap(armor, true, protocol >= 762);
    }
  }

  @Test
  void creativeBypassesBindingOnlySince1_20_2() {
    for (int protocol : new int[]{762, 763, 764, 766, 767, 768, 774, 778, 779}) {
      var armor = new ItemStack(CHESTPLATE, 1, protocol);
      armor.setEnchantments(ItemEnchantments.of(Map.of(BINDING, 1)));
      assertSwap(armor, false, false);
      assertSwap(armor, true, protocol >= 764);
    }
  }

  private void assertSwap(ItemStack armor, boolean creative, boolean swaps) {
    var held = new ItemStack(ELYTRA, 1, armor.protocol());
    var inventory = inventory(held, armor);
    assertEquals(swaps, inventory.predictElytraEquip(armor.protocol(), MAIN_HAND, creative, creative), "protocol " + armor.protocol());
    assertTrue(ItemStack.matches(swaps ? held : armor, inventory.item(38)));
    assertTrue(ItemStack.matches(swaps ? armor : held, inventory.item(0)));
  }

  @Test
  void comparesComponentsExactlyAndCountsOnlyBefore1_21_2() {
    for (int protocol : new int[]{766, 767, 768, 774, 778, 779}) {
      var held = new ItemStack(ELYTRA, 1, protocol);
      assertFalse(inventory(held, held.copy()).predictElytraEquip(protocol, MAIN_HAND, false, false));
      assertEquals(protocol < 768, inventory(held, held.copyWithAmount(2)).predictElytraEquip(protocol, MAIN_HAND, false, false));
      var worn = held.copy();
      worn.setEnchantments(ItemEnchantments.of(Map.of(MinecraftKey.withDefaultNamespace("unbreaking"), 3)));
      assertSwap(worn, false, true);
    }
  }

  @Test
  void differingGliderComponentsSwapEvenWhenTheItemsLookStackable() {
    var worn = new ItemStack(ELYTRA, 1, 774);
    worn.setComponents(worn.components().without(MinecraftKey.withDefaultNamespace("glider")));
    assertNull(worn.usableGliderSlot());
    assertSwap(worn, false, true);
  }

  @Test
  void componentControlsUsePrioritySlotAndSwapping() {
    var held = custom(774, 4, true, null);
    var inventory = inventory(held, null);
    assertTrue(inventory.predictElytraEquip(774, MAIN_HAND, false, false));
    assertTrue(ItemStack.matches(held, inventory.item(39)));
    assertTrue(inventory.isKnownEmpty(38));
    assertFalse(inventory(custom(774, 3, false, null), null).predictElytraEquip(774, MAIN_HAND, false, false));
    assertFalse(inventory(custom(769, 6, true, null), null).predictElytraEquip(769, MAIN_HAND, false, false));
    held.setComponents(held.components().without(EQUIPPABLE));
    assertFalse(inventory(held, null).predictElytraEquip(774, MAIN_HAND, false, false));
    var food = new ItemStack(ELYTRA, 1, 774);
    food.setComponents(food.components().with(MinecraftKey.withDefaultNamespace("consumable"), ItemComponentValue.EMPTY));
    assertFalse(inventory(food, null).predictElytraEquip(774, MAIN_HAND, false, false));
  }

  @Test
  void allowedEntitiesAreCheckedSince1_21_5UsingClientPlayerIds() {
    var denied = ItemComponentValue.fields(Map.of("ids", ItemComponentValue.list(List.of(ItemComponentValue.of(0)))));
    assertTrue(inventory(custom(769, 3, true, denied), null).predictElytraEquip(769, MAIN_HAND, false, false));
    // Protocols 778 and 779 share the 26.4 entity table.
    var versions = List.of("1.21.5", "1.21.6", "1.21.8", "1.21.10", "1.21.11",
      "26.1.2", "26.2", "26.3", "26.4", "26.4");
    for (int protocol : ItemRegistry.supportedProtocolVersions()) {
      if (protocol < 770) continue;
      var player = ItemComponentValue.of(playerId(versions.get(protocol - 770)));
      var allowed = ItemComponentValue.fields(Map.of("ids", ItemComponentValue.list(List.of(player))));
      assertTrue(inventory(custom(protocol, 3, true, allowed), null).predictElytraEquip(protocol, MAIN_HAND, false, false));
      assertFalse(inventory(custom(protocol, 3, true, denied), null).predictElytraEquip(protocol, MAIN_HAND, true, true));
    }
    var tag = ItemComponentValue.fields(Map.of("tag", ItemComponentValue.of("minecraft:cannot_be_pushed_onto_boats")));
    assertFalse(inventory(custom(772, 3, true, tag), null).predictElytraEquip(772, MAIN_HAND, false, false));
    assertTrue(inventory(custom(773, 3, true, tag), null).predictElytraEquip(773, MAIN_HAND, false, false));
  }

  private int playerId(String version) {
    var resource = Resources.resourceFromJarOrBuild("registry/entity_ids/" + version + ".json");
    for (var entry : new JsonParser().parse(resource.readAsString()).getAsJsonArray()) {
      var entity = entry.getAsJsonObject();
      if (entity.get("name").getAsString().equals("player")) return entity.get("id").getAsInt();
    }
    throw new AssertionError("Missing player entity for " + version);
  }

  @Test
  void stackedElytraEquipsOneAndReturnsArmorToStorage() {
    var held = stackedElytra();
    var armor = new ItemStack(CHESTPLATE, 1, 774);
    for (boolean creative : new boolean[]{false, true}) {
      var inventory = inventory(held, armor);
      assertTrue(inventory.predictElytraEquip(774, MAIN_HAND, creative, creative));
      assertTrue(ItemStack.matches(held.copyWithAmount(1), inventory.item(38)));
      assertTrue(ItemStack.matches(held.copyWithAmount(creative ? 3 : 2), inventory.item(0)));
      assertTrue(ItemStack.matches(armor, inventory.item(1)));
    }
  }

  @Test
  void stackedSwapMergesIntoOffhandBeforeStorageAndDropsOverflowWhenFull() {
    var worn = new ItemStack(MinecraftKey.withDefaultNamespace("stone"), 1, 774);
    worn.setComponents(custom(774, 3, true, null).components());
    var inventory = inventory(stackedElytra(), worn);
    inventory.update(774, 0, false, Map.of(37, worn, 45, worn), false, null).run();
    assertTrue(inventory.predictElytraEquip(774, MAIN_HAND, false, false));
    assertEquals(2, inventory.item(40).amount());
    assertEquals(1, inventory.item(1).amount());

    var full = inventory(stackedElytra(), new ItemStack(CHESTPLATE, 1, 774));
    var contents = full.contents();
    for (int i = 1; i < 36; i++) contents.put(i, worn.copyWithAmount(64));
    full.restoreContents(contents);
    assertTrue(full.predictElytraEquip(774, MAIN_HAND, false, false));
    assertEquals(2, full.item(0).amount());
    assertEquals(ELYTRA, full.item(38).type());
    assertTrue(full.contents().values().stream().noneMatch(item -> item != null && item.type().equals(CHESTPLATE)));
  }

  private ItemStack stackedElytra() {
    var held = new ItemStack(ELYTRA, 3, 774);
    held.setComponents(held.components().without(MinecraftKey.withDefaultNamespace("max_damage"))
      .with(MinecraftKey.withDefaultNamespace("max_stack_size"), ItemComponentValue.of(16)));
    return held;
  }

  @Test
  void offhandUseLeavesSelectedHotbarAloneAndRequiresKnownDestination() {
    var inventory = new PlayerInventory();
    var held = new ItemStack(ELYTRA, 1, 762);
    inventory.update(762, 0, false, Map.of(45, held), false, null).run();
    assertFalse(inventory.predictElytraEquip(762, OFF_HAND, false, false));
    var armor = new ItemStack(CHESTPLATE, 1, 762);
    inventory.update(762, 0, false, Map.of(6, armor), false, null).run();
    assertTrue(inventory.predictElytraEquip(762, OFF_HAND, false, false));
    assertTrue(ItemStack.matches(held, inventory.item(38)));
    assertTrue(ItemStack.matches(armor, inventory.item(40)));
    assertFalse(inventory.isKnown(0));
  }

  private ItemStack custom(int protocol, int slot, boolean swappable, ItemComponentValue allowed) {
    var fields = new HashMap<String, ItemComponentValue>();
    fields.put("slot", ItemComponentValue.of(slot));
    fields.put("swappable", ItemComponentValue.of(swappable));
    if (allowed != null) fields.put("allowed_entities", allowed);
    var held = new ItemStack(ELYTRA, 1, protocol);
    held.setComponents(held.components().with(EQUIPPABLE, ItemComponentValue.fields(fields)));
    return held;
  }

  private PlayerInventory inventory(ItemStack held, ItemStack armor) {
    var inventory = new PlayerInventory();
    var contents = new HashMap<Integer, ItemStack>();
    for (int i = 0; i < 46; i++) contents.put(i, null);
    contents.put(36, held);
    contents.put(6, armor);
    inventory.update(held.protocol(), 0, true, contents, true, null).run();
    return inventory;
  }
}

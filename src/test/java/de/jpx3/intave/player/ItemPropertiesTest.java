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

package de.jpx3.intave.player;

import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import org.bukkit.Location;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.CrossbowMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.FoodComponent;
import org.bukkit.inventory.meta.components.UseEffectsComponent;
import org.bukkit.inventory.meta.components.consumable.ConsumableComponent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ItemPropertiesTest {

  @BeforeAll
  static void setUpItemProperties() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    ItemProperties.setup();
  }

  @Test
  void crossbowOnlyStartsUsingWhileUnchargedWithAProjectile() {
    assertTrue(ItemProperties.crossbowCanStartUsing(false, true));
    assertFalse(ItemProperties.crossbowCanStartUsing(false, false));
    assertFalse(ItemProperties.crossbowCanStartUsing(true, true));
    assertFalse(ItemProperties.crossbowCanStartUsing(true, false));
  }

  @Test
  void readsTheChargedCrossbowStateFromItemMetadata() {
    assertTrue(ItemProperties.crossbowLoaded(crossbowWithChargedState(true)));
    assertFalse(ItemProperties.crossbowLoaded(crossbowWithChargedState(false)));
  }

  @Test
  void crossbowAcceptsHeldFireworksButOnlyArrowsFromInventory() {
    PlayerInventory inventory = new PlayerInventory();
    for (String name : new String[]{"arrow", "tipped_arrow", "spectral_arrow"}) {
      inventory.restoreContents(Map.of(15, new de.jpx3.intave.item.ItemStack(MinecraftKey.withDefaultNamespace(name), 1, 777)));
      assertTrue(inventory.hasProjectile(777, true));
      assertTrue(inventory.hasProjectile(777, false));
    }
    var rocket = new de.jpx3.intave.item.ItemStack(MinecraftKey.withDefaultNamespace("firework_rocket"), 1, 777);
    inventory.restoreContents(Map.of(2, rocket));
    inventory.selectHotbarSlot(1);
    assertFalse(inventory.hasProjectile(777, true));
    inventory.selectHotbarSlot(2);
    assertTrue(inventory.hasProjectile(777, true));
    assertFalse(inventory.hasProjectile(777, false));
    inventory.restoreContents(Map.of(40, rocket));
    assertTrue(inventory.hasProjectile(777, true));
    inventory.restoreContents(Map.of(0, new de.jpx3.intave.item.ItemStack(MinecraftKey.withDefaultNamespace("archer_pottery_sherd"), 1, 777)));
    assertFalse(inventory.hasProjectile(777, true));
  }

  @Test
  void sustainedUseMaterialsRespectTheirClientIntroduction() {
    assertAvailableSince("MILK_BUCKET", ProtocolVersions.VER_1_8);
    assertAvailableSince("SHIELD", ProtocolVersions.VER_1_9);
    assertAvailableSince("HONEY_BOTTLE", ProtocolVersions.VER_1_15);
    assertAvailableSince("SPYGLASS", ProtocolVersions.VER_1_17);
    assertAvailableSince("GOAT_HORN", ProtocolVersions.VER_1_19);
    assertAvailableSince("BRUSH", ProtocolVersions.VER_1_19_4);
    assertAvailableSince("OMINOUS_BOTTLE", ProtocolVersions.VER_1_21);
    assertAvailableSince("BUNDLE", ProtocolVersions.VER_1_21_2);
    assertAvailableSince("WOODEN_SPEAR", ProtocolVersions.VER_1_21_11);
  }

  @Test
  void instantUseItemsAreNotClassifiedAsSustainedUseItems() {
    assertFalse(ItemProperties.isDefaultUseItem(Material.SPLASH_POTION, ProtocolVersions.VER_26_3));
    assertFalse(ItemProperties.isDefaultUseItem(Material.LINGERING_POTION, ProtocolVersions.VER_26_3));
    assertFalse(ItemProperties.isDefaultUseItem(Material.ENDER_EYE, ProtocolVersions.VER_26_3));
  }

  @Test
  void foodClassificationIncludesFoodsAddedAfterTheLegacyList() {
    assertTrue(ItemProperties.isFood(Material.COOKED_BEEF));
    assertTrue(ItemProperties.isFood(Material.SWEET_BERRIES));
    assertFalse(ItemProperties.isFood(Material.STICK));
  }

  @Test
  void ordinarySteakWithPositiveUseDurationStillRequiresHunger() {
    ItemStack steak = componentItem(Material.COOKED_BEEF, false, 1.6F, false, 0.2F);
    User hungry = userWithFoodLevel(19);
    User full = userWithFoodLevel(20);
    assertFalse(ItemProperties.canItemBeUsed(full, steak));
    assertFalse(ItemProperties.foodConsumable(full, steak));
    assertTrue(ItemProperties.canItemBeUsed(hungry, steak));
    assertTrue(ItemProperties.foodConsumable(hungry, steak));
  }

  @Test
  void recognizesComponentConsumablesWithTheirUseEffectsProfile() {
    User hungry = userWithFoodLevel(10);
    User full = userWithFoodLevel(20);

    assertTrue(ItemProperties.canItemBeUsed(hungry, componentItem(true, 1.6F, false, 0.2F)));
    assertFalse(ItemProperties.canItemBeUsed(full, componentItem(true, 1.6F, false, 0.2F)));
    assertTrue(ItemProperties.canItemBeUsed(full, componentItem(false, 1.6F, false, 0.2F)));
    assertFalse(ItemProperties.canItemBeUsed(hungry, componentItem(false, 0.0F, false, 0.2F)));

    ItemProperties.ItemUseProfile sprintingProfile = ItemProperties.itemUseProfile(
      hungry, componentItem(false, 1.6F, true, 0.5F)
    );
    assertNotNull(sprintingProfile);
    assertTrue(sprintingProfile.canSprint());
    assertEquals(0.5F, sprintingProfile.speedMultiplier());
  }

  @Test
  void activeUseCapturesTheExact12111UseEffectsProfile() {
    User user = userWithFoodLevel(10);
    equipSprintingConsumable(user, 0.5F);

    assertTrue(user.meta().inventory().activateHandIfUsable(null));
    assertTrue(user.meta().inventory().activeItemAllowsSprinting());
    assertEquals(0.5F, user.meta().inventory().activeItemUseSpeedMultiplier());
  }

  @Test
  void unrestrictedItemUseDoesNotCreateSlowdownSpamPatterns() {
    User user = userWithFoodLevel(10);
    equipSprintingConsumable(user, 1.0F);
    assertTrue(user.meta().inventory().activateHandIfUsable(null));
    user.meta().inventory().tickComplete();
    user.meta().inventory().activateHandIfUsable(null);
    assertFalse(user.meta().inventory().repeatedItemUseRequestThisTick());
    user.meta().inventory().deactivateHand();
    user.meta().inventory().activateHandIfUsable(null);
    assertFalse(user.meta().inventory().suspiciousNoSlowdownPacketPatternThisTick());
    assertFalse(user.meta().inventory().activatedItemThisTick);
    assertFalse(user.meta().inventory().deactivatedItemThisTick);
  }

  @Test
  void suspiciousStewBecomesAlwaysEdibleIn117() {
    assertFalse(ItemProperties.alwaysEdible(Material.SUSPICIOUS_STEW, ProtocolVersions.VER_1_16_4));
    assertTrue(ItemProperties.alwaysEdible(Material.SUSPICIOUS_STEW, ProtocolVersions.VER_1_17));
    assertTrue(ItemProperties.alwaysEdible(Material.GOLDEN_APPLE, ProtocolVersions.VER_1_8));
    assertTrue(ItemProperties.alwaysEdible(Material.CHORUS_FRUIT, ProtocolVersions.VER_1_9));
  }

  @Test
  void legacySplashPotionIsNotASustainedUseItem() {
    assertTrue(ItemProperties.drinkablePotion(Material.POTION, 0));
    assertFalse(ItemProperties.drinkablePotion(Material.POTION, 0x4000));
    assertFalse(ItemProperties.drinkablePotion(Material.SPLASH_POTION, 0));
  }

  private static void equipSprintingConsumable(User user, float speedMultiplier) {
    var item = new de.jpx3.intave.item.ItemStack(MinecraftKey.withDefaultNamespace("stick"), 1, user.protocolVersion());
    item.setComponents(item.components()
      .with(MinecraftKey.withDefaultNamespace("consumable"), ItemComponentValue.fields(Map.of("consume_seconds", ItemComponentValue.of(1.6F))))
      .with(MinecraftKey.withDefaultNamespace("use_effects"), ItemComponentValue.fields(Map.of(
        "can_sprint", ItemComponentValue.of(true), "speed_multiplier", ItemComponentValue.of(speedMultiplier)))));
    user.meta().inventory().playerInventory().update(user.protocolVersion(), 0, false, Map.of(36, item), false, null).run();
    user.meta().inventory().setHeldItemSlot(0);
  }

  private static void assertAvailableSince(String materialName, int minimumProtocol) {
    Material material = Material.getMaterial(materialName);
    assertNotNull(material, materialName);
    assertFalse(ItemProperties.isDefaultUseItem(material, minimumProtocol - 1), materialName);
    assertTrue(ItemProperties.isDefaultUseItem(material, minimumProtocol), materialName);
  }

  private static ItemStack crossbowWithChargedState(boolean charged) {
    CrossbowMeta meta = (CrossbowMeta) Proxy.newProxyInstance(
      CrossbowMeta.class.getClassLoader(),
      new Class<?>[]{CrossbowMeta.class},
      (proxy, method, arguments) -> method.getName().equals("hasChargedProjectiles") && charged
    );
    return new ItemStack(org.bukkit.Material.CROSSBOW) {
      @Override
      public ItemMeta getItemMeta() {
        return meta;
      }
    };
  }

  private static ItemStack componentItem(
    boolean food, float consumeSeconds, boolean canSprint, float speedMultiplier
  ) {
    return componentItem(Material.STICK, food, consumeSeconds, canSprint, speedMultiplier);
  }

  private static ItemStack componentItem(
    Material material, boolean food, float consumeSeconds, boolean canSprint, float speedMultiplier
  ) {
    FoodComponent foodComponent = proxy(FoodComponent.class, values(
      "canAlwaysEat", false
    ));
    ConsumableComponent consumable = proxy(ConsumableComponent.class, values(
      "getConsumeSeconds", consumeSeconds
    ));
    UseEffectsComponent useEffects = proxy(UseEffectsComponent.class, values(
      "canSprint", canSprint,
      "getSpeedMultiplier", speedMultiplier
    ));
    ItemMeta meta = proxy(ItemMeta.class, values(
      "hasFood", food,
      "getFood", foodComponent,
      "hasConsumable", true,
      "getConsumable", consumable,
      "hasUseEffects", true,
      "getUseEffects", useEffects,
      "hasKineticWeapon", false
    ));
    return new ItemStack(org.bukkit.Material.valueOf(material.name())) {
      @Override
      public boolean hasItemMeta() {
        return true;
      }

      @Override
      public ItemMeta getItemMeta() {
        return meta;
      }
    };
  }

  private static User userWithFoodLevel(int foodLevel) {
    return UserFactory.createTestUserFor(
      FakePlayerFactory.createPlayer((methodName, arguments) -> {
        if (methodName.equals("getFoodLevel")) {
          return foodLevel;
        }
        if (methodName.equals("getLocation")) {
          return new Location(null, 0.0D, 0.0D, 0.0D);
        }
        return null;
      }),
      ProtocolVersions.VER_26_3
    );
  }

  private static Map<String, Object> values(Object... entries) {
    Map<String, Object> values = new HashMap<>();
    for (int index = 0; index < entries.length; index += 2) {
      values.put((String) entries[index], entries[index + 1]);
    }
    return values;
  }

  private static <T> T proxy(Class<T> type, Map<String, Object> values) {
    Object proxy = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
      (instance, method, arguments) -> values.get(method.getName()));
    return type.cast(proxy);
  }
}

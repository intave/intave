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

import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.item.ItemComponentPatch;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemRegistry;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.test.record.action.ItemUsePacketAction;
import de.jpx3.intave.packet.contract.immutable.UseItemPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityStatusWirePacket;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerAction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.InventoryMetadata;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import org.bukkit.Location;
import org.bukkit.block.BlockFace;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static de.jpx3.intave.packet.contract.PacketType.Client.USE_ITEM;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setOffhandItem;
import static org.junit.jupiter.api.Assertions.*;

final class PlayerHandTrackerItemUseTest {
  @BeforeAll
  static void setUpItems() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    ItemProperties.setup();
  }

  @Test
  void directElytraUseAllowsGlidingBeforeTheEquipmentUpdate() {
    // Delayed GameTest, 26.3. Use on frame 32, start gliding on 34, slot sync on 39.
    for (int protocol : ItemRegistry.supportedProtocolVersions()) {
      if (protocol < 107) continue;
      User user = user(protocol);
      var inventory = user.meta().inventory();
      var slots = inventory.playerInventory();
      slots.update(protocol, 0, false, Collections.singletonMap(6, null), false, null).run();
      setHotbarItem(user, 0, "elytra");
      var tracker = new PlayerHandTracker();
      var movement = new MovementDispatcher();
      tracker.receiveItemUseRequest(new TestCancellable(), user, PlayerHand.MAIN_HAND, true);
      movement.receiveEntityActionPacket(user, () -> PlayerAction.START_FALL_FLYING, null);
      assertFalse(user.meta().movement().gliding);

      tracker.receiveItemUseRequest(new TestCancellable(), user, PlayerHand.MAIN_HAND);
      movement.receiveEntityActionPacket(user, () -> PlayerAction.START_FALL_FLYING, null);
      // Earlier clients wait for metadata even after equipping the elytra locally.
      assertEquals(protocol >= ProtocolVersions.VER_1_15, user.meta().movement().gliding, "protocol " + protocol);
      assertTrue(inventory.hasUsableGlider(), "protocol " + protocol);
      assertTrue(slots.isKnownEmpty(PlayerHand.MAIN_HAND.equipmentSlot()));
      assertFalse(inventory.handActive());
    }
  }

  @Test
  void offhandElytraRespectsCooldownAndCreativeInventory() {
    User user = user(ProtocolVersions.VER_1_21_11);
    var inventory = user.meta().inventory();
    var slots = inventory.playerInventory();
    slots.update(user.protocolVersion(), 0, false, Collections.singletonMap(6, null), false, null).run();
    setOffhandItem(user, "elytra");
    var tracker = new PlayerHandTracker();
    var elytra = MinecraftKey.withDefaultNamespace("elytra");
    slots.setCooldown(elytra, 5);
    tracker.receiveItemUseRequest(new TestCancellable(), user, PlayerHand.OFF_HAND);
    assertFalse(inventory.hasUsableGlider());

    slots.setCooldown(elytra, 0);
    user.meta().abilities().setGameMode(GameMode.SPECTATOR);
    tracker.receiveItemUseRequest(new TestCancellable(), user, PlayerHand.OFF_HAND);
    assertFalse(inventory.hasUsableGlider());

    user.meta().abilities().setGameMode(GameMode.CREATIVE);
    tracker.receiveItemUseRequest(new TestCancellable(), user, PlayerHand.OFF_HAND);
    assertTrue(inventory.hasUsableGlider());
    assertTrue(slots.hasEquipped(PlayerHand.OFF_HAND.equipmentSlot(), elytra));
  }

  @Test
  void stackedElytraConsumptionUsesAcknowledgedAbilitiesIndependentlyOfGameMode() {
    User user = user(ProtocolVersions.VER_1_21_11);
    var abilities = user.meta().abilities();
    abilities.setGameMode(GameMode.SURVIVAL);
    var confirm = abilities.recordAbilities(true, false);
    var slots = user.meta().inventory().playerInventory();
    var held = new de.jpx3.intave.item.ItemStack(MinecraftKey.withDefaultNamespace("elytra"), 3, user.protocolVersion());
    held.setComponents(ItemComponentPatch.EMPTY.without(MinecraftKey.withDefaultNamespace("max_damage"))
      .with(MinecraftKey.withDefaultNamespace("max_stack_size"), ItemComponentValue.of(16)));
    var tracker = new PlayerHandTracker();
    for (boolean confirmed : new boolean[]{false, true}) {
      if (confirmed) confirm.run();
      slots.update(user.protocolVersion(), 0, false, Collections.singletonMap(6, null), false, null).run();
      slots.update(user.protocolVersion(), 0, false, Map.of(36, held), false, null).run();
      tracker.receiveItemUseRequest(new TestCancellable(), user, PlayerHand.MAIN_HAND);
      assertEquals(confirmed ? 3 : 2, slots.item(0).amount());
      assertEquals(1, slots.item(38).amount());
    }
  }

  @Test
  void legacySwordUsePacketActivatesTrackedHand() {
    User user = legacyUser();
    setHotbarItem(user, 0, "diamond_sword");
    user.meta().inventory().setHeldItemSlot(0);

    TestCancellable cancellable = new TestCancellable();
    new PlayerHandTracker().receiveItemUseRequest(
      cancellable, user, PlayerHand.MAIN_HAND
    );

    assertTrue(user.meta().inventory().handActive());
  }

  @Test
  void forcedLegacyReleaseBecomesUncertainAfterTheMovementTick() {
    User user = legacyUser();
    setHotbarItem(user, 0, "diamond_sword");
    user.meta().inventory().setHeldItemSlot(0);
    PlayerHandTracker tracker = new PlayerHandTracker();
    TestCancellable cancellable = new TestCancellable();

    tracker.receiveItemUseRequest(cancellable, user, PlayerHand.MAIN_HAND);
    user.meta().inventory().tickComplete();
    user.meta().inventory().releaseItemNextTick();

    assertTrue(user.meta().inventory().releaseItemNextTick);

    assertEquals(
      Material.DIAMOND_SWORD,
      user.meta().inventory().deferScheduledItemReleaseUntilTickEnd(true)
    );

    assertTrue(user.meta().inventory().handActive());
    assertFalse(user.meta().movement().legacyItemUseReleaseUncertain());

    user.meta().inventory().tickComplete();

    assertFalse(user.meta().inventory().releaseItemNextTick);
    assertFalse(user.meta().inventory().handActive());
    assertTrue(user.meta().movement().legacyItemUseReleaseUncertain());
  }

  @Test
  void bareFlyingPacketKeepsScheduledLegacyReleasePending() {
    User user = legacyUser();
    setHotbarItem(user, 0, "diamond_sword");
    user.meta().inventory().setHeldItemSlot(0);
    new PlayerHandTracker().receiveItemUseRequest(
      new TestCancellable(), user, PlayerHand.MAIN_HAND
    );
    user.meta().inventory().releaseItemNextTick();

    assertNull(
      user.meta().inventory().deferScheduledItemReleaseUntilTickEnd(false)
    );
    user.meta().inventory().tickComplete();

    assertTrue(user.meta().inventory().releaseItemNextTick);
    assertTrue(user.meta().inventory().handActive());

    assertEquals(
      Material.DIAMOND_SWORD,
      user.meta().inventory().deferScheduledItemReleaseUntilTickEnd(true)
    );
    user.meta().inventory().tickComplete();

    assertFalse(user.meta().inventory().releaseItemNextTick);
    assertFalse(user.meta().inventory().handActive());
  }

  @Test
  void legacySlotSwitchFollowedByUsePacketStartsTheNewItemUse() {
    User user = legacyUser();
    setHotbarItem(user, 0, "golden_apple");
    setHotbarItem(user, 1, "diamond_sword");
    user.meta().inventory().setHeldItemSlot(0);
    PlayerHandTracker tracker = new PlayerHandTracker();
    TestCancellable cancellable = new TestCancellable();

    tracker.receiveItemUseRequest(cancellable, user, PlayerHand.MAIN_HAND);
    user.meta().inventory().tickComplete();
    user.meta().inventory().receiveHeldItemSlot(1);

    tracker.receiveItemUseRequest(cancellable, user, PlayerHand.MAIN_HAND);

    assertFalse(user.meta().inventory().releaseItemNextTick);
    assertTrue(user.meta().inventory().handActive());
    assertEquals(Material.DIAMOND_SWORD, user.meta().inventory().activeItemType());
    assertEquals(0, user.meta().inventory().handActiveTicks);

    user.meta().inventory().updateSlotSwitch();
    user.meta().inventory().tickComplete();

    assertTrue(user.meta().inventory().handActive());
    assertFalse(user.meta().movement().legacyItemUseReleaseUncertain());
  }

  @Test
  void minecraft18SlotSwitchWhileWalkingDoesNotScheduleSyntheticReset() {
    User user = legacyUser();
    setHotbarItem(user, 0, "diamond_sword");
    setHotbarItem(user, 1, "iron_sword");
    user.meta().inventory().setHeldItemSlot(0);
    PlayerHandTracker tracker = new PlayerHandTracker();
    tracker.receiveItemUseRequest(
      new TestCancellable(), user, PlayerHand.MAIN_HAND
    );
    user.meta().inventory().tickComplete();

    user.meta().inventory().receiveHeldItemSlot(1);

    // Even a small W movement carries position. It must not turn the already
    // observed slot switch into a synthetic RELEASE_USE_ITEM/updateInventory.
    assertFalse(user.meta().inventory().handActive());
    assertFalse(user.meta().inventory().releaseItemNextTick);
    assertNull(user.meta().inventory().deferScheduledItemReleaseUntilTickEnd(true));
  }

  @Test
  void usePacketStartsAgainAfterForcedReleaseWasApplied() {
    User user = legacyUser();
    setHotbarItem(user, 0, "diamond_sword");
    user.meta().inventory().setHeldItemSlot(0);
    user.meta().movement().setLegacyItemUseForcedReleaseApplied(true);

    new PlayerHandTracker().receiveItemUseRequest(
      new TestCancellable(), user, PlayerHand.MAIN_HAND
    );

    assertTrue(user.meta().inventory().handActive());
    assertFalse(user.meta().movement().legacyItemUseForcedReleaseApplied());
  }

  @Test
  void minecraft19UsePacketOnlyActivatesTheRequestedHand() {
    User user = user(ProtocolVersions.VER_1_9);
    setHotbarItem(user, 0, "stone");
    setOffhandItem(user, "shield");
    user.meta().inventory().setHeldItemSlot(0);
    PlayerHandTracker tracker = new PlayerHandTracker();

    tracker.receiveItemUseRequest(
      new TestCancellable(), user, PlayerHand.MAIN_HAND
    );
    assertFalse(user.meta().inventory().handActive());

    tracker.receiveItemUseRequest(
      new TestCancellable(), user, PlayerHand.OFF_HAND
    );
    assertTrue(user.meta().inventory().handActive());
    assertEquals(PlayerHand.OFF_HAND, user.meta().inventory().activeHand());
    assertEquals(Material.SHIELD, user.meta().inventory().activeItemType());
  }

  @Test
  void translatedOffhandShieldUsesTheClientSlotOnALegacyBackend() {
    MinecraftVersion previous = MinecraftVersion.current();
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    try {
      User user = user(ProtocolVersions.VER_1_21_4);
      InventoryMetadata inventory = user.meta().inventory();
      var shieldKey = MinecraftKey.withDefaultNamespace("shield");
      var shield = new de.jpx3.intave.item.ItemStack(shieldKey, 1, user.protocolVersion());
      var items = inventory.playerInventory();
      items.update(user.protocolVersion(), 0, false, Collections.singletonMap(45, shield), false, null).run();
      items.setCooldown(shieldKey, 2);
      PlayerHandTracker tracker = new PlayerHandTracker();
      tracker.receiveItemUseRequest(new TestCancellable(), user, PlayerHand.OFF_HAND);
      assertFalse(inventory.handActive());
      items.tickCooldowns();
      items.tickCooldowns();
      tracker.receiveItemUseRequest(new TestCancellable(), user, PlayerHand.OFF_HAND);
      assertTrue(inventory.handActive());
      assertEquals(PlayerHand.OFF_HAND, inventory.activeHand());
      assertTrue(inventory.applyClientActiveItemReplacement(inventory.activeItemUseSequence(), Material.AIR, shieldKey));
      assertTrue(inventory.handActive());
      assertTrue(inventory.applyClientItemUseFlags(inventory.activeItemUseSequence(), false));
      assertFalse(inventory.handActive());
      tracker.receiveItemUseRequest(new TestCancellable(), user, PlayerHand.OFF_HAND);
      assertTrue(inventory.applyClientActiveItemReplacement(inventory.activeItemUseSequence(), Material.AIR, MinecraftKey.withDefaultNamespace("brush")));
      assertFalse(inventory.handActive());
    } finally {
      MinecraftVersion.setCurrent(previous);
    }
  }

  @Test
  void goatHornClickBeforeTheServerCooldownArrivesDoesNotStartAUse() {
    User user = user(ProtocolVersions.VER_26_2);
    InventoryMetadata inventory = user.meta().inventory();
    setHotbarItem(user, 0, "goat_horn");
    inventory.setHeldItemSlot(0);
    PlayerHandTracker tracker = new PlayerHandTracker();

    tracker.receiveItemUseRequest(new TestCancellable(), user, PlayerHand.MAIN_HAND);
    assertTrue(inventory.handActive());
    inventory.releaseActiveItem();
    inventory.tickComplete();
    assertFalse(inventory.handActive());

    for (int tick = 1; tick < 140; tick++) {
      tracker.receiveItemUseRequest(new TestCancellable(), user, PlayerHand.MAIN_HAND);
      assertFalse(inventory.handActive(), "tick " + tick);
      inventory.tickComplete();
    }
    tracker.receiveItemUseRequest(new TestCancellable(), user, PlayerHand.MAIN_HAND);
    assertTrue(inventory.handActive());
  }

  @Test
  void goatHornCooldownUsesInlineInstrumentDurationAndGroup() {
    var instrument = MinecraftKey.withDefaultNamespace("instrument");
    var group = new MinecraftKey("test", "horns");
    for (int protocol : new int[]{767, 768, 770, 774, 775, 777}) {
      User user = user(protocol);
      var inventory = user.meta().inventory();
      var horn = new de.jpx3.intave.item.ItemStack(MinecraftKey.withDefaultNamespace("goat_horn"), 1, protocol);
      var duration = protocol < 768 ? ItemComponentValue.of(23) : ItemComponentValue.of(1.19F);
      var holder = ItemComponentValue.fields(Map.of("value", ItemComponentValue.fields(Map.of("use_duration", duration))));
      var component = protocol >= 770 && protocol < 775 ? ItemComponentValue.fields(Map.of("holder", holder)) : holder;
      var patch = ItemComponentPatch.EMPTY.with(instrument, component);
      if (protocol >= 768) {
        patch = patch.with(MinecraftKey.withDefaultNamespace("use_cooldown"),
          ItemComponentValue.fields(Map.of("cooldown_group", ItemComponentValue.of(group.fullKey()))));
      }
      horn.setComponents(patch);
      var items = inventory.playerInventory();
      items.update(protocol, 0, false, Map.of(45, horn), false, null).run();
      assertTrue(inventory.activateHandIfUsable(PlayerHand.OFF_HAND));
      inventory.releaseActiveItem();
      assertEquals(23, horn.goatHornCooldownTicks());
      if (protocol >= 768) assertEquals(Map.of(group, 23), items.cooldownSnapshot());
      assertFalse(inventory.activateHandIfUsable(PlayerHand.OFF_HAND));
      for (int tick = 0; tick < 23; tick++) inventory.tickComplete();
      assertTrue(inventory.activateHandIfUsable(PlayerHand.OFF_HAND));
    }
  }

  @Test
  void onlyOlderHornsFallBackToTheInstrumentTagAfterComponentRemoval() {
    for (int protocol : new int[]{769, 770, 776}) {
      var inventory = user(protocol).meta().inventory();
      var horn = new de.jpx3.intave.item.ItemStack(MinecraftKey.withDefaultNamespace("goat_horn"), 1, protocol);
      horn.setComponents(ItemComponentPatch.EMPTY.without(MinecraftKey.withDefaultNamespace("instrument")));
      inventory.playerInventory().update(protocol, 0, false, Map.of(45, horn), false, null).run();
      assertEquals(protocol < 770, inventory.activateHandIfUsable(PlayerHand.OFF_HAND));
      assertEquals(protocol >= 770, inventory.playerInventory().cooldownSnapshot().isEmpty());
    }
  }

  @Test
  void registryInstrumentsUseVanillaDurationUntilTheServerOverridesIt() {
    var instrument = MinecraftKey.withDefaultNamespace("instrument");
    var reference = ItemComponentValue.fields(Map.of("id", ItemComponentValue.of(3)));
    var key = ItemComponentValue.fields(Map.of("key", ItemComponentValue.of("minecraft:ponder_goat_horn")));
    var holder = ItemComponentValue.fields(Map.of("holder", reference));
    for (var component : List.of(key, holder, reference)) {
      int protocol = component == reference ? ProtocolVersions.VER_26_2 : ProtocolVersions.VER_1_21_11;
      var inventory = user(protocol).meta().inventory();
      var horn = new de.jpx3.intave.item.ItemStack(MinecraftKey.withDefaultNamespace("goat_horn"), 1, protocol);
      horn.setComponents(ItemComponentPatch.EMPTY.with(instrument, component));
      var items = inventory.playerInventory();
      items.update(protocol, 0, false, Map.of(45, horn), false, null).run();
      assertTrue(inventory.activateHandIfUsable(PlayerHand.OFF_HAND));
      inventory.releaseActiveItem();
      assertEquals(Map.of(horn.type(), 140), items.cooldownSnapshot());
      items.setCooldown(horn.type(), 1);
      inventory.tickComplete();
      assertTrue(inventory.activateHandIfUsable(PlayerHand.OFF_HAND));
    }
  }

  @Test
  void knownEmptyOffhandAndRemovedBlockingComponentOverrideBukkitShield() {
    User user = user(ProtocolVersions.VER_26_2);
    InventoryMetadata inventory = user.meta().inventory();
    user.player().getInventory().setItemInOffHand(new ItemStack(org.bukkit.Material.SHIELD));
    var items = inventory.playerInventory();
    items.update(user.protocolVersion(), 0, false, Collections.singletonMap(45, null), false, null).run();
    assertFalse(inventory.activateHandIfUsable(PlayerHand.OFF_HAND));
    var shield = new de.jpx3.intave.item.ItemStack(MinecraftKey.withDefaultNamespace("shield"), 1, user.protocolVersion());
    shield.setComponents(ItemComponentPatch.EMPTY.without(MinecraftKey.withDefaultNamespace("blocks_attacks")));
    items.update(user.protocolVersion(), 0, false, Collections.singletonMap(45, shield), false, null).run();
    assertFalse(inventory.activateHandIfUsable(PlayerHand.OFF_HAND));
  }

  @Test
  void offhandCustomConsumableUsesClientDurationAndMovementEffects() {
    User user = user(ProtocolVersions.VER_26_2);
    InventoryMetadata inventory = user.meta().inventory();
    var stack = new de.jpx3.intave.item.ItemStack(MinecraftKey.withDefaultNamespace("stick"), 1, user.protocolVersion());
    var consumable = MinecraftKey.withDefaultNamespace("consumable");
    var effects = ItemComponentPatch.EMPTY.with(MinecraftKey.withDefaultNamespace("use_effects"), ItemComponentValue.fields(Map.of(
      "can_sprint", ItemComponentValue.of(true), "speed_multiplier", ItemComponentValue.of(0.65F))));
    for (float seconds : new float[]{0.025F, 1.0F}) {
      stack.setComponents(effects.with(consumable, ItemComponentValue.fields(Map.of("consume_seconds", ItemComponentValue.of(seconds)))));
      inventory.playerInventory().update(user.protocolVersion(), 0, false, Map.of(45, stack), false, null).run();
      assertEquals(seconds == 1.0F, inventory.activateHandIfUsable(PlayerHand.OFF_HAND));
    }
    assertTrue(inventory.activeItemAllowsSprinting());
    assertEquals(0.65F, inventory.activeItemUseSpeedMultiplier());
  }

  @Test
  void minecraft19SecondUsePacketCannotReplaceTheActiveHand() {
    User user = user(ProtocolVersions.VER_1_9);
    setHotbarItem(user, 0, "bow");
    setHotbarItem(user, 1, "arrow");
    setOffhandItem(user, "shield");
    user.meta().inventory().setHeldItemSlot(0);
    PlayerHandTracker tracker = new PlayerHandTracker();

    tracker.receiveItemUseRequest(
      new TestCancellable(), user, PlayerHand.OFF_HAND
    );
    tracker.receiveItemUseRequest(
      new TestCancellable(), user, PlayerHand.MAIN_HAND
    );

    assertEquals(PlayerHand.OFF_HAND, user.meta().inventory().activeHand());
    assertEquals(Material.SHIELD, user.meta().inventory().activeItemType());
  }

  @Test
  void repeatedUsableItemRequestPreservesPendingSlotSwitchGuard() {
    User user = user(ProtocolVersions.VER_26_1_1);
    setHotbarItem(user, 0, "golden_apple");
    user.meta().inventory().setHeldItemSlot(0);
    PlayerHandTracker tracker = new PlayerHandTracker();
    TestCancellable cancellable = new TestCancellable();

    tracker.receiveItemUseRequest(
      cancellable, user, PlayerHand.MAIN_HAND
    );
    assertFalse(user.meta().inventory().repeatedItemUseRequestThisTick());

    tracker.receiveItemUseRequest(
      cancellable, user, PlayerHand.MAIN_HAND
    );
    assertFalse(user.meta().inventory().repeatedItemUseRequestThisTick());

    user.meta().inventory().tickComplete();
    user.meta().movement().setLegacyItemUseSlotSwitchPending(true);
    tracker.receiveItemUseRequest(
      cancellable, user, PlayerHand.MAIN_HAND
    );
    assertTrue(user.meta().inventory().repeatedItemUseRequestThisTick());
    assertTrue(user.meta().movement().legacyItemUseSlotSwitchPending());

    user.meta().inventory().clearItemUseTickTransitions();
    assertFalse(user.meta().inventory().repeatedItemUseRequestThisTick());
  }

  @Test
  void heldItemBurstReturningToOriginalPreservesItemUseForPhysics() {
    User user = user(ProtocolVersions.VER_26_1_1);
    setHotbarItem(user, 0, "golden_apple");
    setHotbarItem(user, 1, "diamond_sword");
    setHotbarItem(user, 2, "iron_sword");
    user.meta().inventory().setHeldItemSlot(0);
    PlayerHandTracker tracker = new PlayerHandTracker();

    tracker.receiveItemUseRequest(
      new TestCancellable(), user, PlayerHand.MAIN_HAND
    );
    user.meta().inventory().tickComplete();

    user.meta().inventory().receiveHeldItemSlot(1);
    user.meta().inventory().receiveHeldItemSlot(2);
    user.meta().inventory().receiveHeldItemSlot(0);

    assertTrue(user.meta().inventory().handActive());
    assertEquals(Material.GOLDEN_APPLE, user.meta().inventory().activeItemType());
    assertEquals(1, user.meta().inventory().handActiveTicks);
    assertTrue(user.meta().movement().legacyItemUseSlotSwitchPending());
  }

  @Test
  void modernInvalidHandDoesNotStartGuessedItemUse() {
    User user = user(ProtocolVersions.VER_26_1_1);
    setHotbarItem(user, 0, "golden_apple");
    user.meta().inventory().setHeldItemSlot(0);

    new PlayerHandTracker().receiveItemUseRequest(
      new TestCancellable(), user, null
    );

    assertFalse(user.meta().inventory().handActive());
  }

  @Test
  void plainSwordOnMinecraft19CannotStartMainHandUse() {
    MinecraftVersion serverVersion = MinecraftVersion.current();
    try {
      MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
      User user = user(ProtocolVersions.VER_1_9);
      setHotbarItem(user, 0, "diamond_sword");
      user.meta().inventory().setHeldItemSlot(0);

      new PlayerHandTracker().receiveItemUseRequest(
        new TestCancellable(), user, PlayerHand.MAIN_HAND
      );

      assertFalse(user.meta().inventory().handActive());
    } finally {
      MinecraftVersion.setCurrent(serverVersion);
    }
  }

  @Test
  void mainHandSwordUsesTheComponentsDeliveredToTheClient() {
    User user = user(ProtocolVersions.VER_1_21_4);
    InventoryMetadata inventory = user.meta().inventory();
    user.player().getInventory().setItem(0, new ItemStack(org.bukkit.Material.GOLDEN_APPLE));
    var sword = new de.jpx3.intave.item.ItemStack(MinecraftKey.withDefaultNamespace("diamond_sword"), 1, user.protocolVersion());
    var contents = inventory.playerInventory();
    assertFalse(inventory.activateHandIfUsable(PlayerHand.MAIN_HAND));
    contents.update(user.protocolVersion(), 0, false, Map.of(36, sword), false, null).run();
    assertFalse(inventory.activateHandIfUsable(PlayerHand.MAIN_HAND));

    sword.setComponents(sword.components().with(MinecraftKey.withDefaultNamespace("consumable"),
      ItemComponentValue.fields(Map.of("consume_seconds", ItemComponentValue.of(3600F)))));
    contents.update(user.protocolVersion(), 0, false, Map.of(36, sword), false, null).run();
    assertTrue(inventory.activateHandIfUsable(PlayerHand.MAIN_HAND));
    assertEquals(Material.DIAMOND_SWORD, inventory.activeItemType());
    assertEquals(0.2F, inventory.activeItemUseSpeedMultiplier());
  }

  @Test
  void minecraft19SlotSwitchStopsMainHandUseBeforeMovement() {
    User user = user(ProtocolVersions.VER_1_9);
    setHotbarItem(user, 0, "bow");
    setHotbarItem(user, 1, "shield");
    setHotbarItem(user, 2, "arrow");
    user.meta().inventory().setHeldItemSlot(0);
    PlayerHandTracker tracker = new PlayerHandTracker();
    tracker.receiveItemUseRequest(
      new TestCancellable(), user, PlayerHand.MAIN_HAND
    );

    user.meta().inventory().receiveHeldItemSlot(1);

    assertFalse(user.meta().inventory().handActive());
    assertFalse(user.meta().inventory().releaseItemNextTick);
  }

  @Test
  void minecraft19SlotSwitchDoesNotStopOffhandUse() {
    User user = user(ProtocolVersions.VER_1_9);
    setHotbarItem(user, 0, "bow");
    setHotbarItem(user, 1, "bow");
    setHotbarItem(user, 2, "arrow");
    setOffhandItem(user, "shield");
    user.meta().inventory().setHeldItemSlot(0);
    PlayerHandTracker tracker = new PlayerHandTracker();
    tracker.receiveItemUseRequest(
      new TestCancellable(), user, PlayerHand.OFF_HAND
    );

    user.meta().inventory().receiveHeldItemSlot(1);
    user.meta().inventory().updateSlotSwitch();

    assertTrue(user.meta().inventory().handActive());
    assertEquals(PlayerHand.OFF_HAND, user.meta().inventory().activeHand());
  }

  @Test
  void sameTypeSlotSwitchPreservesModernUseUntilClientReceivesTheStop() {
    for (int protocol : new int[] {
      ProtocolVersions.VER_1_13, ProtocolVersions.VER_1_14,
      ProtocolVersions.VER_1_20_5, ProtocolVersions.VER_26_3
    }) {
      User user = user(protocol);
      setHotbarItem(user, 0, "shield");
      setHotbarItem(user, 1, "shield");
      InventoryMetadata inventory = user.meta().inventory();
      inventory.setHeldItemSlot(0);
      inventory.activateHand(PlayerHand.MAIN_HAND);
      long sequence = inventory.activeItemUseSequence();
      inventory.applyClientItemUseFlags(sequence, true);
      inventory.tickComplete();

      inventory.receiveHeldItemSlot(1);
      inventory.updateSlotSwitch();
      for (int tick = 0; tick < 4; tick++) {
        inventory.tickComplete();
        assertEquals(protocol >= ProtocolVersions.VER_1_14, inventory.handActive(),
          "protocol " + protocol + ", tick " + tick);
      }
      if (protocol >= ProtocolVersions.VER_1_14) {
        assertEquals(sequence, inventory.activeItemUseSequence());
        assertEquals(5, inventory.handActiveTicks);
        assertFalse(inventory.itemUseInterruptedBySlotSwitchThisTick());
        assertEquals(37, inventory.activeClientInventorySlot(0));
        inventory.applyClientItemUseFlags(sequence, false);
        assertFalse(inventory.handActive());
      }
    }
  }

  @Test
  void modernSlotSwitchStillStopsUseForDifferentOrEmptyStacks() {
    for (ItemStack replacement : new ItemStack[] {
      new ItemStack(org.bukkit.Material.STONE), null, new ItemStack(org.bukkit.Material.SHIELD, 0)
    }) {
      User user = user(ProtocolVersions.VER_1_20_5);
      setHotbarItem(user, 0, "shield");
      InventoryMetadata inventory = user.meta().inventory();
      inventory.setHeldItemSlot(0);
      inventory.activateHand(PlayerHand.MAIN_HAND);

      setHotbarItem(user, 1, replacement == null || replacement.getAmount() == 0 ? null : "stone");
      inventory.receiveHeldItemSlot(1);

      assertFalse(inventory.handActive());
    }
  }

  @Test
  void minecraft19ClientboundReplacementStopsUseEvenForTheSameItemType() {
    User user = user(ProtocolVersions.VER_1_9);
    setHotbarItem(user, 0, "bow");
    setHotbarItem(user, 1, "arrow");
    user.meta().inventory().setHeldItemSlot(0);
    user.meta().inventory().activateHand(PlayerHand.MAIN_HAND);
    long useSequence = user.meta().inventory().activeItemUseSequence();

    assertEquals(36, user.meta().inventory().activeClientInventorySlot(0));
    user.meta().inventory().applyClientActiveItemReplacement(
      useSequence, Material.BOW
    );

    assertFalse(user.meta().inventory().handActive());
  }

  @Test
  void minecraft18ClientboundReplacementStopsUseEvenForTheSameItemType() {
    User user = legacyUser();
    setHotbarItem(user, 0, "wooden_sword");
    user.meta().inventory().setHeldItemSlot(0);
    user.meta().inventory().activateHand(PlayerHand.MAIN_HAND);
    long useSequence = user.meta().inventory().activeItemUseSequence();

    assertEquals(36, user.meta().inventory().activeClientInventorySlot(0));
    assertTrue(user.meta().inventory().applyClientActiveItemReplacement(
      useSequence, Material.WOODEN_SWORD
    ));

    assertFalse(user.meta().inventory().handActive());
  }

  @Test
  void minecraft114ClientboundReplacementKeepsUseForTheSameItemType() {
    User user = user(ProtocolVersions.VER_1_14);
    setHotbarItem(user, 0, "bow");
    setHotbarItem(user, 1, "arrow");
    user.meta().inventory().setHeldItemSlot(0);
    user.meta().inventory().activateHand(PlayerHand.MAIN_HAND);
    long useSequence = user.meta().inventory().activeItemUseSequence();

    user.meta().inventory().applyClientActiveItemReplacement(
      useSequence, Material.BOW
    );

    assertTrue(user.meta().inventory().handActive());
  }

  @Test
  void minecraft114ClientboundReplacementStopsUseForAnotherItemType() {
    User user = user(ProtocolVersions.VER_1_14);
    setOffhandItem(user, "shield");
    user.meta().inventory().activateHand(PlayerHand.OFF_HAND);
    long useSequence = user.meta().inventory().activeItemUseSequence();

    assertEquals(45, user.meta().inventory().activeClientInventorySlot(0));
    assertEquals(40, user.meta().inventory().activeClientInventorySlot(-2));
    user.meta().inventory().applyClientActiveItemReplacement(
      useSequence, Material.STONE
    );

    assertFalse(user.meta().inventory().handActive());
  }

  @Test
  void staleClientboundReplacementCannotStopANewerUse() {
    User user = user(ProtocolVersions.VER_1_14);
    setHotbarItem(user, 0, "bow");
    setHotbarItem(user, 1, "arrow");
    user.meta().inventory().setHeldItemSlot(0);
    user.meta().inventory().activateHand(PlayerHand.MAIN_HAND);
    long oldUseSequence = user.meta().inventory().activeItemUseSequence();
    user.meta().inventory().deactivateHand();
    user.meta().inventory().activateHand(PlayerHand.MAIN_HAND);

    user.meta().inventory().applyClientActiveItemReplacement(
      oldUseSequence, Material.STONE
    );

    assertTrue(user.meta().inventory().handActive());
  }

  @Test
  void modernInactiveMetadataOnlyEndsAConfirmedUse() {
    User user = user(ProtocolVersions.VER_1_14);
    setHotbarItem(user, 0, "bow");
    setHotbarItem(user, 1, "arrow");
    user.meta().inventory().setHeldItemSlot(0);
    user.meta().inventory().activateHand(PlayerHand.MAIN_HAND);
    long useSequence = user.meta().inventory().activeItemUseSequence();

    user.meta().inventory().applyClientItemUseFlags(useSequence, false);
    assertTrue(user.meta().inventory().handActive());

    user.meta().inventory().applyClientItemUseFlags(useSequence, true);
    user.meta().inventory().applyClientItemUseFlags(useSequence, false);
    assertFalse(user.meta().inventory().handActive());
  }

  @Test
  void inactiveMetadataEndsAUseTheServerRefused() {
    User user = user(ProtocolVersions.VER_1_21_11);
    InventoryMetadata inventory = user.meta().inventory();
    setHotbarItem(user, 0, "goat_horn");
    inventory.setHeldItemSlot(0);
    PlayerHandTracker tracker = new PlayerHandTracker();
    tracker.receiveItemUseRequest(new TestCancellable(), user, PlayerHand.MAIN_HAND);
    long use = inventory.activeItemUseSequence();
    ItemStack horn = new ItemStack(org.bukkit.Material.GOAT_HORN);

    PlayerInteractEvent offhand = new PlayerInteractEvent(user.player(), Action.RIGHT_CLICK_AIR, horn, null, BlockFace.SELF, EquipmentSlot.OFF_HAND);
    offhand.setUseItemInHand(Event.Result.DENY);
    tracker.receiveRefusedItemUse(offhand);
    assertFalse(inventory.applyClientItemUseFlags(use, false));
    assertTrue(inventory.handActive());

    PlayerInteractEvent refused = new PlayerInteractEvent(user.player(), Action.RIGHT_CLICK_AIR, horn, null, BlockFace.SELF, EquipmentSlot.HAND);
    refused.setCancelled(true);
    tracker.receiveRefusedItemUse(refused);
    assertTrue(inventory.applyClientItemUseFlags(use, false));
    assertFalse(inventory.handActive());
  }

  @Test
  void consecutiveGoldenApplesKeepTheSecondUseAcrossCompletionFeedback() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      MinecraftVersion.setCurrent(new MinecraftVersion("1.21.11"));
      feedback.linker.linkSubscriptionsIn(new PlayerHandTracker());
      var recorder = Modules.physicsTestRecorder();
      feedback.linker.linkSubscriptionsIn(recorder);
      User user = user(ProtocolVersions.VER_1_21_11);
      recorder.setRecordingStatus(user, true);
      var recording = recorder.recordingSessionOf(user);
      var inventory = user.meta().inventory();
      setHotbarItem(user, 7, "golden_apple");
      inventory.setHeldItemSlot(7);
      UseItemPacket use = WirePackets.createPlayPacket(USE_ITEM, user.protocolVersion());
      PacketEventBus.dispatch(new PacketReceiveEvent(user, use));
      var status = new EntityStatusWirePacket(user.entityId(), (byte) 9);
      for (boolean acknowledgeFirst : new boolean[]{true, false}) {
        long firstUse = inventory.activeItemUseSequence();
        for (int tick = 0; tick < 32; tick++) inventory.tickComplete();
        inventory.clearItemUseTickTransitions();

        var sent = PacketEventBus.dispatch(new PacketSendEvent(user, status));
        assertEquals(2, sent.size());
        var acknowledgement = NativeFeedbackTestSupport.acknowledgement(user, sent.getLast());
        assertTrue(inventory.handActive());
        if (acknowledgeFirst) {
          PacketEventBus.dispatch(acknowledgement);
          assertFalse(inventory.handActive());
        }

        PacketEventBus.dispatch(new PacketReceiveEvent(user, use));
        assertNotEquals(firstUse, inventory.activeItemUseSequence());
        assertFalse(inventory.repeatedItemUseRequestThisTick());
        assertFalse(inventory.suspiciousNoSlowdownPacketPatternThisTick());
        if (!acknowledgeFirst) PacketEventBus.dispatch(acknowledgement);
        assertFalse(inventory.applyClientItemUseFlags(firstUse, false));
        assertFalse(inventory.applyClientActiveItemReplacement(firstUse, Material.GOLDEN_APPLE));
        assertTrue(inventory.applyClientActiveItemReplacement(inventory.activeItemUseSequence(), Material.GOLDEN_APPLE));
        assertTrue(inventory.handActive());
        assertEquals(0.2F, inventory.activeItemUseSpeedMultiplier());
      }
      var start = ItemUsePacketAction.useItem(PlayerHand.MAIN_HAND, 0);
      var finish = ItemUsePacketAction.completeItemUse(0);
      assertEquals(List.of(start, finish, start, finish, start), recording.actions());
    }
  }

  @Test
  void onlyBrushStartsContinuousUseFromUseOnBlock() {
    User user = user(ProtocolVersions.VER_1_19_4);
    setHotbarItem(user, 0, "bow");
    setHotbarItem(user, 1, "arrow");
    user.meta().inventory().setHeldItemSlot(0);
    PlayerHandTracker tracker = new PlayerHandTracker();

    tracker.receiveItemUseRequest(
      new TestCancellable(), user, PlayerHand.MAIN_HAND, true
    );
    assertFalse(user.meta().inventory().handActive());

    setHotbarItem(user, 0, "brush");
    tracker.receiveItemUseRequest(
      new TestCancellable(), user, PlayerHand.MAIN_HAND, true
    );
    assertTrue(user.meta().inventory().handActive());
    assertEquals(Material.BRUSH, user.meta().inventory().activeItemType());
  }

  private static User legacyUser() {
    return user(ProtocolVersions.VER_1_8);
  }

  private static User user(int protocolVersion) {
    User user = UserFactory.createTestUserFor(
      FakePlayerFactory.createPlayer((methodName, arguments) ->
        methodName.equals("getLocation")
          ? new Location(null, 0.0D, 64.0D, 0.0D)
          : null
      ),
      protocolVersion
    );
    UserRepository.manuallyRegisterUser(user.player(), user);
    return user;
  }

  private static final class TestCancellable implements Cancellable {
    private boolean cancelled;

    @Override
    public boolean isCancelled() {
      return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
      cancelled = cancel;
    }
  }
}

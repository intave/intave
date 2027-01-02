/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.module.tracker.player;


import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.ClientMath;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.AbilityMetadata;
import de.jpx3.intave.user.meta.InventoryMetadata;
import de.jpx3.intave.user.meta.PunishmentMetadata;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import org.bukkit.Material;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import static de.jpx3.intave.packet.ListenerPriority.*;
import static de.jpx3.intave.packet.ListenerStage.AFTER;

public class PlayerHandTracker extends Module {
  private static final Correction PREVENT_BLOCKING = Correction.builderFor(Killaura.class)
    .withType(CorrectionType.ITEM_USE_PREVENTION)
    .withReason("blocking")
    .build();

  private static final MinecraftKey AIR = MinecraftKey.withDefaultNamespace("air");
  private static final byte ITEM_USE_FINISHED = 9;
//  @BukkitEventSubscription
//  public void itemConsume(FoodLevelChangeEvent event) {
//    if (!(event.getEntity() instanceof Player)) {
//      return;
//    }
//    Player player = (Player) event.getEntity();
//    User user = UserRepository.userOf(player);
//    InventoryMetadata inventoryData = user.meta().inventory();
//    if (event.getFoodLevel() >= 20 && inventoryData.foodItem() && inventoryData.handActive()) {
//      inventoryData.deactivateHand();
//    }
//  }

  @BukkitEventSubscription(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void entityFoodChange(FoodLevelChangeEvent event) {
    HumanEntity entity = event.getEntity();
    if (!(entity instanceof Player)) {
      return;
    }

    Player player = (Player) entity;
    User user = UserRepository.userOf(player);
    InventoryMetadata inventoryData = user.meta().inventory();
    int foodLevel = event.getFoodLevel();

    if (!user.meta().protocol().combatUpdate() && foodLevel >= 20 && inventoryData.handActive()
      && inventoryData.foodItem() && !inventoryData.activeFoodConsumable()) {
      inventoryData.deactivateHand();
    }
  }

  @BukkitEventSubscription(priority = EventPriority.MONITOR)
  public void receiveRefusedItemUse(PlayerInteractEvent event) {
    Action action = event.getAction();
    if (event.useItemInHand() != Event.Result.DENY
      || action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
      return;
    }
    PlayerHand hand = MinecraftVersions.VER1_9_0.atOrAbove()
      && event.getHand() == EquipmentSlot.OFF_HAND ? PlayerHand.OFF_HAND : PlayerHand.MAIN_HAND;
    UserRepository.userOf(event.getPlayer()).meta().inventory().markServerItemUseRefused(hand);
  }

  @BukkitEventSubscription(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void receiveItemConsume(PlayerItemConsumeEvent event) {
    Player player = event.getPlayer();
    User user = UserRepository.userOf(player);
    if (!user.meta().protocol().combatUpdate()) {
      user.meta().inventory().deactivateHand();
    }
  }

  @OnSend(stage = AFTER, priority = LAST)
  public void sentItemUseCompletion(User user, EntityStatusPacket packet, PacketSendEvent event) {
    Byte status = packet.status();
    if (event.isCancelled() || status == null || status != ITEM_USE_FINISHED || packet.entityId() != user.entityId()
      || !user.meta().protocol().combatUpdate()) return;

    InventoryMetadata inventory = user.meta().inventory();
    long sequence = inventory.markServerItemUseCompleted();
    if (sequence >= 0) {
      Modules.feedback().synchronize(user, event, () -> finishItemUse(user, sequence));
    }
  }

  private void finishItemUse(User user, long sequence) {
    InventoryMetadata inventory = user.meta().inventory();
    if (sequence < 0 || sequence != inventory.activeItemUseSequence()) {
      return;
    }
    ItemStack stack = inventory.playerInventory().equipped(inventory.activeHand().equipmentSlot());
    boolean ateFood = inventory.foodItem() && inventory.matchesActiveItem(stack);
    if (!inventory.applyClientItemUseFlags(sequence, false)) {
      return;
    }
    if (ateFood) {
      // Status 9 feeds the client before it retries held use. The next health packet
      // replaces this prediction, even when a plugin changes the consume event.
      AbilityMetadata abilities = user.meta().abilities();
      int nutrition = ItemProperties.clientFoodNutrition(stack);
      abilities.foodLevel = ClientMath.clamp_int(abilities.foodLevel + nutrition, 0, 20);
    }
    Modules.physicsTestRecorder().recordItemUseCompletion(user);
  }

  @OnReceive(priority = FIRST)
  public void receiveSlotSwitch(User user, HeldItemSlot packet) {
    InventoryMetadata inventoryData = user.meta().inventory();

    int slot = packet.slot();

    if (isInvalidSlot(slot)) {
      return;
    }

    boolean changed = slot != inventoryData.handSlot();
    if (changed && user.protocolVersion() >= ProtocolVersions.VER_1_21_11) {
      inventoryData.recordPreviousHeldItemForReach();
    }

    inventoryData.receiveHeldItemSlot(slot);
    if (changed && user.meta().protocol().hasAttackCooldown()) {
      user.meta().attack().attackCooldown().clientSlotChanged(inventoryData.playerInventory());
    }
    if (inventoryData.handActive() && !inventoryData.offhandItemPrimary()) {
      if (inventoryData.handUseProfile(PlayerHand.MAIN_HAND) == null) {
        inventoryData.blockNextArrow = true;
        inventoryData.lastBlockArrowRequest = System.currentTimeMillis();
        if (user.receives(MessageChannel.DEBUG_ITEM_USE)) {
          user.sendMessage(IntavePlugin.prefix() + " Detected item switch on active item, released hand and blocking impending arrow shot");
        }
      }
    }
  }

  @OnReceive(stage = AFTER, priority = NORMAL)
  public void receiveClientTickEnd(User user, ClientTickEndPacket packet) {
    user.meta().inventory().clearPreviousSpearThisTick();
  }

  @OnSend
  public void sentSlotSwitch(User user, HeldItemSlot packet, PacketSendEvent event) {
    if (event.isCancelled()) {
      return;
    }
    int slot = packet.slot();

    if (isInvalidSlot(slot)) {
      return;
    }

    Modules.feedback().synchronize(user, event, () -> {
      user.meta().inventory().setHeldItemSlot(slot);
      user.meta().inventory().clearPreviousSpearThisTick();
    });
  }

  private boolean isInvalidSlot(int slot) {
    return slot >= 9 || slot < 0;
  }

  @OnSend(priority = LAST)
  public void sentItemCooldown(User user, ItemCooldownPacket packet, PacketSendEvent event) {
    if (event.isCancelled()) return;
    MinecraftKey group = packet.cooldownGroup(user.protocolVersion());
    if (group == null) return;
    int ticks = packet.duration();
    Modules.feedback().synchronize(user, event, () -> {
      user.meta().inventory().playerInventory().setCooldown(group, ticks);
      Modules.physicsTestRecorder().recordItemCooldown(user, group, ticks);
      if (user.receives(MessageChannel.DEBUG_COOLDOWN)) {
        sendCooldownDebug(user, group, ticks);
      }
    });
  }

  public static void sendCooldownDebug(User user, MinecraftKey group, int ticks) {
    user.sendMessage("§7Cooldown group  §b" + group + "  §f" + (ticks > 0 ? ticks + "t" : "cleared"));
  }

  // Validate legacy air-use coordinates before committing the hand state.
  @OnReceive(priority = EARLY)
  public void receiveBlockPlace(
    User user, Cancellable cancellable, ItemUseRequest packet
  ) {
    if (!cancellable.isCancelled() && packet.isItemUseRequest()) {
      if (packet instanceof Rotated) {
        user.meta().movement().noteItemUseFacing(((Rotated) packet).rotation());
      }
      receiveItemUseRequest(
        cancellable, user, packet.hand(), !packet.isDirectItemUseRequest()
      );
    }
  }

  @OnSend(priority = LAST)
  public void sentInventoryItems(
    PacketSendEvent event, User user, ItemUpdates packet
  ) {
    if (event.isCancelled()) {
      return;
    }
    InventoryMetadata inventory = user.meta().inventory();
    if (!inventory.handActive()) {
      return;
    }
    int activeSlot = inventory.activeClientInventorySlot(packet.containerId());
    Map<Integer, ItemStack> items = packet.itemMap();
    if (activeSlot < 0 || !items.containsKey(activeSlot)) {
      return;
    }
    ItemStack replacement = items.get(activeSlot);
    long useSequence = inventory.activeItemUseSequence();
    markServerReplacement(user, useSequence, replacement);
    Modules.feedback().synchronize(user, event, () -> applyReplacement(user, useSequence, replacement));
  }

  @OnSend(priority = LAST)
  public void sentHandEquipment(User user, EntityEquipmentPacket packet, PacketSendEvent event) {
    if (event.isCancelled() || packet.entityId() != user.entityId()) return;
    InventoryMetadata inventory = user.meta().inventory();
    long useSequence = inventory.activeItemUseSequence();
    List<Runnable> updates = new ArrayList<>();
    for (EntityEquipmentPacket.Entry entry : packet.equipment()) {
      PlayerHand hand;
      switch (entry.slot()) {
        case MAIN_HAND: hand = PlayerHand.MAIN_HAND; break;
        case OFF_HAND: hand = PlayerHand.OFF_HAND; break;
        default: continue;
      }
      ItemStack replacement = entry.item();
      if (inventory.handActive() && inventory.activeHand() == hand) {
        markServerReplacement(user, useSequence, replacement);
      }
      BooleanSupplier update = inventory.playerInventory().updateHandEquipment(hand, replacement);
      updates.add(() -> {
        if (!update.getAsBoolean() || !inventory.handActive() || inventory.activeHand() != hand) return;
        long currentUse = inventory.activeItemUseSequence();
        // A use started in flight can continue only if this hand still holds its item.
        if (currentUse == useSequence || !inventory.matchesActiveItem(replacement)) {
          applyReplacement(user, currentUse, replacement);
        }
      });
    }
    if (!updates.isEmpty()) Modules.feedback().synchronize(user, event, () -> updates.forEach(Runnable::run));
  }

  private void markServerReplacement(User user, long useSequence, ItemStack replacement) {
    Material type = replacement == null ? Material.AIR : replacement.bukkitMaterial().orElse(Material.AIR);
    MinecraftKey key = replacement == null ? AIR : replacement.type();
    user.meta().inventory().markServerActiveItemReplaced(useSequence, type, key);
  }

  private void applyReplacement(User user, long useSequence, ItemStack replacement) {
    Material type = replacement == null ? Material.AIR : replacement.bukkitMaterial().orElse(Material.AIR);
    MinecraftKey key = replacement == null ? AIR : replacement.type();
    if (user.meta().inventory().applyClientActiveItemReplacement(useSequence, type, key)) {
      Modules.physicsTestRecorder().recordActiveItemReplacement(user, type, key);
    }
  }

  void receiveItemUseRequest(
    Cancellable cancellable, User user, PlayerHand hand
  ) {
    receiveItemUseRequest(cancellable, user, hand, false);
  }

  void receiveItemUseRequest(
    Cancellable cancellable,
    User user,
    PlayerHand hand,
    boolean useOnBlock
  ) {
    InventoryMetadata inventoryData = user.meta().inventory();
    PunishmentMetadata punishmentData = user.meta().punishment();

    if (hand == null && user.meta().protocol().combatUpdate()) {
      // Modern vanilla use packets always contain one of the two hand enum
      // values. Do not turn a malformed/invalid hand into a guessed valid use.
      return;
    }

    if (System.currentTimeMillis() - punishmentData.timeLastBlockCancel < 5000) {
      PlayerHand requestedHand = hand == null ? PlayerHand.MAIN_HAND : hand;
      ItemStack item = inventoryData.playerInventory().equipped(requestedHand.equipmentSlot());
      if (item != null && item.type().path().endsWith("_sword")
        && Modules.correctionProcessor().apply(user, PREVENT_BLOCKING, () -> cancellable.setCancelled(true))) {
        return;
      }
    }

    // A held use key can start the next item after entity status 9 and before its feedback arrives.
    finishItemUse(user, inventoryData.serverCompletedItemUseSequence());
    if (!useOnBlock && hand != null && !inventoryData.handActive()) {
      AbilityMetadata abilities = user.meta().abilities();
      if (!abilities.inGameMode(GameMode.SPECTATOR) && inventoryData.playerInventory().predictElytraEquip(
        user.protocolVersion(), hand, abilities.inGameMode(GameMode.CREATIVE), abilities.hasInfiniteMaterials())) {
        return;
      }
    }
    inventoryData.activateHandIfUsable(hand, useOnBlock);
  }

  @OnReceive(priority = LATER)
  public void receiveBlockDigging(User user, BlockDigPacket packet) {
    InventoryMetadata inventoryData = user.meta().inventory();

    PlayerDigAction digType = packet.action();
    if (digType == null) return;

    if (!packet.hasBlockPosition()) return;

    if (digType == PlayerDigAction.RELEASE_USE_ITEM || digType == PlayerDigAction.CANCEL_USE_ITEM) {
      // Every supported vanilla client releases item use with BlockPos.ZERO
      // and DOWN. Spoofed positions/faces must not clear slowdown state.
      if (!packet.isCanonicalItemUseRelease()) {
        inventoryData.markSuspiciousNoSlowdownPacketPatternThisTick();
        return;
      }
      if (!inventoryData.handActive()) {
        return;
      }
    }

    if (IntaveControl.DEBUG_ITEM_USAGE) {
      user.sendMessage("Digtype: " + digType);
    }

    switch (digType) {
      case RELEASE_USE_ITEM:
        inventoryData.releaseActiveItem();
        break;
      case DROP_ITEM:
        // InventoryTracker predicts the decrement later. A partial drop leaves the active stack in place.
        if (!user.meta().protocol().combatUpdate() && inventoryData.handActive()
          && inventoryData.playerInventory().hasCertainMainHand()) {
          ItemStack held = inventoryData.playerInventory().interactionItem(PlayerHand.MAIN_HAND);
          if (held != null && held.amount() > 1 && inventoryData.matchesActiveItem(held)) {
            return;
          }
        }
        // Fall through when the drop empties the hand or the remaining stack is unknown.
      case CANCEL_USE_ITEM:
      case DROP_ALL_ITEMS: {
        inventoryData.deactivateHand();
        break;
      }
    }
  }
}

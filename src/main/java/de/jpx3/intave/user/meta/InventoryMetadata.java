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

package de.jpx3.intave.user.meta;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.movement.environment.RiptideSpin;
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.item.ItemStack.AttackRange;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import static de.jpx3.intave.check.movement.environment.MoveMetric.RIPTIDE_SPIN;

public final class InventoryMetadata {
  private static final MinecraftKey BRUSH = MinecraftKey.withDefaultNamespace("brush");
  private static final MinecraftKey SHIELD = MinecraftKey.withDefaultNamespace("shield");
  public static final String DEBUG_LABEL = ChatColor.AQUA + "Inventory " + ChatColor.DARK_GRAY + "› " + ChatColor.WHITE;
  public static final String DEBUG_SEPARATOR = ChatColor.DARK_GRAY + " | " + ChatColor.GRAY;
  private final User user;
  private final PlayerInventory playerInventory = new PlayerInventory();
  private final Player player;
  private final List<String> whitelistedItemIdRequests = new ArrayList<>();
  public int handActiveTicks, pastHandActiveTicks = 100;
  public int pastItemUsageTransition;
  public int pastHotBarSlotChange;
  public long lastWCCReset;
  public int windowClickCounter;
  public boolean forceInventoryOnClickOpen = true;
  public boolean blockNextArrow = false;
  public long lastBlockArrowRequest;
  public long lastFoodConsumptionBlockRequest;
  public boolean releaseItemNextTick = false;
  public Correction scheduledReleaseCorrection;
  public boolean activatedItemThisTick = false;
  public boolean deactivatedItemThisTick = false;
  private boolean repeatedItemUseRequestThisTick;
  private boolean suspiciousNoSlowdownPacketPatternThisTick;
  public Material releaseItemType = Material.AIR;
  private boolean deactivateHandAtTickEnd;
  private @Nullable ItemProperties.ItemUseProfile forcedReleaseThisTick;
  private boolean itemUseSlotSwitchConfirmedThisTick;
  private InterruptedItemUse slotSwitchInterruptedItemUse;
  private int heldItemSlotChangesThisTick;
  private volatile int pendingHotbarSlot = -1;
  public int pastSlotSwitch;
  private boolean inventoryOpen;
  private AttackRange previousSpearThisTick;
  private volatile boolean handActive;
  private volatile PlayerHand activeHand;
  private volatile long activeItemUseSequence;
  private long clientConfirmedItemUseSequence = -1;
  private volatile long serverCompletedItemUseSequence = -1;
  private volatile long serverRefusedItemUseSequence = -1;
  private volatile long serverEndedItemUseSequence = -1;
  private final Lock handActiveLock = new ReentrantLock();
  private Material activeItemType;
  private @Nullable MinecraftKey activeWireItem;
  private boolean activeItemAllowsSprinting;
  private float activeItemUseSpeedMultiplier = 0.2F;
  private boolean foodItem;
  private volatile String itemUsePermissionDebug = "UNKNOWN";
  public int lastBlockSequenceNumber;

  public InventoryMetadata(Player player, User user) {
	  this.user = user;
	  this.player = player;
    if (player != null) {
      playerInventory.selectHotbarSlot(player.getInventory().getHeldItemSlot());
    }
    activeItemType = Material.AIR;
  }

  public boolean handActive() {
    return handActive;
  }

  public PlayerInventory playerInventory() {
    return playerInventory;
  }

  public boolean hasEquipped(EquipmentSlot slot, MinecraftKey itemType) {
    return playerInventory.hasEquipped(slot, itemType);
  }

  public boolean isKnownEmpty(EquipmentSlot slot) {
    return playerInventory.isKnownEmpty(slot);
  }

  public boolean hasUsableGlider() {
    return playerInventory.hasEquipped((slot, stack) -> stack.usableGliderSlot() == slot);
  }

  public String itemUsePermissionDebug() {
    return itemUsePermissionDebug;
  }

  public void itemUsePermissionDebug(String permission) {
    itemUsePermissionDebug = permission;
  }

  public PlayerHand activeHand() {
    if (activeHand != null) {
      return activeHand;
    }
    if (handActive && activeItemType != Material.AIR
      && matchesActiveItem(playerInventory.equipped(EquipmentSlot.OFF_HAND))
      && !matchesActiveItem(playerInventory.equipped(EquipmentSlot.MAIN_HAND))) {
      return PlayerHand.OFF_HAND;
    }
    return offhandItemPrimary() ? PlayerHand.OFF_HAND : PlayerHand.MAIN_HAND;
  }

  public boolean matchesActiveItem(@Nullable de.jpx3.intave.item.ItemStack stack) {
    if (stack == null) return false;
    return activeWireItem != null ? activeWireItem.equals(stack.type())
      : stack.bukkitMaterial().orElse(Material.AIR) == activeItemType && activeItemType != Material.AIR;
  }

  public boolean activeItemAllowsSprinting() {
    return activeItemAllowsSprinting;
  }

  public float activeItemUseSpeedMultiplier() {
    return activeItemUseSpeedMultiplier;
  }

  public long activeItemUseSequence() {
    return activeItemUseSequence;
  }

  public long serverCompletedItemUseSequence() {
    return serverCompletedItemUseSequence;
  }

  public long serverRefusedItemUseSequence() {
    return serverRefusedItemUseSequence;
  }

  public boolean itemUseEndedOnServer(long sequence) {
    return serverCompletedItemUseSequence == sequence
      || serverRefusedItemUseSequence == sequence
      || serverEndedItemUseSequence == sequence;
  }

  public int activeClientInventorySlot(int windowId) {
    if (!handActive()) {
      return -1;
    }
    if (windowId == -2) {
      return activeHand().equipmentSlot().inventorySlot(handSlot());
    }
    if (windowId != 0) {
      return -1;
    }
    return activeHand() == PlayerHand.OFF_HAND ? 45 : 36 + handSlot();
  }

  public boolean applyClientActiveItemReplacement(
    long expectedSequence, @Nullable Material replacementType
  ) {
    return applyClientActiveItemReplacement(expectedSequence, replacementType, null);
  }

  public boolean applyClientActiveItemReplacement(
    long expectedSequence, @Nullable Material replacementType, @Nullable MinecraftKey replacementKey
  ) {
    handActiveLock.lock();
    try {
      if (!handActive || activeItemUseSequence != expectedSequence) {
        return false;
      }
      if (willReplacementEndUse(replacementType, replacementKey)) {
        deactivateHand();
      }
      return true;
    } finally {
      handActiveLock.unlock();
    }
  }

  public void markServerActiveItemReplaced(
    long expectedSequence, @Nullable Material replacementType, @Nullable MinecraftKey replacementKey
  ) {
    handActiveLock.lock();
    try {
      if (handActive && activeItemUseSequence == expectedSequence
        && willReplacementEndUse(replacementType, replacementKey)) {
        serverEndedItemUseSequence = expectedSequence;
      }
    } finally {
      handActiveLock.unlock();
    }
  }

  private boolean willReplacementEndUse(@Nullable Material replacementType, @Nullable MinecraftKey replacementKey) {
    Material type = replacementType == null ? Material.AIR : replacementType;
    boolean sameItem = activeWireItem != null && replacementKey != null
      ? activeWireItem.equals(replacementKey) : activeItemType == type && type != Material.AIR;
    // 1.8-1.13 retain the exact ItemStack object captured at use start, so
    // any clientbound replacement ends use. 1.14+ compare only the item type.
    return user.protocolVersion() < ProtocolVersions.VER_1_14 || !sameItem;
  }

  public long markServerItemUseCompleted() {
    handActiveLock.lock();
    try {
      serverCompletedItemUseSequence = handActive ? activeItemUseSequence : -1;
      return serverCompletedItemUseSequence;
    } finally {
      handActiveLock.unlock();
    }
  }

  public void markServerItemUseRefused(PlayerHand hand) {
    handActiveLock.lock();
    try {
      if (handActive && activeHand == hand) {
        serverRefusedItemUseSequence = activeItemUseSequence;
      }
    } finally {
      handActiveLock.unlock();
    }
  }

  public void markServerItemUseMetadataCleared(long expectedSequence, boolean spinChanged) {
    handActiveLock.lock();
    try {
      if (handActive && activeItemUseSequence == expectedSequence
        && canServerClearItemUseFlags(expectedSequence, spinChanged)) {
        serverEndedItemUseSequence = expectedSequence;
      }
    } finally {
      handActiveLock.unlock();
    }
  }

  private boolean canServerClearItemUseFlags(long expectedSequence, boolean spinChanged) {
    return spinChanged || clientConfirmedItemUseSequence == expectedSequence
      || serverCompletedItemUseSequence == expectedSequence
      || serverRefusedItemUseSequence == expectedSequence
      || SHIELD.equals(activeWireItem) || activeItemType.name().equals("SHIELD");
  }

  public boolean applyClientItemUseFlags(long expectedSequence, boolean usingItem) {
    return applyClientItemUseFlags(expectedSequence, usingItem, false);
  }

  public boolean applyClientItemUseFlags(long expectedSequence, boolean usingItem, boolean spinChanged) {
    handActiveLock.lock();
    try {
      if (!handActive || activeItemUseSequence != expectedSequence) {
        return false;
      }
      if (usingItem) {
        clientConfirmedItemUseSequence = expectedSequence;
      } else if (canServerClearItemUseFlags(expectedSequence, spinChanged)) {
        // LocalPlayer.onSyncedDataUpdated reads the use bit even when only the spin bit
        // changed. A local charge or a raised shield may never have been confirmed.
        deactivateHandFromServer();
        return true;
      }
      return false;
    } finally {
      handActiveLock.unlock();
    }
  }

  public void registerSkullRequest(String name) {
    if (!whitelistedItemIdRequests.contains(name)) {
      whitelistedItemIdRequests.add(name);
    }
  }

  public boolean skullWhitelisted(String id) {
    return whitelistedItemIdRequests.contains(id);
  }

  @Nullable
  public ItemStack heldItem() {
    return player == null ? null : player.getInventory().getItem(handSlot());
  }

  @Nullable
  public ItemStack offhandItem() {
    if (!MinecraftVersions.VER1_9_0.atOrAbove() || !user.meta().protocol().combatUpdate()) {
      return null;
    }
    return player == null ? null : player.getInventory().getItemInOffHand();
  }

  public boolean usableItemInEitherHand() {
    return handUseProfile(PlayerHand.MAIN_HAND) != null || handUseProfile(PlayerHand.OFF_HAND) != null;
  }

  @Nullable
  public ItemProperties.ItemUseProfile handUseProfile(PlayerHand hand) {
    if (hand == PlayerHand.OFF_HAND && !user.meta().protocol().combatUpdate()) return null;
    return ItemProperties.clientUseProfile(user, playerInventory.equipped(hand.equipmentSlot()));
  }

  public boolean startsUsingOnBlock(PlayerHand hand) {
    return user.protocolVersion() >= ProtocolVersions.VER_1_19_4
      && playerInventory.hasEquipped(hand.equipmentSlot(), BRUSH);
  }

  public boolean usableItemInEitherHandOrHotbar() {
    return !usableItemProfilesInEitherHandOrHotbar().isEmpty();
  }

  public List<ItemProperties.ItemUseProfile> usableItemProfilesInEitherHandOrHotbar() {
    Set<ItemProperties.ItemUseProfile> profiles = new LinkedHashSet<>();
    for (int slot = 0; slot < 9; slot++) {
      ItemProperties.ItemUseProfile profile = ItemProperties.clientUseProfile(user, playerInventory.item(slot));
      if (profile != null) profiles.add(profile);
    }
    ItemProperties.ItemUseProfile offhand = handUseProfile(PlayerHand.OFF_HAND);
    if (offhand != null) profiles.add(offhand);
    return new ArrayList<>(profiles);
  }

  @Nullable
  public Material offhandItemType() {
    ItemStack item = offhandItem();
    return item == null || item.getAmount() == 0 ? Material.AIR : item.getType();
  }

  public boolean offhandItemPrimary() {
    return handUseProfile(PlayerHand.OFF_HAND) != null && handUseProfile(PlayerHand.MAIN_HAND) == null;
  }

  public boolean activeFoodConsumable() {
    de.jpx3.intave.item.ItemStack stack = playerInventory.equipped(activeHand().equipmentSlot());
    return stack != null && ItemProperties.clientFoodConsumable(user, stack);
  }

  public int handSlot() {
    return playerInventory.selectedHotbarSlot();
  }

  public int fireworkPower() {
    return playerInventory.fireworkPower();
  }

  public void recordPreviousHeldItemForReach() {
    previousSpearThisTick = playerInventory.mainHandSpearRange();
  }

  @Nullable
  public AttackRange previousSpearThisTick() {
    return previousSpearThisTick;
  }

  public void clearPreviousSpearThisTick() {
    previousSpearThisTick = null;
  }

  public Material heldItemType() {
    ItemStack heldItem = heldItem();
    return heldItem == null || heldItem.getAmount() == 0 ? Material.AIR : heldItem.getType();
  }

  public boolean inventoryOpen() {
    return inventoryOpen;
  }

  public void activateHand() {
    activateHandIfUsable(null);
  }

  public boolean activateHandIfUsable(@Nullable PlayerHand hand) {
    return activateHandIfUsable(hand, false);
  }

  public boolean activateHandIfUsable(
    @Nullable PlayerHand hand, boolean useOnBlock
  ) {
    PlayerHand requestedHand = hand != null ? hand
      : offhandItemPrimary() ? PlayerHand.OFF_HAND : PlayerHand.MAIN_HAND;
    if (requestedHand == PlayerHand.OFF_HAND && !user.meta().protocol().combatUpdate()) return false;
    if (useOnBlock && !startsUsingOnBlock(requestedHand)) return false;
    de.jpx3.intave.item.ItemStack stack = playerInventory.equipped(requestedHand.equipmentSlot());
    ItemProperties.ItemUseProfile profile = ItemProperties.clientUseProfile(user, stack);
    if (profile == null) return false;
    if (handActive() && handActiveTicks > 0
      && (!activeItemAllowsSprinting || activeItemUseSpeedMultiplier < 1.0F)) {
      // Minecraft suppresses further use attempts while either hand is busy.
      // Once the initial use has crossed a movement boundary, another usable-
      // item request without a release comes from packet-level item-use wrapping
      // rather than held right click. Keep same-tick hand fallbacks legitimate.
      repeatedItemUseRequestThisTick = true;
      suspiciousNoSlowdownPacketPatternThisTick = true;
    }
    MovementMetadata movement = user.meta().movement();
    if (!user.meta().protocol().combatUpdate()
      && handActive() && pendingHotbarSlot >= 0 && releaseItemNextTick) {
      // In 1.8, the hotbar change clears the old ItemStack use. On the next
      // client tick C09 is sent first, then a held use key sends C08 for the
      // newly selected item before movement. That C08 starts a new use and
      // supersedes the release scheduled for the old stack.
      resetHandAfterSlotSwitch();
    } else if (handActive()) {
      // A use request cannot restart active item use. In particular, it must
      // not clear the pending unannounced-slot-switch branch: doing so would
      // let repeated forged use packets create a fresh no-slow branch on each
      // movement tick without ever confirming the switch with a slot packet.
      return true;
    }
    clearItemUseSearchTransitions(movement);
    activateHand(requestedHand, stack.bukkitMaterial().orElse(Material.AIR), stack.type(),
      ItemProperties.clientFoodConsumable(user, stack), profile);
    playerInventory.predictHornCooldown(stack, user.meta().protocol().sendsClientTickEnd());
    return true;
  }

  private void clearItemUseSearchTransitions(MovementMetadata movement) {
    movement.setLegacyItemUseForcedReleaseApplied(false);
    movement.setLegacyItemUseReleaseUncertain(false);
    movement.setLegacyItemUseSlotSwitchPending(false);
  }

  private void resetHandAfterSlotSwitch() {
    handActiveLock.lock();
    try {
      discardScheduledItemRelease();
      deactivateHandAtTickEnd = false;
      handActive = false;
      activeHand = null;
      activeItemType = Material.AIR;
      activeWireItem = null;
      activeItemAllowsSprinting = false;
      activeItemUseSpeedMultiplier = 0.2F;
      foodItem = false;
      handActiveTicks = 0;
      pastItemUsageTransition = 0;
    } finally {
      handActiveLock.unlock();
    }
  }

  public void activateHand(@Nullable PlayerHand hand) {
    activateHandIfUsable(hand);
  }

  private void activateHand(
    PlayerHand hand,
    Material itemType, @Nullable MinecraftKey wireKey, boolean food,
    ItemProperties.ItemUseProfile profile
  ) {
    handActiveLock.lock();
    try {
      if (handActive) {
        return;
      }
      this.handActive = true;
      this.activeItemUseSequence++;
      this.clientConfirmedItemUseSequence = -1;
      this.serverCompletedItemUseSequence = -1;
      this.serverEndedItemUseSequence = -1;
      this.activeHand = hand;
      this.activeItemType = itemType;
      this.activeWireItem = wireKey;
      this.activeItemAllowsSprinting = profile.canSprint();
      this.activeItemUseSpeedMultiplier = profile.speedMultiplier();

      user.meta().movement().setLegacyItemUseSlotSwitchPending(false);
      user.meta().movement().handItemSimulationFails = 0;

      this.foodItem = food;
      this.pastItemUsageTransition = 0;
      this.handActiveTicks = 0;
      this.activatedItemThisTick |= !profile.canSprint() || profile.speedMultiplier() < 1.0F;
      if (activatedItemThisTick && deactivatedItemThisTick) {
        suspiciousNoSlowdownPacketPatternThisTick = true;
      }

      if (IntaveControl.DEBUG_ITEM_USAGE) {
        Material activeItem = this.activeItemType;
        user.sendMessage("Item usage started: " + activeItem);
      }
    } finally {
      handActiveLock.unlock();
    }
  }

  private enum HandEnd { INTERRUPTED, RELEASED, SERVER_RESET, FORCED_RELEASE }

  public void deactivateHand() {
    deactivateHand(HandEnd.INTERRUPTED);
  }

  public void releaseActiveItem() {
    deactivateHand(HandEnd.RELEASED);
  }

  public void deactivateHandFromServer() {
    deactivateHand(HandEnd.SERVER_RESET);
  }

  /** Clear the live hand now and return the item to release on the server. */
  public @Nullable Material resetActiveHand() {
    return deactivateHand(HandEnd.FORCED_RELEASE);
  }

  public @Nullable ItemProperties.ItemUseProfile forcedReleaseThisTick() {
    return forcedReleaseThisTick;
  }

  private @Nullable Material deactivateHand(HandEnd reason) {
    handActiveLock.lock();
    try {
      if (reason == HandEnd.FORCED_RELEASE && !handActive) return null;
      deactivateHandAtTickEnd = false;
      MovementMetadata movement = user.meta().movement();
      movement.setLegacyItemUseSlotSwitchPending(false);
      movement.setLegacyItemUseReleaseUncertain(false);
      movement.setLegacyItemUseForcedReleaseApplied(false);
      if (!handActive) {
        activeHand = null;
        activeItemAllowsSprinting = false;
        activeItemUseSpeedMultiplier = 0.2F;
        return null;
      }
      if (reason == HandEnd.RELEASED) {
        trackRiptideRelease(movement);
      } else if (reason == HandEnd.FORCED_RELEASE) {
        // The client has already applied this use to the current tick's input.
        if (forcedReleaseThisTick == null) {
          forcedReleaseThisTick = new ItemProperties.ItemUseProfile(activeItemAllowsSprinting, activeItemUseSpeedMultiplier);
        }
        discardScheduledItemRelease();
        slotSwitchInterruptedItemUse = null;
      }
      this.handActive = false;
      this.activeItemUseSequence++;
      this.clientConfirmedItemUseSequence = -1;
      this.serverCompletedItemUseSequence = -1;
      this.serverEndedItemUseSequence = -1;
      this.pastItemUsageTransition = 0;
      this.handActiveTicks = 0;
      if (reason == HandEnd.RELEASED || reason == HandEnd.INTERRUPTED) {
        this.deactivatedItemThisTick |= !activeItemAllowsSprinting || activeItemUseSpeedMultiplier < 1.0F;
        if (activatedItemThisTick && deactivatedItemThisTick) {
          suspiciousNoSlowdownPacketPatternThisTick = true;
        }
      }
      Material activeItem = this.activeItemType;
      if (IntaveControl.DEBUG_ITEM_USAGE) {
        user.sendMessage("Item usage ended: " + activeItem);
//        Thread.dumpStack();
        System.out.println("Item usage ended: " + activeItem);
      }
      this.activeItemType = Material.AIR;
      this.activeWireItem = null;
      this.activeHand = null;
      this.activeItemAllowsSprinting = false;
      this.activeItemUseSpeedMultiplier = 0.2F;
      return activeItem;
    } finally {
      handActiveLock.unlock();
    }
  }

  public Material activeItemType() {
    return activeItemType;
  }

  private void trackRiptideRelease(MovementMetadata movement) {
    if (activeHand == null || !user.meta().protocol().aquaticUpdate()) return;
    de.jpx3.intave.item.ItemStack stack = playerInventory.equipped(activeHand.equipmentSlot());
    if (stack == null || !matchesActiveItem(stack)) return;
    int level = stack.riptideLevel();
    if (level <= 0 || level > 255 || stack.nextDamageWillBreak() || !ItemProperties.wetForRiptide(user)) return;

    // Older clients can omit stationary ticks, so the count is only a lower bound there.
    boolean explicitTicks = user.meta().protocol().sendsClientTickEnd();
    if (explicitTicks && handActiveTicks < 10) return;
    if (user.protocolVersion() >= ProtocolVersions.VER_26_2 && movement.isInVehicle()) return;
    movement.activeTick(RIPTIDE_SPIN);
    movement.highestLocalRiptideLevel = level;
    movement.onGroundWithRiptide = movement.onGround;
    movement.setRiptideSpin(explicitTicks && !movement.isInVehicle() && !movement.flying()
      && !movement.shouldHaveFallFlyingPose() ? new RiptideSpin(level, movement.currentTick()) : null);
  }

  public void releaseItemNextTick() {
    releaseItemNextTick(null);
  }

  public void releaseItemNextTick(Correction correction) {
    scheduledReleaseCorrection = correction;
    if (IntaveControl.DEBUG_ITEM_USAGE) {
      user.sendMessage("Forceful item release next tick");
    }
    releaseItemNextTick = true;
    releaseItemType = activeItemType;
  }

  /**
   * Keeps the pre-release item-use state available to movement physics and
   * applies the scheduled release once an observable movement tick has finished.
   * A bare FLYING packet cannot expose item slowdown, so it leaves the reset
   * pending instead of needlessly resetting the client's held-item animation.
   */
  @Nullable
  public Material deferScheduledItemReleaseUntilTickEnd(boolean hasMovement) {
    if (!releaseItemNextTick || !hasMovement) {
      return null;
    }
    Material scheduledItemType = releaseItemType;
    discardScheduledItemRelease();
    deactivateHandAtTickEnd = true;
    return scheduledItemType;
  }

  public void discardScheduledItemRelease() {
    releaseItemNextTick = false;
    releaseItemType = Material.AIR;
    scheduledReleaseCorrection = null;
  }

  public void updateSlotSwitch() {
    if (pendingHotbarSlot >= 0) {
      int slot = pendingHotbarSlot;

      if (user.meta().protocol().combatUpdate()) {
        setHeldItemSlot(slot);
        pastHotBarSlotChange = 0;
        pendingHotbarSlot = -1;
        return;
      }

      boolean primaryItemUsable = ItemProperties.clientUseProfile(user, playerInventory.item(slot)) != null;
      boolean offhandItemUsage = handUseProfile(PlayerHand.OFF_HAND) != null;
      if ((!primaryItemUsable && !offhandItemUsage) || !handActive()) {
        deactivateHand();
      }
      setHeldItemSlot(slot);
      pastHotBarSlotChange = 0;
      pendingHotbarSlot = -1;
    }
  }

  public void setHeldItemSlot(int slot) {
    if (!playerInventory.selectHotbarSlot(slot)) return;
    pendingHotbarSlot = -1; // A later selection supersedes the pending switch.
    if (user != null && user.receives(MessageChannel.DEBUG_INVENTORY)) {
      user.sendMessage(IntavePlugin.prefix() + DEBUG_LABEL + "Selected hotbar #" + slot);
    }
  }

  public void receiveHeldItemSlot(int slot) {
    boolean changed = slot != handSlot();
    if (changed) {
      MovementMetadata movement = user.meta().movement();
      heldItemSlotChangesThisTick++;
      itemUseSlotSwitchConfirmedThisTick |= movement.legacyItemUseSlotSwitchPending();
      movement.setLegacyItemUseSlotSwitchPending(false);
    }
    pastSlotSwitch = 0;
    // LivingEntity checks stack identity through 1.13, but item type from 1.14.
    // A same-type switch therefore keeps local use active until the client's
    // synchronized metadata ends it, which can take several movement ticks.
    boolean keepsUsingSameItem = user.protocolVersion() >= ProtocolVersions.VER_1_14
      && matchesActiveItem(playerInventory.item(slot));
    if (changed && handActive() && activeHand() == PlayerHand.MAIN_HAND
      && !keepsUsingSameItem) {
      // The selected-slot packet confirms that the client changed its main-hand
      // stack. EntityPlayer#onUpdate clears the old use by stack identity before
      // movement. Track that transition directly; injecting RELEASE_USE_ITEM and
      // updateInventory here would reset the newly selected item client-side.
      // Offhand use is unaffected by a hotbar change.
      if (slotSwitchInterruptedItemUse == null) {
        slotSwitchInterruptedItemUse = new InterruptedItemUse(
          handSlot(),
          activeItemType, activeWireItem,
          activeItemAllowsSprinting,
          activeItemUseSpeedMultiplier,
          foodItem,
          handActiveTicks,
          pastItemUsageTransition
        );
      }
      deactivateHand();
    }
    setHeldItemSlot(slot);
    pendingHotbarSlot = slot;
    if (changed && heldItemSlotChangesThisTick > 1
      && slotSwitchInterruptedItemUse != null
      && slot == slotSwitchInterruptedItemUse.slot) {
      restoreItemUseInterruptedBySlotSwitch(slotSwitchInterruptedItemUse);
    }
  }

  private void restoreItemUseInterruptedBySlotSwitch(InterruptedItemUse interrupted) {
    handActiveLock.lock();
    try {
      if (handActive) {
        return;
      }
      handActive = true;
      activeItemUseSequence++;
      clientConfirmedItemUseSequence = -1;
      serverCompletedItemUseSequence = -1;
      serverEndedItemUseSequence = -1;
      activeHand = PlayerHand.MAIN_HAND;
      activeItemType = interrupted.itemType;
      activeWireItem = interrupted.wireItem;
      activeItemAllowsSprinting = interrupted.allowsSprinting;
      activeItemUseSpeedMultiplier = interrupted.speedMultiplier;
      foodItem = interrupted.foodItem;
      handActiveTicks = interrupted.handActiveTicks;
      pastItemUsageTransition = interrupted.pastItemUsageTransition;
      deactivateHandAtTickEnd = false;
      activatedItemThisTick = true;
      suspiciousNoSlowdownPacketPatternThisTick = true;

      // A vanilla client sends at most one carried-slot update per client tick.
      // Returning to the original slot before movement is therefore a packet-
      // injected switch burst, not a second legitimate item-use transition.
      // Preserve the original use state and consume the one speculative
      // unannounced-switch branch so physics must apply item slowdown.
      user.meta().movement().setLegacyItemUseSlotSwitchPending(true);
    } finally {
      handActiveLock.unlock();
    }
  }

  public boolean itemUseSlotSwitchConfirmedThisTick() {
    return itemUseSlotSwitchConfirmedThisTick;
  }

  public boolean itemUseInterruptedBySlotSwitchThisTick() {
    return slotSwitchInterruptedItemUse != null;
  }

  public boolean interruptedItemAllowsSprinting() {
    return slotSwitchInterruptedItemUse != null
      && slotSwitchInterruptedItemUse.allowsSprinting;
  }

  public float interruptedItemUseSpeedMultiplier() {
    return slotSwitchInterruptedItemUse == null
      ? 0.2F : slotSwitchInterruptedItemUse.speedMultiplier;
  }

  public boolean repeatedItemUseRequestThisTick() {
    return repeatedItemUseRequestThisTick;
  }

  public boolean suspiciousNoSlowdownPacketPatternThisTick() {
    return suspiciousNoSlowdownPacketPatternThisTick;
  }

  public void markSuspiciousNoSlowdownPacketPatternThisTick() {
    suspiciousNoSlowdownPacketPatternThisTick = true;
  }

  public void clearItemUseTickTransitions() {
    activatedItemThisTick = false;
    deactivatedItemThisTick = false;
    repeatedItemUseRequestThisTick = false;
    // Keep slot-switch ordering available to movement physics. tickComplete()
    // clears it after the packet has selected its simulation branch.
  }

  @Deprecated
  public void setHandActive(boolean handActive) {
    this.handActive = handActive;
    this.activeItemUseSequence++;
    this.clientConfirmedItemUseSequence = -1;
    this.serverCompletedItemUseSequence = -1;
    this.serverEndedItemUseSequence = -1;
    if (!handActive) {
      this.activeHand = null;
      this.activeWireItem = null;
    }
  }

  public void restoreRecordedState(
    int heldSlot,
    boolean handActive,
    int handActiveTicks,
    int pastHandActiveTicks,
    int pastItemUsageTransition,
    boolean inventoryOpen,
    Material activeItemType,
    boolean foodItem,
    boolean releaseItemNextTick,
    Material releaseItemType,
    boolean activatedItemThisTick,
    boolean deactivatedItemThisTick,
    @Nullable PlayerHand activeHand,
    boolean activeItemAllowsSprinting,
    float activeItemUseSpeedMultiplier
  ) {
    playerInventory.selectHotbarSlot(heldSlot);
    this.handActive = handActive;
    this.activeItemUseSequence++;
    this.clientConfirmedItemUseSequence = -1;
    this.serverCompletedItemUseSequence = -1;
    this.serverEndedItemUseSequence = -1;
    this.activeHand = activeHand;
    de.jpx3.intave.item.ItemStack activeStack = handActive && activeHand != null
      ? playerInventory.equipped(activeHand.equipmentSlot()) : null;
    this.activeWireItem = activeStack == null ? null : activeStack.type();
    this.handActiveTicks = handActiveTicks;
    this.pastHandActiveTicks = pastHandActiveTicks;
    this.pastItemUsageTransition = pastItemUsageTransition;
    this.inventoryOpen = inventoryOpen;
    this.activeItemType = activeItemType;
    this.foodItem = foodItem;
    this.releaseItemNextTick = releaseItemNextTick;
    this.releaseItemType = releaseItemType;
    this.scheduledReleaseCorrection = null;
    this.forcedReleaseThisTick = null;
    this.activatedItemThisTick = activatedItemThisTick;
    this.deactivatedItemThisTick = deactivatedItemThisTick;
    this.activeItemAllowsSprinting = activeItemAllowsSprinting;
    this.activeItemUseSpeedMultiplier = activeItemUseSpeedMultiplier;
    this.itemUseSlotSwitchConfirmedThisTick = false;
    this.repeatedItemUseRequestThisTick = false;
    this.suspiciousNoSlowdownPacketPatternThisTick = false;
    this.slotSwitchInterruptedItemUse = null;
    this.heldItemSlotChangesThisTick = 0;
  }

  public void updateInventoryOpenState(boolean inventoryOpen) {
    ProtocolMetadata clientData = user.meta().protocol();
    if (!inventoryOpen && clientData.supportsInventoryAchievementPacket()) {
      this.forceInventoryOnClickOpen = true;
    }
    if (inventoryOpen != this.inventoryOpen) {
      releaseItemNextTick();
      if (user.receives(MessageChannel.DEBUG_ITEM_USE)) {
        user.sendMessage(IntavePlugin.prefix() + "Requesting item usage reset as " + ChatColor.RED + " inventory was toggled ");
      }
    }
//    deactivateHand();
    this.inventoryOpen = inventoryOpen;
  }

  public boolean foodItem() {
    return foodItem;
  }

  public void tickComplete() {
    playerInventory.tickCooldowns();
    forcedReleaseThisTick = null;
    if (deactivateHandAtTickEnd) {
      deactivateHandAtTickEnd = false;
      boolean wasHandActive = handActive();
      deactivateHand();
      if (wasHandActive && !user.meta().protocol().combatUpdate()) {
        user.meta().movement().setLegacyItemUseReleaseUncertain(true);
        user.meta().movement().setLegacyItemUseForcedReleaseApplied(false);
      }
    }
    pastSlotSwitch++;
    pastHotBarSlotChange++;
    pastItemUsageTransition++;

    if (handActive()) {
      handActiveTicks++;
      pastHandActiveTicks = 0;
    } else {
      pastHandActiveTicks++;
      handActiveTicks = 0;
    }
    itemUseSlotSwitchConfirmedThisTick = false;
    suspiciousNoSlowdownPacketPatternThisTick = false;
    slotSwitchInterruptedItemUse = null;
    heldItemSlotChangesThisTick = 0;
  }

  public boolean couldChargeCrossbow() {
    return ItemProperties.clientCrossbowChargeable(user, playerInventory.equipped(EquipmentSlot.MAIN_HAND))
      || ItemProperties.clientCrossbowChargeable(user, playerInventory.equipped(EquipmentSlot.OFF_HAND));
  }

  private static final class InterruptedItemUse {
    private final int slot;
    private final Material itemType;
    private final MinecraftKey wireItem;
    private final boolean allowsSprinting;
    private final float speedMultiplier;
    private final boolean foodItem;
    private final int handActiveTicks;
    private final int pastItemUsageTransition;

    private InterruptedItemUse(
      int slot,
      Material itemType, MinecraftKey wireItem,
      boolean allowsSprinting,
      float speedMultiplier,
      boolean foodItem,
      int handActiveTicks,
      int pastItemUsageTransition
    ) {
      this.slot = slot;
      this.itemType = itemType;
      this.wireItem = wireItem;
      this.allowsSprinting = allowsSprinting;
      this.speedMultiplier = speedMultiplier;
      this.foodItem = foodItem;
      this.handActiveTicks = handActiveTicks;
      this.pastItemUsageTransition = pastItemUsageTransition;
    }
  }
}

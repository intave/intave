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

package de.jpx3.intave.user.meta;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.player.Enchantments;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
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

import static de.jpx3.intave.check.movement.physics.environment.MoveMetric.RIPTIDE_SPIN;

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
  public boolean activatedItemThisTick = false;
  public boolean deactivatedItemThisTick = false;
  private boolean repeatedItemUseRequestThisTick;
  private boolean suspiciousNoSlowdownPacketPatternThisTick;
  public Material releaseItemType = Material.AIR;
  private boolean deactivateHandAtTickEnd;
  private boolean itemUseSlotSwitchConfirmedThisTick;
  private InterruptedItemUse slotSwitchInterruptedItemUse;
  private int heldItemSlotChangesThisTick;
  public volatile SlotSwitchData slotSwitchData;
  public int pastSlotSwitch;
  private boolean inventoryOpen;
  private ItemStack previousSpearThisTick;
  private volatile boolean handActive;
  private volatile PlayerHand activeHand;
  private volatile long activeItemUseSequence;
  private long clientConfirmedItemUseSequence = -1;
  private long serverCompletedItemUseSequence = -1;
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
      && activeItemType == offhandItemType()
      && activeItemType != heldItemType()) {
      return PlayerHand.OFF_HAND;
    }
    return offhandItemPrimary() ? PlayerHand.OFF_HAND : PlayerHand.MAIN_HAND;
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
      Material type = replacementType == null ? Material.AIR : replacementType;
      boolean sameItem = activeWireItem != null && replacementKey != null
        ? activeWireItem.equals(replacementKey) : activeItemType == type && type != Material.AIR;
      // 1.8-1.13 retain the exact ItemStack object captured at use start, so
      // any clientbound replacement ends use. 1.14+ compare only the item type.
      if (serverCompletedItemUseSequence == expectedSequence || user.protocolVersion() < ProtocolMetadata.VER_1_14 || !sameItem) {
        deactivateHand();
      }
      return true;
    } finally {
      handActiveLock.unlock();
    }
  }

  public void markServerItemUseCompleted() {
    handActiveLock.lock();
    try {
      if (handActive) {
        serverCompletedItemUseSequence = activeItemUseSequence;
      }
    } finally {
      handActiveLock.unlock();
    }
  }

  public boolean applyClientItemUseFlags(long expectedSequence, boolean usingItem) {
    handActiveLock.lock();
    try {
      if (!handActive || activeItemUseSequence != expectedSequence) {
        return false;
      }
      if (usingItem) {
        clientConfirmedItemUseSequence = expectedSequence;
      } else if (clientConfirmedItemUseSequence == expectedSequence
        || serverCompletedItemUseSequence == expectedSequence
        || SHIELD.equals(activeWireItem) || activeItemType.name().equals("SHIELD")) {
        // LocalPlayer lowers a raised shield on the inactive flag, including when
        // the axe disabled it before the server sent an active flag for this use.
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

  @Nullable
  public ItemStack itemInHand(@Nullable PlayerHand hand) {
    return hand == PlayerHand.OFF_HAND ? offhandItem() : heldItem();
  }

  public boolean usableItemInEitherHand() {
    return ItemProperties.itemUseProfile(user, heldItem(), handSlot()) != null ||
      offhandUseProfile() != null;
  }

  private ItemProperties.ItemUseProfile offhandUseProfile() {
    if (!user.meta().protocol().combatUpdate()) return null;
    if (playerInventory.isKnown(EquipmentSlot.OFF_HAND)) {
      de.jpx3.intave.item.ItemStack stack = playerInventory.equipped(EquipmentSlot.OFF_HAND);
      return stack == null ? null : ItemProperties.clientUseProfile(user, stack);
    }
    return ItemProperties.itemUseProfile(user, offhandItem(), EquipmentSlot.OFF_HAND.inventorySlot(handSlot()));
  }

  public boolean startsUsingOnBlock(PlayerHand hand) {
    if (hand == PlayerHand.OFF_HAND && playerInventory.isKnown(EquipmentSlot.OFF_HAND)) {
      return user.protocolVersion() >= ProtocolMetadata.VER_1_19_4
        && playerInventory.hasEquipped(EquipmentSlot.OFF_HAND, BRUSH);
    }
    return ItemProperties.startsUsingOnBlock(user, itemInHand(hand));
  }

  public boolean usableItemInEitherHandOrHotbar() {
    return !usableItemProfilesInEitherHandOrHotbar().isEmpty();
  }

  public List<ItemProperties.ItemUseProfile> usableItemProfilesInEitherHandOrHotbar() {
    if (player == null) {
      return new ArrayList<>();
    }
    Set<ItemProperties.ItemUseProfile> profiles = new LinkedHashSet<>();
    addItemUseProfile(profiles, heldItem(), handSlot());
    ItemProperties.ItemUseProfile offhand = offhandUseProfile();
    if (offhand != null) profiles.add(offhand);
    for (int i = 0; i < 9; i++) {
      addItemUseProfile(profiles, player.getInventory().getItem(i), i);
    }
    return new ArrayList<>(profiles);
  }

  private void addItemUseProfile(
    Set<? super ItemProperties.ItemUseProfile> profiles, @Nullable ItemStack itemStack, int slot
  ) {
    ItemProperties.ItemUseProfile profile = ItemProperties.itemUseProfile(user, itemStack, slot);
    if (profile != null) {
      profiles.add(profile);
    }
  }

  @Nullable
  public Material offhandItemType() {
    ItemStack item = offhandItem();
    return item == null || item.getAmount() == 0 ? Material.AIR : item.getType();
  }

  public boolean offhandItemPrimary() {
    return offhandUseProfile() != null && !ItemProperties.canItemBeUsed(user, heldItem());
  }

  public boolean activeFoodConsumable() {
    if (activeHand() == PlayerHand.OFF_HAND && playerInventory.isKnown(EquipmentSlot.OFF_HAND)) {
      de.jpx3.intave.item.ItemStack stack = playerInventory.equipped(EquipmentSlot.OFF_HAND);
      return stack != null && ItemProperties.clientFoodConsumable(user, stack);
    }
    return ItemProperties.foodConsumable(user, itemInHand(activeHand()));
  }

  public int handSlot() {
    return playerInventory.selectedHotbarSlot();
  }

  public int fireworkPower() {
    return playerInventory.fireworkPower();
  }

  public void recordPreviousHeldItemForReach(ItemStack item) {
    previousSpearThisTick = item != null && item.getAmount() > 0
      && item.getType().name().endsWith("_SPEAR")
      ? item.clone() : null;
  }

  @Nullable
  public ItemStack previousSpearThisTick() {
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
    ItemProperties.ItemUseProfile profile;
    Material itemType;
    boolean food;
    MinecraftKey wireKey = null;
    if (requestedHand == PlayerHand.OFF_HAND && playerInventory.isKnown(EquipmentSlot.OFF_HAND)) {
      de.jpx3.intave.item.ItemStack stack = playerInventory.equipped(EquipmentSlot.OFF_HAND);
      if (stack == null) return false;
      profile = ItemProperties.clientUseProfile(user, stack);
      if (profile == null) return false;
      wireKey = stack.type();
      itemType = stack.bukkitMaterial().orElse(Material.AIR);
      food = ItemProperties.clientFoodConsumable(user, stack);
    } else {
      ItemStack stack = itemInHand(requestedHand);
      profile = ItemProperties.itemUseProfile(user, stack, requestedHand.equipmentSlot().inventorySlot(handSlot()));
      if (profile == null) return false;
      itemType = stack.getType();
      food = ItemProperties.foodConsumable(user, stack);
    }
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
      && handActive() && slotSwitchData != null && releaseItemNextTick) {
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
    activateHand(requestedHand, itemType, wireKey, food, profile);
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
      releaseItemNextTick = false;
      releaseItemType = Material.AIR;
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

  public void deactivateHand() {
    deactivateHand(true);
  }

  public void deactivateHandFromServer() {
    deactivateHand(false);
  }

  private void deactivateHand(boolean trackRelease) {
    handActiveLock.lock();
    try {
      deactivateHandAtTickEnd = false;
      User user = UserRepository.userOf(player);
      MovementMetadata movement = user.meta().movement();
      movement.setLegacyItemUseSlotSwitchPending(false);
      movement.setLegacyItemUseReleaseUncertain(false);
      movement.setLegacyItemUseForcedReleaseApplied(false);
      if (!handActive) {
        activeHand = null;
        activeItemAllowsSprinting = false;
        activeItemUseSpeedMultiplier = 0.2F;
        return;
      }
      int riptide = Math.max(riptideLevel(heldItem()), offhandRiptideLevel());
      if (riptide > 0) {
        movement.activeTick(RIPTIDE_SPIN);
        movement.highestLocalRiptideLevel = Math.max(movement.highestLocalRiptideLevel, riptide);
        movement.onGroundWithRiptide = movement.onGround;
      }
      this.handActive = false;
      this.activeItemUseSequence++;
      this.clientConfirmedItemUseSequence = -1;
      this.serverCompletedItemUseSequence = -1;
      this.pastItemUsageTransition = 0;
      this.handActiveTicks = 0;
      if (trackRelease) {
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
    } finally {
      handActiveLock.unlock();
    }
  }

  public Material activeItemType() {
    return activeItemType;
  }

  private int offhandRiptideLevel() {
    if (playerInventory.isKnown(EquipmentSlot.OFF_HAND)) {
      de.jpx3.intave.item.ItemStack stack = playerInventory.equipped(EquipmentSlot.OFF_HAND);
      return stack == null ? 0 : stack.riptideLevel();
    }
    return riptideLevel(offhandItem());
  }

  private static int riptideLevel(@Nullable ItemStack stack) {
    return stack != null && Enchantments.tridentRiptideEnchanted(stack) ? Enchantments.resolveRiptideModifier(stack) : 0;
  }

  public void releaseItemNextTick() {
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
    releaseItemNextTick = false;
    releaseItemType = Material.AIR;
    deactivateHandAtTickEnd = true;
    return scheduledItemType;
  }

  public void updateSlotSwitch() {
    if (slotSwitchData != null) {
      int slot = slotSwitchData.slot();
      ItemStack item = slotSwitchData.item();

      if (user.meta().protocol().combatUpdate()) {
        setHeldItemSlot(slot);
        pastHotBarSlotChange = 0;
        slotSwitchData = null;
        return;
      }

      boolean primaryItemUsable = ItemProperties.canItemBeUsed(user, item);
      boolean offhandItemUsage = offhandUseProfile() != null;
      if ((!primaryItemUsable && !offhandItemUsage) || !handActive()) {
        deactivateHand();
      }
      setHeldItemSlot(slot);
      pastHotBarSlotChange = 0;
      slotSwitchData = null;
    }
  }

  public void setHeldItemSlot(int slot) {
    if (!playerInventory.selectHotbarSlot(slot)) return;
    slotSwitchData = null; // A later selection supersedes the pending switch.
    if (user != null && user.receives(MessageChannel.DEBUG_INVENTORY)) {
      user.sendMessage(IntavePlugin.prefix() + DEBUG_LABEL + "Selected hotbar #" + slot);
    }
  }

  public void receiveHeldItemSlot(int slot, @Nullable ItemStack item) {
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
    boolean keepsUsingSameItem = user.protocolVersion() >= ProtocolMetadata.VER_1_14
      && item != null && item.getAmount() > 0 && item.getType() == activeItemType;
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
          activeItemType,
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
    slotSwitchData = new SlotSwitchData(slot, item);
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
      activeHand = PlayerHand.MAIN_HAND;
      activeItemType = interrupted.itemType;
      activeWireItem = null;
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
    this.activeHand = activeHand;
    de.jpx3.intave.item.ItemStack offhand = handActive && activeHand == PlayerHand.OFF_HAND
      ? playerInventory.equipped(EquipmentSlot.OFF_HAND) : null;
    this.activeWireItem = offhand == null ? null : offhand.type();
    this.handActiveTicks = handActiveTicks;
    this.pastHandActiveTicks = pastHandActiveTicks;
    this.pastItemUsageTransition = pastItemUsageTransition;
    this.inventoryOpen = inventoryOpen;
    this.activeItemType = activeItemType;
    this.foodItem = foodItem;
    this.releaseItemNextTick = releaseItemNextTick;
    this.releaseItemType = releaseItemType;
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
    if (ItemProperties.canChargeCrossbow(user, heldItem())) return true;
    if (playerInventory.isKnown(EquipmentSlot.OFF_HAND)) {
      de.jpx3.intave.item.ItemStack stack = playerInventory.equipped(EquipmentSlot.OFF_HAND);
      return stack != null && ItemProperties.clientCrossbowChargeable(user, stack);
    }
    return ItemProperties.canChargeCrossbow(user, offhandItem());
  }

  public static class SlotSwitchData {
    private final int slot;
    private final ItemStack stack;

    public SlotSwitchData(int slot, ItemStack stack) {
      this.slot = slot;
      this.stack = stack;
    }

    public int slot() {
      return slot;
    }

    public ItemStack item() {
      return stack;
    }
  }

  private static final class InterruptedItemUse {
    private final int slot;
    private final Material itemType;
    private final boolean allowsSprinting;
    private final float speedMultiplier;
    private final boolean foodItem;
    private final int handActiveTicks;
    private final int pastItemUsageTransition;

    private InterruptedItemUse(
      int slot,
      Material itemType,
      boolean allowsSprinting,
      float speedMultiplier,
      boolean foodItem,
      int handActiveTicks,
      int pastItemUsageTransition
    ) {
      this.slot = slot;
      this.itemType = itemType;
      this.allowsSprinting = allowsSprinting;
      this.speedMultiplier = speedMultiplier;
      this.foodItem = foodItem;
      this.handActiveTicks = handActiveTicks;
      this.pastItemUsageTransition = pastItemUsageTransition;
    }
  }
}

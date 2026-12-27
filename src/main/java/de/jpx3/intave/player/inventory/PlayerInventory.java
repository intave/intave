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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.item.ItemEnchantments;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.item.ItemStack.AttackRange;
import de.jpx3.intave.item.Itemlike;
import de.jpx3.intave.packet.contract.immutable.HashedWindowClickPacket;
import de.jpx3.intave.packet.contract.immutable.WindowClickHeaderPacket;
import de.jpx3.intave.packet.contract.immutable.WindowClickPacket;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.WindowClickType;

import java.util.*;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

public final class PlayerInventory {
	private static final EquipmentSlot[] ARMOR_SLOTS = {EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD};
	private static final MinecraftKey DEPTH_STRIDER = MinecraftKey.withDefaultNamespace("depth_strider");
	private static final MinecraftKey AQUA_AFFINITY = MinecraftKey.withDefaultNamespace("aqua_affinity");
	private static final MinecraftKey SOUL_SPEED = MinecraftKey.withDefaultNamespace("soul_speed");
	private static final MinecraftKey SWIFT_SNEAK = MinecraftKey.withDefaultNamespace("swift_sneak");
	private static final MinecraftKey ARROW = MinecraftKey.withDefaultNamespace("arrow");
	private static final MinecraftKey SHIELD = MinecraftKey.withDefaultNamespace("shield");
	private static final MinecraftKey TIPPED_ARROW = MinecraftKey.withDefaultNamespace("tipped_arrow");
	private static final MinecraftKey SPECTRAL_ARROW = MinecraftKey.withDefaultNamespace("spectral_arrow");
	private static final MinecraftKey FIREWORK_ROCKET = MinecraftKey.withDefaultNamespace("firework_rocket");
	private final Slot[] player = new Slot[43];
	private int selectedHotbarSlot;
	private final Menu personal;
	private Menu sentMenu, visibleMenu;
	private long sequence;
	private long pendingMainHandEquipment;
	private long visibleMenuOrder;
	private final Map<MinecraftKey, Cooldown> cooldowns = new HashMap<>();
	private final LongSupplier nanoTime;

	public PlayerInventory() {
		this(System::nanoTime);
	}

	PlayerInventory(LongSupplier nanoTime) {
		this.nanoTime = nanoTime;
		Arrays.setAll(player, Slot::new);
		personal = new Menu(this, player);
		sentMenu = visibleMenu = personal;
	}

	public synchronized @Nullable ItemStack item(int inventorySlot) {
		return copyItem(Slot.at(player, inventorySlot));
	}

	public synchronized BooleanSupplier updateHandEquipment(PlayerHand hand, @Nullable ItemStack item) {
		long order = ++sequence;
		ItemStack replacement = copy(item);
		// OFF_HAND has a fixed address. MAIN_HAND targets the selected slot when the client applies the packet.
		if (hand == PlayerHand.OFF_HAND) equipmentSlot(EquipmentSlot.OFF_HAND).expectUpdate(order, replacement);
		else pendingMainHandEquipment = order;
		return () -> {
			synchronized (this) {
				if (pendingMainHandEquipment == order) pendingMainHandEquipment = 0;
				return equipmentSlot(hand.equipmentSlot()).setItem(order, replacement);
			}
		};
	}

	public synchronized int selectedHotbarSlot() {
		return selectedHotbarSlot;
	}

	public synchronized void setCooldown(MinecraftKey group, int duration) {
		if (duration > 0) cooldowns.put(group, new Cooldown(duration, false));
		else cooldowns.remove(group);
	}

	public synchronized void predictHornCooldown(ItemStack stack, boolean sendsClientTickEnd) {
		int duration = stack.goatHornCooldownTicks();
		if (duration > 0) cooldowns.put(stack.cooldownGroup(), new Cooldown(duration, !sendsClientTickEnd));
	}

	public synchronized void tickCooldowns() {
		if (cooldowns.isEmpty()) return;
		Iterator<Cooldown> entries = cooldowns.values().iterator();
		while (entries.hasNext()) {
			Cooldown cooldown = entries.next();
			if (--cooldown.ticks == 0 || cooldown.remaining() == 0) entries.remove();
		}
	}

	public synchronized Map<MinecraftKey, Integer> cooldownSnapshot() {
		if (cooldowns.isEmpty()) return Collections.emptyMap();
		Map<MinecraftKey, Integer> snapshot = new HashMap<>();
		cooldowns.forEach((group, cooldown) -> {
			int ticks = cooldown.remaining();
			if (ticks > 0) snapshot.put(group, ticks);
		});
		return snapshot;
	}

	public synchronized void restoreCooldowns(Map<MinecraftKey, Integer> snapshot) {
		cooldowns.clear();
		snapshot.forEach(this::setCooldown);
	}

	public synchronized boolean shieldOnCooldown(int inventorySlot) {
		if (cooldowns.isEmpty()) return false;
		Slot slot = Slot.at(player, inventorySlot);
		ItemStack stack = slot == null ? null : slot.item();
		MinecraftKey group = stack != null && SHIELD.equals(stack.type()) ? stack.cooldownGroup() : SHIELD;
		return onCooldown(group);
	}

	public synchronized boolean onCooldown(ItemStack stack) {
		return !cooldowns.isEmpty() && onCooldown(stack.cooldownGroup());
	}

	private boolean onCooldown(MinecraftKey group) {
		Cooldown cooldown = cooldowns.get(group);
		return cooldown != null && cooldown.remaining() > 0;
	}

	// Before 1.21.2 stationary clients can omit movement ticks. A refused horn use
	// has no server cooldown reset, so cap only that local prediction by elapsed time.
	private final class Cooldown {
		private static final long NANOS_PER_TICK = 50_000_000L;
		private int ticks;
		private final boolean estimateIdleTicks;
		private final long deadline;

		private Cooldown(int ticks, boolean estimateIdleTicks) {
			this.ticks = ticks;
			this.estimateIdleTicks = estimateIdleTicks;
			this.deadline = estimateIdleTicks ? nanoTime.getAsLong() + ticks * NANOS_PER_TICK : 0;
		}

		private int remaining() {
			if (!estimateIdleTicks) return ticks;
			long nanos = deadline - nanoTime.getAsLong();
			return nanos <= 0 ? 0 : (int) Math.min(ticks, 1 + (nanos - 1) / NANOS_PER_TICK);
		}
	}

	public synchronized boolean selectHotbarSlot(int slot) {
		if (slot < 0 || slot >= 9 || slot == selectedHotbarSlot) return false;
		selectedHotbarSlot = slot;
		return true;
	}

	private Slot equipmentSlot(EquipmentSlot slot) {
		return player[slot.inventorySlot(selectedHotbarSlot)];
	}

	public synchronized @Nullable ItemStack equipped(EquipmentSlot slot) {
		return copyItem(equipmentSlot(slot));
	}

	public synchronized boolean predictElytraEquip(int protocol, PlayerHand hand, boolean creative, boolean infiniteMaterials) {
		Slot source = equipmentSlot(hand.equipmentSlot());
		ItemStack held = source.item();
		if (held == null) return false;
		EquipmentSlot slot = held.elytraEquipSlotOnUse(protocol);
		if (slot == null || onCooldown(held)) return false;
		Slot target = equipmentSlot(slot);
		if (!target.canSwapEquipment(protocol, held, creative)) return false;
		ItemStack worn = target.item();
		if (protocol >= 768 && held.amount() > 1) {
			// Equippable consumes one and returns the displaced stack through Inventory.add.
			ItemStack remainder = infiniteMaterials ? held : held.copyWithAmount(held.amount() - 1);
			replacePair(source, remainder, target, held.copyWithAmount(1), null);
			if (worn != null) returnDisplacedEquipment(worn);
			return true;
		}
		boolean keepHeld = protocol >= 766 && creative && worn == null;
		return replacePair(source, keepHeld ? held.copy() : worn, target, held, null);
	}

	private void returnDisplacedEquipment(ItemStack worn) {
		int remaining = worn.amount();
		int limit = Math.min(99, worn.maxStackSize());
		if (limit <= 0) return;
		long order = ++sequence;
		if (worn.isDamaged()) {
			// Inventory.add places damaged equipment directly in the first free slot.
			limit = remaining;
		} else if (limit > 1) {
			// Inventory.getSlotWithRemainingSpace prefers the selected slot, then the offhand.
			remaining = equipmentSlot(EquipmentSlot.MAIN_HAND).merge(order, worn, remaining, limit);
			remaining = equipmentSlot(EquipmentSlot.OFF_HAND).merge(order, worn, remaining, limit);
			for (int i = 0; i < 36 && remaining > 0; i++) {
				if (i != selectedHotbarSlot) remaining = player[i].merge(order, worn, remaining, limit);
			}
		}
		// Vanilla drops any remainder that does not fit.
		for (int i = 0; i < 36 && remaining > 0; i++) {
			if (!player[i].isKnown()) return;
			if (!player[i].isKnownEmpty()) continue;
			int count = Math.min(remaining, limit);
			player[i].setItem(order, worn.copyWithAmount(count));
			remaining -= count;
		}
	}

	public synchronized boolean hasEquipped(EquipmentSlot slot, MinecraftKey itemType) {
		ItemStack item = equipmentSlot(slot).item();
		return item != null && itemType.equals(item.type());
	}

	public synchronized boolean isKnown(EquipmentSlot slot) {
		return equipmentSlot(slot).isKnown();
	}

	public synchronized boolean isKnownEmpty(EquipmentSlot slot) {
		return equipmentSlot(slot).isKnownEmpty();
	}

	public synchronized boolean hasCertainMainHand() {
		return pendingMainHandEquipment == 0 && equipmentSlot(EquipmentSlot.MAIN_HAND).isCertain();
	}

	/** Keep the last acknowledged count while the item and its components are certain. */
	public synchronized @Nullable ItemStack interactionItem(PlayerHand hand) {
		return copy(certainHandItem(hand));
	}

	public synchronized boolean holdsConfirmedItem(MinecraftKey type) {
		ItemStack mainHand = certainHandItem(PlayerHand.MAIN_HAND);
		if (mainHand != null && type.equals(mainHand.type())) {
			return true;
		}
		ItemStack offHand = certainHandItem(PlayerHand.OFF_HAND);
		return offHand != null && type.equals(offHand.type());
	}

	private @Nullable ItemStack certainHandItem(PlayerHand hand) {
		if (hand == PlayerHand.MAIN_HAND && pendingMainHandEquipment != 0) {
			return null;
		}
		Slot slot = equipmentSlot(hand.equipmentSlot());
		return slot.hasCertainItem() ? slot.item() : null;
	}

	/** Null while the hand is unknown or changing. A known empty hand has no enchantments. */
	public synchronized @Nullable ItemEnchantments mainHandEnchantments() {
		return hasCertainMainHand() ? equipmentSlot(EquipmentSlot.MAIN_HAND).appliedEnchantments() : null;
	}

	public synchronized boolean hasStandardAttackRange() {
		if (pendingMainHandEquipment != 0) return false;
		Slot mainHand = equipmentSlot(EquipmentSlot.MAIN_HAND);
		return mainHand.isCertain() && (mainHand.item() == null || !mainHand.item().hasAttackRange());
	}

	public synchronized @Nullable AttackRange mainHandAttackRange() {
		Slot slot = equipmentSlot(EquipmentSlot.MAIN_HAND);
		if (pendingMainHandEquipment != 0 || !slot.hasCertainAttackRange()) return null;
		ItemStack hand = slot.item();
		return hand == null ? AttackRange.STANDARD : hand.attackRange();
	}

	public synchronized @Nullable AttackRange mainHandSpearRange() {
		ItemStack hand = equipmentSlot(EquipmentSlot.MAIN_HAND).item();
		return hand != null && hand.vanillaSpear() && hand.hasAttackRange() ? mainHandAttackRange() : null;
	}

	public synchronized float minimumStabCharge() {
		if (pendingMainHandEquipment != 0) return 0;
		Slot hand = equipmentSlot(EquipmentSlot.MAIN_HAND);
		return hand.isCertain() && hand.item() != null ? hand.item().minimumStabCharge() : 0;
	}

	public synchronized boolean isKnown(int inventorySlot) {
		Slot slot = Slot.at(player, inventorySlot);
		return slot != null && slot.isKnown();
	}

	public synchronized boolean isKnownEmpty(int inventorySlot) {
		Slot slot = Slot.at(player, inventorySlot);
		return slot != null && slot.isKnownEmpty();
	}

	public synchronized int firstKnownEmptyStorageSlot() {
		for (int i = 0; i < 36; i++) {
			if (player[i].isCertain() && player[i].item() == null) return i;
		}
		return -1;
	}

	public synchronized int depthStriderLevel() {
		int level = 0;
		for (EquipmentSlot slot : ARMOR_SLOTS) {
			level = Math.max(level, equipmentSlot(slot).enchantmentLevel(DEPTH_STRIDER));
		}
		return level;
	}

	public synchronized boolean mayHaveAquaAffinity() {
		for (EquipmentSlot slot : ARMOR_SLOTS) {
			Slot armor = equipmentSlot(slot);
			if (!armor.isCertain() || armor.enchantmentLevel(AQUA_AFFINITY) > 0) return true;
		}
		return false;
	}

	public synchronized int soulSpeedLevel() {
		return equipmentSlot(EquipmentSlot.FEET).enchantmentLevel(SOUL_SPEED);
	}

	public synchronized int swiftSneakLevel() {
		return equipmentSlot(EquipmentSlot.LEGS).enchantmentLevel(SWIFT_SNEAK);
	}

	public synchronized int fireworkPower() {
		ItemStack main = equipmentSlot(EquipmentSlot.MAIN_HAND).item();
		int power = main == null ? 0 : main.fireworkPower();
		if (power > 0) {
			return power;
		}
		ItemStack offhand = equipmentSlot(EquipmentSlot.OFF_HAND).item();
		return offhand == null ? 1 : Math.max(1, offhand.fireworkPower());
	}

	public synchronized boolean hasProjectile(int protocol, boolean crossbow) {
		if (crossbow && protocol >= 477 && (hasEquipped(EquipmentSlot.MAIN_HAND, FIREWORK_ROCKET)
			|| hasEquipped(EquipmentSlot.OFF_HAND, FIREWORK_ROCKET))) {
			return true;
		}
		// 1.8 searches only mainInventory. Later clients also visit the equipment slots.
		int size = protocol < 107 ? 36 : slotCount(protocol);
		for (int i = 0; i < size; i++) {
			ItemStack item = player[i].item();
			if (item == null) {
				continue;
			}
			MinecraftKey type = item.type();
			if (ARROW.equals(type) || protocol >= 107 && (TIPPED_ARROW.equals(type) || SPECTRAL_ARROW.equals(type))) {
				return true;
			}
		}
		return false;
	}

	public synchronized Map<String, String> applyWithDebug(Runnable update) {
		Map<String, String> before = slotDescriptions();
		update.run();
		Map<String, String> after = slotDescriptions();
		after.entrySet().removeAll(before.entrySet());
		return after;
	}

	private Map<String, String> slotDescriptions() {
		Map<String, String> slots = new LinkedHashMap<>();
		slots.put("Window", Integer.toString(visibleMenu.id));
		slots.put("Cursor", visibleMenu.cursor.describe());
		for (int i = 0; i < 36; i++) {
			slots.put((i < 9 ? "Hotbar #" : "Storage #") + i, player[i].describe());
		}
		for (EquipmentSlot equipment : EquipmentSlot.values()) {
			if (equipment == EquipmentSlot.MAIN_HAND) {
				continue;
			}
			Slot slot = equipmentSlot(equipment);
			String name = equipment.name();
			String label = name.charAt(0) + name.substring(1).toLowerCase(Locale.ROOT).replace('_', ' ');
			slots.put(label + " #" + slot.inventoryIndex, slot.describe());
		}
		for (int i = 0; i < visibleMenu.slots().length; i++) {
			Slot slot = visibleMenu.slots()[i];
			if (slot.inventoryIndex < 0) {
				slots.put("Window " + visibleMenu.id + " #" + i, slot.describe());
			}
		}
		return slots;
	}

	public synchronized @Nullable ItemStack menuItem(int container, int index) {
		Menu view = container == 0 ? personal : visibleMenu;
		return copyItem(view.slot(container, index));
	}

	public synchronized int sentMenuId() {
		return sentMenu.id;
	}

	/** A click for a closed menu or an invalid slot is discarded before server click handling. */
	public synchronized boolean acceptsMenuClick(int protocol, int container, int slot) {
		return sentMenu.id == container && (slot == -999 || sentMenu.validSlot(protocol, slot));
	}

	public synchronized boolean hasEquipped(BiPredicate<EquipmentSlot, ItemStack> predicate) {
		for (EquipmentSlot slot : EquipmentSlot.values()) {
			ItemStack item = equipped(slot);
			if (item != null && predicate.test(slot, item)) {
				return true;
			}
		}
		return false;
	}

	/** Subsequent packets address this menu as soon as its open packet is sent. */
	public synchronized Menu recordMenuOpen(int container, MinecraftKey type) {
		Slot[] slots = container == 0 ? personal.slots() : new Slot[0];
		Slot cursor = container == 0 ? personal.cursor : new Slot();
		sentMenu = new Menu(this, container, type, ++sequence, slots, cursor);
		return sentMenu;
	}

	public synchronized Runnable closeMenu(int container) {
		boolean closesSentMenu = sentMenu.id == container;
		if (!closesSentMenu && container != visibleMenu.id) {
			return () -> {};
		}
		if (closesSentMenu) {
			sentMenu = personal;
		}
		long order = ++sequence;
		return onAcknowledgement(() -> {
			if (closesSentMenu || visibleMenu.id == container) {
				if (confirmMenu(order, personal)) {
					personal.resetDragThrough(order);
				}
			}
			personal.cursor.setItem(order, null);
		});
	}

	/** Apply the update under the inventory lock when the client acknowledges its packet. */
	private Runnable onAcknowledgement(Runnable update) {
		return () -> {
			synchronized (this) {
				update.run();
			}
		};
	}

	synchronized boolean confirmMenu(long order, Menu view) {
		if (order >= visibleMenuOrder) {
			if (visibleMenu != view) {
				visibleMenu.resetDrag();
			}
			visibleMenuOrder = order;
			visibleMenu = view;
		}
		return visibleMenu == view;
	}

	/** Resolve addresses at send time. Install their values when the client acknowledges this packet. */
	public synchronized @Nullable Runnable update(int protocol, int container, boolean full,
			Map<Integer, ItemStack> contents, boolean hasCursor, @Nullable ItemStack carried) {
		Menu view = container == 0 ? personal : sentMenu;
		if ((container == -2 && protocol < 107) || (container > 0 && container != view.id)) {
			return null;
		}
		if (container > 0 && full) {
			view.layout(contents.size(), player);
		}
		Map<Slot, ItemStack> updates = new HashMap<>();
		contents.forEach((index, stack) -> {
			// Until 1.21.2 only hotbar SET_SLOT packets for window zero apply inside another menu.
			int lastHotbarSlot = protocol >= 755 ? 45 : 44;
			if (container == 0 && !full && sentMenu.id != 0 && protocol < 768 && (index < 36 || index > lastHotbarSlot)) {
				return;
			}
			Slot slot = container == -2 ? Slot.at(player, index) : view.slot(container, index);
			if (container == -2 && index >= slotCount(protocol) || container == 0 && index == 45 && protocol < 107) {
				return;
			}
			if (slot != null) {
				updates.put(slot, copy(stack));
			}
		});
		if (hasCursor) {
			updates.put(view.cursor, copy(carried));
		}
		if (updates.isEmpty()) {
			return null;
		}
		long order = ++sequence;
		updates.forEach((slot, stack) -> slot.expectUpdate(order, stack));
		return onAcknowledgement(() -> {
			if (container > 0) {
				confirmMenu(order, view);
			}
			updates.forEach((slot, stack) -> slot.setItem(order, stack));
		});
	}

	/** SET_CURSOR_ITEM acts on the current menu unless the client is showing its creative inventory. */
	public synchronized Runnable updateCursor(@Nullable ItemStack carried, BooleanSupplier canOpenCreativeInventory) {
		Menu view = sentMenu;
		ItemStack item = copy(carried);
		long order = ++sequence;
		view.cursor.expectUpdate(order);
		return onAcknowledgement(() -> {
			// Opening the personal creative screen sends no packet. Its cursor can also change locally.
			if (view.id == 0 && canOpenCreativeInventory.getAsBoolean()) {
				view.cursor.invalidate(order);
			} else {
				view.cursor.setItem(order, item);
			}
		});
	}

	public synchronized Runnable respawn() {
		sentMenu = personal;
		long order = ++sequence;
		return onAcknowledgement(() -> {
			cooldowns.clear();
			if (confirmMenu(order, personal)) {
				personal.resetDragThrough(order);
			}
			for (Slot slot : player) {
				slot.invalidate(order);
			}
			for (int i = 0; i < 5; i++) {
				personal.slots()[i].invalidate(order);
			}
			personal.cursor.setItem(order, null);
		});
	}

	public synchronized void creativeEdit(int protocol, int menuSlot) {
		int lastEditableSlot = protocol < 107 ? 44 : 45;
		if (menuSlot >= 1 && menuSlot <= lastEditableSlot) {
			forget(personal.slot(0, menuSlot));
		}
	}

	public synchronized void drop(boolean entireStack) {
		Slot slot = equipmentSlot(EquipmentSlot.MAIN_HAND);
		ItemStack stack = slot.item();
		if (stack == null && slot.isCertain()) return;
		if (slot.isKnown() && stack != null) {
			slot.setItem(++sequence, entireStack || stack.amount() == 1 ? null : stack.copyWithAmount(stack.amount() - 1));
		} else {
			forget(slot);
		}
	}

	/** Reconstruct simple moves from our own stacks. A reported item never supplies component values. */
	public synchronized void click(int protocol, WindowClickHeaderPacket click, boolean cancelled, boolean infiniteMaterials) {
		int container = click.containerId();
		if (visibleMenu.id == container) {
			// While an ID is being reused, either layout could have produced the click.
			boolean reused = sentMenu != visibleMenu && sentMenu.id == container;
			applyClick(protocol, visibleMenu, click, !cancelled && !reused, infiniteMaterials);
			if (reused) {
				applyClick(protocol, sentMenu, click, false, infiniteMaterials);
			}
		} else if (sentMenu.id == container) {
			applyClick(protocol, sentMenu, click, false, infiniteMaterials);
		}
	}

	private void applyClick(int protocol, Menu view, WindowClickHeaderPacket click, boolean allowPrediction, boolean infiniteMaterials) {
		Slot cursor = view.cursor;
		Slot clicked = view.slot(view.id, click.slot());
		WindowClickType type = click.clickType();
		if (type == WindowClickType.QUICK_CRAFT) {
			view.drag(protocol, click.slot(), click.button(), infiniteMaterials, ++sequence);
			return;
		}
		if (view.resetDrag()) {
			return;
		}
		if (type == WindowClickType.PICKUP_ALL) {
			view.collect(protocol, click.slot(), click.button(), infiniteMaterials, ++sequence);
			return;
		}
		if (clicked == null && click.slot() != -999) {
			return;
		}
		int button = click.button();
		if ((type == WindowClickType.PICKUP || type == WindowClickType.QUICK_MOVE || type == WindowClickType.THROW)
			&& (button < 0 || button > 1)) {
			return;
		}
		if (type == WindowClickType.SWAP && swapSlot(button) == null) {
			return;
		}
		if (clicked == null) {
			// Outside the menu, pickup and shift-click can only drop from the cursor.
			if (type == WindowClickType.PICKUP || type == WindowClickType.QUICK_MOVE) {
				forget(cursor);
			}
			return;
		}
		if (type == WindowClickType.CLONE) {
			forget(cursor);
			return;
		}
		Map<Slot, Itemlike> reported = reportedChanges(view, click);
		boolean playerOrChestSlot = clicked.inventoryIndex >= 0 || view.isChest();
		// Crafting results and workstation slots have menu-specific pickup and placement rules.
		if (allowPrediction && playerOrChestSlot && clicked.isKnown() && clicked.canRemove()
			&& predict(view, click, clicked, reported)) {
			return;
		}
		boolean shiftClick = type == WindowClickType.QUICK_MOVE;
		if (shiftClick && playerOrChestSlot && reported != null && clicked.item() != null) {
			forget(quickMoveTarget(view, clicked, true));
		}
		forget(clicked);
		if (type == WindowClickType.PICKUP) {
			forget(cursor);
		}
		if (type == WindowClickType.SWAP) {
			forget(swapSlot(button));
		}

		if (!shiftClick) {
			if (reported == null) {
				return;
			}
			if (playerOrChestSlot && (type != WindowClickType.SWAP || !clicked.isArmorSlot())) {
				return;
			}
		}
		// Legacy shift-clicks have no changed-slot list. Only empty equipment can be an auto-equip destination.
		Iterable<Slot> candidates = reported == null ? Arrays.asList(view.slots()) : reported.keySet();
		for (Slot slot : candidates) {
			if (slot == null || slot == clicked || slot == cursor) {
				continue;
			}
			if (slot.inventoryIndex < 36 || shiftClick && slot.item() == null) {
				forget(slot);
			}
		}
	}

	private @Nullable Map<Slot, Itemlike> reportedChanges(Menu view, WindowClickHeaderPacket click) {
		Map<Integer, ? extends Itemlike> changed;
		Itemlike carried;
		if (click instanceof HashedWindowClickPacket) {
			HashedWindowClickPacket packet = (HashedWindowClickPacket) click;
			changed = packet.hashedItemMap();
			carried = packet.hashedCarriedItem();
		} else if (click instanceof WindowClickPacket && ((WindowClickPacket) click).hasSlotPredictions()) {
			WindowClickPacket packet = (WindowClickPacket) click;
			changed = packet.itemMap();
			carried = packet.carriedItem();
		} else {
			return null;
		}
		if (changed == null) {
			return null;
		}
		Map<Slot, Itemlike> reported = new HashMap<>();
		changed.forEach((index, stack) -> {
			reported.put(view.slot(view.id, index), stack);
		});
		if (click.clickType() == WindowClickType.PICKUP) {
			reported.put(view.cursor, carried);
		}
		return reported;
	}

	private boolean predict(Menu view, WindowClickHeaderPacket click, Slot clicked, @Nullable Map<Slot, Itemlike> reported) {
		int button = click.button();
		switch (click.clickType()) {
			case PICKUP:
				return predictPickup(view, click, clicked, reported);
			case SWAP:
				Slot other = swapSlot(button);
				return (clicked.inventoryIndex >= 0 || reported != null) && other != null && other.isKnown() && swap(clicked, other, reported);
			case QUICK_MOVE:
				if (clicked.item() == null) {
					return false;
				}
				Slot target = quickMoveTarget(view, clicked, reported != null);
				return target != null && target.isKnown() && target.item() == null && move(clicked, target, clicked.item().amount(), reported);
			default:
				return false;
		}
	}

	private boolean predictPickup(Menu view, WindowClickHeaderPacket click, Slot clicked, @Nullable Map<Slot, Itemlike> reported) {
		Slot cursor = view.cursor;
		int button = click.button();
		if (!cursor.isKnown()) {
			return false;
		}
		if (clicked.inventoryIndex < 0 && reported == null && !canPredictChestPickup(view, click, clicked)) {
			return false;
		}

		ItemStack carried = cursor.item();
		ItemStack stack = clicked.item();
		if (carried == null) {
			if (stack == null) {
				return reported == null || reported.size() == 1 && reported.get(cursor) == null;
			}
			int count = button == 0 ? stack.amount() : stack.amount() - stack.amount() / 2;
			return move(clicked, cursor, count, reported);
		}
		if (stack == null) {
			int count = button == 0 ? carried.amount() : 1;
			return clicked.accepts(carried) && move(cursor, clicked, count, reported);
		}
		// An armor slot swaps distinct, non-stackable equipment even when only durability differs.
		boolean equipmentSwap = clicked.isArmorSlot() && stack.maxStackSize() == 1
			&& carried.maxStackSize() == 1 && !stack.mayStackWith(carried);
		return (!stack.type().equals(carried.type()) || equipmentSwap) && swap(clicked, cursor, reported);
	}

	private boolean canPredictChestPickup(Menu view, WindowClickHeaderPacket click, Slot clicked) {
		if (!(click instanceof WindowClickPacket)) {
			return false;
		}
		// Legacy PICKUP reports the original slot stack. Move the item we observed from the server.
		WindowClickPacket legacy = (WindowClickPacket) click;
		ItemStack carried = view.cursor.item();
		return legacy.hasClickedItem() && reportMatches(legacy.clickedItem(), clicked.item())
			&& (carried == null || carried.amount() <= 64);
	}

	private @Nullable Slot quickMoveTarget(Menu view, Slot clicked, boolean hasPredictions) {
		if (view.id == 0 && clicked.inventoryIndex < 36) {
			EquipmentSlot preferred = clicked.item().equipmentSlot();
			if (preferred != null && preferred != EquipmentSlot.MAIN_HAND && preferred != EquipmentSlot.BODY && preferred != EquipmentSlot.SADDLE) {
				Slot equipment = equipmentSlot(preferred);
				if (!equipment.isKnown()) {
					return null;
				}
				if (equipment.item() == null) {
					return equipment;
				}
			}
		}
		return hasPredictions ? view.quickMoveDestination(clicked) : null;
	}

	private @Nullable Slot swapSlot(int button) {
		return (button >= 0 && button < 9 || button == 40) ? player[button] : null;
	}

	private boolean move(Slot from, Slot to, int count, @Nullable Map<Slot, Itemlike> reported) {
		if (to.isArmorSlot()) {
			count = Math.min(1, count);
		}
		ItemStack stack = from.item();
		ItemStack remainder = count == stack.amount() ? null : stack.copyWithAmount(stack.amount() - count);
		return replacePair(from, remainder, to, stack.copyWithAmount(count), reported);
	}

	private boolean swap(Slot a, Slot b, @Nullable Map<Slot, Itemlike> reported) {
		return a != b && a.accepts(b.item()) && b.accepts(a.item())
			&& (!a.isArmorSlot() || b.item() == null || b.item().amount() == 1)
			&& replacePair(a, b.item(), b, a.item(), reported);
	}

	private boolean replacePair(Slot a, @Nullable ItemStack newA, Slot b, @Nullable ItemStack newB,
			@Nullable Map<Slot, Itemlike> reported) {
		if (reported != null && (reported.size() != 2 || !reported.containsKey(a) || !reported.containsKey(b)
			|| !reportMatches(reported.get(a), newA) || !reportMatches(reported.get(b), newB))) {
			return false;
		}
		long order = ++sequence;
		a.setItem(order, newA);
		b.setItem(order, newB);
		return true;
	}

	private static boolean reportMatches(@Nullable Itemlike reported, @Nullable ItemStack expected) {
		return reported == null ? expected == null
			: expected != null && expected.amount() == reported.amount() && expected.type().equals(reported.type());
	}

	private void forget(@Nullable Slot slot) {
		if (slot != null) {
			slot.invalidate(++sequence);
		}
	}

	/** Raw player-inventory indices. Present null entries are known empty, absent entries are unknown. */
	public synchronized Map<Integer, ItemStack> contents() {
		Map<Integer, ItemStack> result = new LinkedHashMap<>();
		for (int i = 0; i < player.length; i++) {
			if (player[i].isKnown()) {
				result.put(i, copy(player[i].item()));
			}
		}
		return result;
	}

	/** Personal inventory screen slots, plus the active cursor at -1. Absent slots are unknown. */
	public synchronized Map<Integer, ItemStack> personalMenuContents() {
		Map<Integer, ItemStack> result = new LinkedHashMap<>();
		if (visibleMenu.cursor.isKnown()) result.put(-1, copy(visibleMenu.cursor.item()));
		Slot[] slots = personal.slots();
		for (int i = 0; i < slots.length; i++) {
			if (slots[i].isKnown()) result.put(i, copy(slots[i].item()));
		}
		return result;
	}

	public synchronized void restoreContents(Map<Integer, ItemStack> contents) {
		visibleMenu.resetDrag();
		sentMenu.resetDrag();
		long order = ++sequence;
		for (int i = 0; i < player.length; i++) {
			if (contents.containsKey(i)) {
				player[i].setItem(order, copy(contents.get(i)));
			} else {
				player[i].invalidate(order);
			}
		}
	}

	public static int slotCount(int protocol) {
		if (protocol < 107) {
			return 40;
		}
		return protocol < 771 ? 41 : 43;
	}

	private static @Nullable ItemStack copyItem(@Nullable Slot slot) {
		return slot == null ? null : copy(slot.item());
	}

	private static @Nullable ItemStack copy(@Nullable ItemStack stack) {
		return stack == null ? null : stack.copy();
	}
}

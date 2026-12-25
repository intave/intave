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
import de.jpx3.intave.share.MinecraftKey;

final class Slot {
	private static final MinecraftKey BINDING_CURSE = MinecraftKey.withDefaultNamespace("binding_curse");
	private static final MinecraftKey ENCHANTMENTS = MinecraftKey.withDefaultNamespace("enchantments");
	final int inventoryIndex;
	private long order = -1;
	private long pendingOrder = -1;
	private boolean pendingCountOnly;
	private boolean pendingKeepsReach;
	private boolean known;
	private ItemStack item;
	private ItemEnchantments appliedEnchantments;

	Slot() {
		this(-1);
	}

	Slot(int inventoryIndex) {
		this.inventoryIndex = inventoryIndex;
	}

	static @Nullable Slot at(Slot[] slots, int index) {
		return index >= 0 && index < slots.length ? slots[index] : null;
	}

	boolean isKnown() {
		return known;
	}

	boolean isKnownEmpty() {
		return known && item == null;
	}

	int enchantmentLevel(MinecraftKey enchantment) {
		return appliedEnchantments().enchantmentLevel(enchantment);
	}

	ItemEnchantments appliedEnchantments() {
		if (item == null) return ItemEnchantments.EMPTY;
		if (appliedEnchantments == null) {
			appliedEnchantments = item.appliedEnchantments();
		}
		return appliedEnchantments;
	}

	void expectUpdate(long order, @Nullable ItemStack next) {
		if (!isCertain() || !ItemStack.matches(item, next)) {
			// Every unacknowledged replacement must agree, including intermediate stacks.
			pendingCountOnly = hasCertainItem() && sameItem(next);
			pendingKeepsReach = hasCertainAttackRange() && keepsReach(next);
			pendingOrder = order;
		}
	}

	void expectUpdate(long order) {
		pendingCountOnly = false;
		pendingKeepsReach = false;
		pendingOrder = order;
	}

	boolean hasCertainItem() {
		return isCertain() || pendingCountOnly;
	}

	private boolean sameItem(@Nullable ItemStack next) {
		return item != null && next != null && item.sameItemAndComponents(next);
	}

	boolean hasCertainAttackRange() {
		return known && (order >= pendingOrder || pendingKeepsReach);
	}

	private boolean keepsReach(@Nullable ItemStack next) {
		return item != null && item.keepsAttackRange(next);
	}

	boolean isCertain() {
		return known && order >= pendingOrder;
	}

	boolean changedSince(long selectionOrder) {
		return order > selectionOrder || pendingOrder > selectionOrder;
	}

	@Nullable ItemStack item() {
		return item;
	}

	boolean isArmorSlot() {
		return inventoryIndex >= 36 && inventoryIndex <= 39;
	}

	boolean canSwapEquipment(int protocol, ItemStack held, boolean creative) {
		if (!known) return false;
		if (item == null) return true;
		// 1.19.4 added swaps. 1.20.2 let creative players remove bound equipment.
		if (protocol < 762) return false;
		if ((!creative || protocol < 764) && preventsArmorChange(protocol)) return false;
		return protocol < 768 ? !ItemStack.matches(held, item) : !held.sameItemAndComponents(item);
	}

	private boolean preventsArmorChange(int protocol) {
		// Binding is the only vanilla enchantment with PREVENT_ARMOR_CHANGE since 1.21.
		return protocol >= 767 ? appliedEnchantments().hasEnchantment(BINDING_CURSE) : enchantmentLevel(BINDING_CURSE) > 0;
	}

	int merge(long order, ItemStack stack, int remaining, int limit) {
		if (remaining == 0 || item == null || item.amount() >= limit || !item.sameItemAndComponents(stack)) return remaining;
		int count = Math.min(remaining, limit - item.amount());
		setItem(order, item.copyWithAmount(item.amount() + count));
		return remaining - count;
	}

	boolean canRemove() {
		if (!isArmorSlot() || item == null || item.protocol() < 315) {
			return true;
		}
		// From 1.21 the connection's enchantment registry defines which effects prevent armor changes.
		if (item.protocol() >= 767) {
			return item.components().get(ENCHANTMENTS) == null;
		}
		return !item.enchantments().hasEnchantment(BINDING_CURSE);
	}

	boolean accepts(@Nullable ItemStack stack) {
		return stack == null || !isArmorSlot()
			|| stack.equipmentSlot() == EquipmentSlot.forPlayerInventorySlot(inventoryIndex, stack.protocol());
	}

	boolean hasCollectibleItem(@Nullable ItemStack carried, boolean includeFullStacks, boolean infiniteMaterials) {
		if (item == null) {
			return false;
		}
		int limit = item.maxStackSize();
		if (limit <= 1 || item.amount() > limit || (!includeFullStacks && item.amount() == limit)) {
			return false;
		}
		if (carried != null && !item.mayStackWith(carried)) {
			return false;
		}
		return infiniteMaterials || item.protocol() >= 767 || canRemove();
	}

	String describe() {
		if (!known) {
			return "unknown";
		}
		return item == null ? "empty" : item.describeForInventoryDebug();
	}

	boolean setItem(long order, @Nullable ItemStack item) {
		return set(order, true, item);
	}

	void invalidate(long order) {
		set(order, false, null);
	}

	private boolean set(long order, boolean known, @Nullable ItemStack item) {
		if (order <= this.order) {
			return false;
		}
		if (pendingCountOnly && (order >= pendingOrder || !sameItem(item))) {
			pendingCountOnly = false;
		}
		if (pendingKeepsReach && (order >= pendingOrder || !keepsReach(item))) {
			pendingKeepsReach = false;
		}
		this.order = order;
		this.known = known;
		this.item = item;
		this.appliedEnchantments = null;
		return true;
	}
}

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
		if (item == null) {
			return 0;
		}
		if (appliedEnchantments == null) {
			appliedEnchantments = item.appliedEnchantments();
		}
		return appliedEnchantments.enchantmentLevel(enchantment);
	}

	void expectUpdate(long order, @Nullable ItemStack next) {
		if (!isCertain() || !ItemStack.matches(item, next)) {
			expectUpdate(order);
		}
	}

	void expectUpdate(long order) {
		pendingOrder = order;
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
		this.order = order;
		this.known = known;
		this.item = item;
		this.appliedEnchantments = null;
		return true;
	}
}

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

package de.jpx3.intave.item;

import de.jpx3.intave.annotate.Nullable;

/** Equipment slots in the order used by the equippable item component. */
public enum EquipmentSlot {
	MAIN_HAND(-1),
	FEET(36),
	LEGS(37),
	CHEST(38),
	HEAD(39),
	OFF_HAND(40),
	BODY(41),
	SADDLE(42);

	private static final EquipmentSlot[] BY_ID = values();
	private final int inventorySlot;

	EquipmentSlot(int inventorySlot) {
		this.inventorySlot = inventorySlot;
	}

	public int inventorySlot(int selectedHotbarSlot) {
		if (this == MAIN_HAND) {
			return selectedHotbarSlot >= 0 && selectedHotbarSlot < 9 ? selectedHotbarSlot : -1;
		}
		return inventorySlot;
	}

	static @Nullable EquipmentSlot fromComponentId(int id) {
		return id >= 0 && id < BY_ID.length ? BY_ID[id] : null;
	}

	public static @Nullable EquipmentSlot forPlayerInventorySlot(int slot, int protocol) {
		if (slot >= 0 && slot < 9) return MAIN_HAND;
		switch (slot) {
			case 36: return FEET;
			case 37: return LEGS;
			case 38: return CHEST;
			case 39: return HEAD;
			case 40: return protocol >= 107 ? OFF_HAND : null;
			case 41: return protocol >= 771 ? BODY : null;
			case 42: return protocol >= 771 ? SADDLE : null;
			default: return null;
		}
	}
}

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

package de.jpx3.intave.packet.wire.window;

import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.mutable.MutableSlotItem;
import de.jpx3.intave.packet.wire.AbstractMutable;

abstract class SlotItemWirePacket extends AbstractMutable implements Packet, MutableSlotItem {
	protected ItemStack item;

	@Override
	public ItemStack item() {
		return item == null ? null : item.copy();
	}

	@Override
	public void setItem(ItemStack item) {
		markMutated();
		this.item = item == null ? null : item.copy();
	}
}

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

package de.jpx3.intave.check.interaction.inventory;

import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.interaction.Inventory;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.WindowClickHeaderPacket;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import org.bukkit.Material;
import org.bukkit.inventory.PlayerInventory;

import java.util.function.LongSupplier;

import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;
import static de.jpx3.intave.share.WindowClickType.PICKUP;

public final class AutoTotem extends MetaCheckPart<Inventory, AutoTotem.AutoTotemMeta> {
	private static final Correction OFFHAND_LOCK = Correction.builderFor(Inventory.class)
		.withType(CorrectionType.INVENTORY_ACTION_PREVENTION)
		.withReason("offhand_lock")
		.build();

	private static final Correction MOVE_TOTEM = Correction.builderFor(Inventory.class)
		.withType(CorrectionType.INVENTORY_MODIFICATION)
		.withReason("totem_equip")
		.build();

	private static final MinecraftKey TOTEM = MinecraftKey.withDefaultNamespace("totem_of_undying");
	private static final MinecraftKey LEGACY_TOTEM = MinecraftKey.withDefaultNamespace("totem");
	private static final int OFFHAND_SLOT = 45;
	private final LongSupplier millis;

	public AutoTotem(Inventory parentCheck) {
		this(parentCheck, System::currentTimeMillis);
	}

	AutoTotem(Inventory parentCheck, LongSupplier millis) {
		super(parentCheck, AutoTotemMeta.class);
		this.millis = millis;
	}

	@OnReceive(cancellationPolicy = RECEIVE_CANCELLED)
	public void receiveWindowClick(User user, Cancellable cancellable, WindowClickHeaderPacket packet) {
		if (packet.clickType() != PICKUP || packet.containerId() != 0 || user.protocolVersion() < ProtocolVersions.VER_1_11) {
			return;
		}
		int slot = packet.slot();
		de.jpx3.intave.player.inventory.PlayerInventory tracked = user.meta().inventory().playerInventory();
		if (!tracked.acceptsMenuClick(user.protocolVersion(), 0, slot)) {
			return;
		}
		ItemStack clicked = tracked.menuItem(0, slot);
		AutoTotemMeta meta = metaOf(user);
		long now = millis.getAsLong();
		long timeSincePickup = now - meta.pickupClick;
		if (slot == OFFHAND_SLOT && meta.locked) {
			if (timeSincePickup < 100) {
				meta.sus = true;
			}
			if (!cancellable.isCancelled()) {
				Modules.correctionProcessor().apply(user, OFFHAND_LOCK, () -> cancellable.setCancelled(true));
			}
			return;
		}
		boolean pickedUpTotem = clicked != null && (TOTEM.equals(clicked.type()) || LEGACY_TOTEM.equals(clicked.type()));
		if (pickedUpTotem || (slot != OFFHAND_SLOT && meta.vl > 4)) {
			meta.pickupClick = now;
			return;
		}
		if (slot != OFFHAND_SLOT || meta.pickupClick == 0 || timeSincePickup >= 100) {
			return;
		}

		meta.sus = true;
		Violation violation = Violation.builderFor(Inventory.class)
			.forUser(user)
			.withTranslatedMessage("violation.totem")
			.withDetails(timeSincePickup + "ms delay")
			.withVL(meta.vl).build();
		Modules.violationProcessor().processViolation(violation);
		if (!cancellable.isCancelled()) {
			Synchronizer.synchronizeDelayed(user, () -> moveTotem(user, meta), 2);
		}
	}

	void moveTotem(User user, AutoTotemMeta meta) {
		if (meta.locked || MinecraftVersions.VER1_11_0.below()) {
			return;
		}
		int slot = user.meta().inventory().playerInventory().firstKnownEmptyStorageSlot();
		if (slot < 0) {
			return;
		}

		// Both delayed writes must still be valid in the authoritative server inventory.
		PlayerInventory inventory = user.player().getInventory();
		org.bukkit.inventory.ItemStack totem = inventory.getItemInOffHand();
		if (empty(totem) || !empty(inventory.getItem(slot))) {
			return;
		}
		String type = totem.getType().name();
		if (!type.equals("TOTEM_OF_UNDYING") && !type.equals("TOTEM")) {
			return;
		}
		org.bukkit.inventory.ItemStack original = totem.clone();
		if (!Modules.correctionProcessor().apply(user, MOVE_TOTEM, () -> {
			inventory.setItemInOffHand(null);
			inventory.setItem(slot, totem);
		})) {
			return;
		}
		meta.pickupClick = millis.getAsLong();
		meta.sus = false;
		meta.locked = true;
		user.refreshSprintState(ignored -> Synchronizer.synchronizeDelayed(user, () -> finishTotemMove(user, meta, slot, original), 8));
	}

	void finishTotemMove(User user, AutoTotemMeta meta, int slot, org.bukkit.inventory.ItemStack original) {
		try {
			if (meta.sus) {
				meta.vl = Math.min(meta.vl * 2, Violation.MAX_LEVEL);
				return;
			}
			PlayerInventory current = user.player().getInventory();
			org.bukkit.inventory.ItemStack moved = current.getItem(slot);
			if (empty(current.getItemInOffHand()) && original.equals(moved)) {
				current.setItemInOffHand(moved);
				current.setItem(slot, null);
			}
			meta.vl = 4;
		} finally {
			meta.locked = false;
		}
	}

	private boolean empty(org.bukkit.inventory.ItemStack item) {
		return item == null || item.getAmount() <= 0 || item.getType() == Material.AIR;
	}

	public static class AutoTotemMeta extends CheckCustomMetadata {
		private volatile long pickupClick;
		private volatile int vl = 4;
		private volatile boolean sus;
		private volatile boolean locked;
	}
}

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

package de.jpx3.intave.module.test.record;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.MinecraftKey;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Snapshot of the known player slots in the recording's client protocol. */
final class RecordedInventory {
	static final StreamCodec<ByteBuf, ByteBuf, RecordedInventory> STREAM_CODEC =
		ByteBufStreamCodecs.VARINT_BYTES.beforeAndAfter(RecordedInventory::new, snapshot -> snapshot.bytes);
	private static final Map<Integer, StreamCodec<ByteBuf, ByteBuf, ItemStack>> CODECS = new ConcurrentHashMap<>();
	private final byte[] bytes;

	private RecordedInventory(byte[] bytes) {
		this.bytes = bytes;
	}

	static RecordedInventory capture(PlayerInventory inventory, int protocol) {
		ByteBuf out = Unpooled.buffer();
		try {
			StreamCodec<ByteBuf, ByteBuf, ItemStack> items = CODECS.computeIfAbsent(protocol, ItemStack::codecFor);
			inventory.contents().forEach((slot, stack) -> {
				out.writeByte(slot);
				items.encode(out, stack);
			});
			return new RecordedInventory(ByteBufStreamCodecs.bytes(out, out.readableBytes()));
		} finally {
			out.release();
		}
	}

	void restore(PlayerInventory inventory, int protocol) {
		Map<Integer, ItemStack> contents = new HashMap<>();
		ByteBuf in = Unpooled.wrappedBuffer(bytes);
		try {
			StreamCodec<ByteBuf, ByteBuf, ItemStack> items = CODECS.computeIfAbsent(protocol, ItemStack::codecFor);
			while (in.isReadable()) {
				int slot = in.readUnsignedByte();
				if (slot >= PlayerInventory.slotCount(protocol) || contents.containsKey(slot)) {
					throw new IllegalArgumentException("Invalid recorded inventory slot " + slot);
				}
				contents.put(slot, items.decode(in));
			}
		} finally {
			in.release();
		}
		inventory.restoreContents(contents);
	}

	// This older format recorded server materials and a client glider mask, without the component values.
	static void applyLegacyGliders(Map<Integer, ItemStack> items, int protocol, long mask) {
		MinecraftKey elytra = MinecraftKey.withDefaultNamespace("elytra");
		MinecraftKey glider = MinecraftKey.withDefaultNamespace("glider");
		for (int i = 0; i < PlayerInventory.slotCount(protocol); i++) {
			EquipmentSlot slot = EquipmentSlot.forPlayerInventorySlot(i, protocol);
			if (slot == null) continue;
			ItemStack item = items.get(i);
			boolean usable = (mask & 1L << i) != 0;
			if (usable == (item != null && item.usableGliderSlot() == slot)) continue;
			if (protocol < 768) {
				items.put(i, usable ? new ItemStack(elytra, 1, protocol) : null);
			} else if (!usable) {
				item.setComponents(item.components().without(glider));
			} else {
				if (item == null) {
					item = new ItemStack(elytra, 1, protocol);
					items.put(i, item);
				}
				item.setComponents(item.components().with(glider, ItemComponentValue.EMPTY)
					.without(MinecraftKey.withDefaultNamespace("damage")));
				if (item.equipmentSlot() != slot) {
					Map<String, ItemComponentValue> equip = new HashMap<>();
					ItemComponentValue sound = ItemComponentValue.fields(Collections.singletonMap("id", ItemComponentValue.of(0)));
					equip.put("slot", ItemComponentValue.of(slot.ordinal()));
					equip.put("equip_sound", sound);
					equip.put("dispensable", ItemComponentValue.of(true));
					equip.put("swappable", ItemComponentValue.of(true));
					equip.put("damage_on_hurt", ItemComponentValue.of(true));
					if (protocol >= 770) equip.put("equip_on_interact", ItemComponentValue.of(false));
					if (protocol >= 771) {
						equip.put("can_be_sheared", ItemComponentValue.of(false));
						equip.put("shearing_sound", sound);
					}
					item.setComponents(item.components().with(MinecraftKey.withDefaultNamespace("equippable"), ItemComponentValue.fields(equip)));
				}
			}
		}
	}

	@Override public boolean equals(Object other) {
		return other instanceof RecordedInventory && Arrays.equals(bytes, ((RecordedInventory) other).bytes);
	}

	@Override public int hashCode() {
		return Arrays.hashCode(bytes);
	}
}

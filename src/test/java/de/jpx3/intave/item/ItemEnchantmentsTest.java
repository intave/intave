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

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.IntTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.ShortTag;
import de.jpx3.intave.share.MinecraftKey;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

final class ItemEnchantmentsTest {
	private static final MinecraftKey SHARPNESS = MinecraftKey.parse("sharpness");
	private static final MinecraftKey FROST_WALKER = MinecraftKey.parse("frost_walker");

	@Test
	void legacyIdsUseTheRightRegistryAndBothFieldsUseSignedShorts() {
		CompoundTag entry = new CompoundTag();
		entry.putInt("id", 9);
		entry.putInt("lvl", 65535);
		ListTag<CompoundTag> list = new ListTag<>(List.of(entry));
		assertSame(ItemEnchantments.EMPTY, ItemEnchantments.fromNbt(list, 47));
		ItemEnchantments enchantments = ItemEnchantments.fromNbt(list, 107);
		assertEquals(Map.of(FROST_WALKER, -1), enchantments.levels());
		CompoundTag encoded = enchantments.toNbt(107).get(0);
		assertEquals(new ShortTag((short) 9), encoded.get("id"));
		assertEquals(new ShortTag((short) -1), encoded.get("lvl"));
		assertThrows(IllegalArgumentException.class, () -> enchantments.toNbt(47));
		assertSame(ItemEnchantments.EMPTY, ItemEnchantments.fromNbt(list, 47));
	}

	@Test
	void levelsWiderThanAShortRequireStringIds() {
		for (int level : new int[]{Short.MIN_VALUE - 1, Short.MIN_VALUE, Short.MAX_VALUE, Short.MAX_VALUE + 1}) {
			ItemEnchantments enchantments = ItemEnchantments.of(Map.of(SHARPNESS, level));
			ListTag<CompoundTag> encoded = enchantments.toNbt(393);
			assertEquals("minecraft:sharpness", encoded.get(0).getString("id"));
			assertEquals(enchantments.levels(), ItemEnchantments.fromNbt(encoded, 393).levels());
			if (level < Short.MIN_VALUE || level > Short.MAX_VALUE) {
				assertEquals(new IntTag(level), encoded.get(0).get("lvl"));
				assertThrows(IllegalArgumentException.class, () -> enchantments.toNbt(340));
			} else {
				assertEquals(new ShortTag((short) level), encoded.get(0).get("lvl"));
				assertEquals(enchantments.levels(), ItemEnchantments.fromNbt(enchantments.toNbt(340), 340).levels());
			}
		}
	}

	@Test
	void invalidIdsAreSkippedMissingLevelsDefaultToZeroAndTheLastDuplicateWins() {
		CompoundTag emptyId = new CompoundTag();
		emptyId.putString("id", "");
		CompoundTag first = new CompoundTag();
		first.putString("id", "sharpness");
		first.putInt("lvl", 1);
		CompoundTag custom = new CompoundTag();
		custom.putString("id", "custom:glow");
		CompoundTag last = new CompoundTag();
		last.putString("id", "minecraft:sharpness");
		last.putByte("lvl", (byte) 7);
		ListTag<CompoundTag> list = new ListTag<>(List.of(new CompoundTag(), emptyId, first, custom, last));

		ItemEnchantments enchantments = ItemEnchantments.fromNbt(list, 765);
		MinecraftKey glow = MinecraftKey.parse("custom:glow");
		assertEquals(Map.of(SHARPNESS, 7, glow, 0), enchantments.levels());
		assertEquals(List.of(SHARPNESS, glow), new ArrayList<>(enchantments.levels().keySet()));
		enchantments.toNbt(765).get(0).putInt("lvl", 99);
		assertEquals(7, enchantments.enchantmentLevel(SHARPNESS));
		assertEquals(7, last.getInt("lvl"));
	}
}

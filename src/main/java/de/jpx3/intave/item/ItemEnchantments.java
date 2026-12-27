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
import com.viaversion.nbt.tag.ListTag;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.codec.NbtCodec;
import de.jpx3.intave.codec.NbtCodecs;
import de.jpx3.intave.codec.NbtCodecs.NbtEntryListCodec;
import de.jpx3.intave.share.MinecraftKey;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import static de.jpx3.intave.codec.NbtCodecs.INTEGER;
import static de.jpx3.intave.codec.NbtCodecs.SHORT;
import static de.jpx3.intave.codec.NbtCodecs.entryListCodec;

public final class ItemEnchantments {
	public static final ItemEnchantments EMPTY = new ItemEnchantments(Collections.emptyMap());

	private static final int FIRST_STRING_ID_PROTOCOL = 393;
	private static final NbtCodec<Integer> LEGACY_LEVEL_CODEC = SHORT.beforeAndAfter(Short::intValue, level -> {
		if (!fitsInShort(level)) {
			throw new IllegalArgumentException("Legacy enchantment level does not fit a short: " + level);
		}
		return level.shortValue();
	});
	private static final NbtCodec<Integer> LEVEL_CODEC = NbtCodecs.of(
		level -> fitsInShort(level) ? SHORT.encode(level.shortValue()) : INTEGER.encode(level),
		INTEGER::decodeOrNull
	);
	private static final NbtEntryListCodec<MinecraftKey, Integer> STRING_ID_CODEC = entryListCodec(
		"id", MinecraftKey.NBT_CODEC, "lvl", LEVEL_CODEC, 0
	);
	private static final Map<EnchantmentRegistry, NbtEntryListCodec<MinecraftKey, Integer>> LEGACY_CODECS = new ConcurrentHashMap<>();

	private final Map<MinecraftKey, Integer> levels;

	private ItemEnchantments(Map<MinecraftKey, Integer> levels) {
		this.levels = Collections.unmodifiableMap(levels);
	}

	public static ItemEnchantments of(Map<MinecraftKey, Integer> levels) {
		if (levels.isEmpty()) {
			return EMPTY;
		}
		Map<MinecraftKey, Integer> copy = new LinkedHashMap<>();
		levels.forEach((key, level) -> copy.put(
			Objects.requireNonNull(key, "enchantment"), Objects.requireNonNull(level, "level")
		));
		return new ItemEnchantments(copy);
	}

	public static ItemEnchantments fromNbt(@Nullable ListTag<CompoundTag> list, int protocol) {
		if (list == null || list.isEmpty()) {
			return EMPTY;
		}
		Map<MinecraftKey, Integer> levels = nbtCodec(protocol).decode(list);
		return levels.isEmpty() ? EMPTY : new ItemEnchantments(levels);
	}

	public ListTag<CompoundTag> toNbt(int protocol) {
		return nbtCodec(protocol).encode(levels);
	}

	private static NbtEntryListCodec<MinecraftKey, Integer> nbtCodec(int protocol) {
		if (protocol >= FIRST_STRING_ID_PROTOCOL) {
			return STRING_ID_CODEC;
		}
		return LEGACY_CODECS.computeIfAbsent(EnchantmentRegistry.forProtocol(protocol), ItemEnchantments::legacyCodec);
	}

	private static NbtEntryListCodec<MinecraftKey, Integer> legacyCodec(EnchantmentRegistry registry) {
		NbtCodec<MinecraftKey> numericIdCodec = SHORT.beforeAndAfter(registry::keyById, enchantment -> {
			int id = registry.idOf(enchantment);
			if (id < 0) {
				throw new IllegalArgumentException("Unknown legacy enchantment " + enchantment);
			}
			return (short) id;
		});
		return entryListCodec("id", numericIdCodec, "lvl", LEGACY_LEVEL_CODEC, 0);
	}

	private static boolean fitsInShort(int level) {
		return level >= Short.MIN_VALUE && level <= Short.MAX_VALUE;
	}

	public Map<MinecraftKey, Integer> levels() {
		return levels;
	}

	static ItemEnchantments fromComponent(ItemComponentValue component, EnchantmentRegistry registry) {
		if (component == null) {
			return EMPTY;
		}
		Map<MinecraftKey, Integer> levels = new LinkedHashMap<>();
		for (ItemComponentValue entry : component.field("enchantments").elements()) {
			MinecraftKey key = registry.keyById(entry.field("id").number().intValue());
			if (key != null) {
				levels.put(key, entry.field("level").number().intValue());
			}
		}
		return of(levels);
	}

	ItemComponentValue toComponent(EnchantmentRegistry registry, @Nullable Boolean showInTooltip) {
		List<ItemComponentValue> entries = new ArrayList<>();
		levels.forEach((key, level) -> {
			int id = registry.idOf(key);
			if (id < 0) {
				throw new IllegalArgumentException("Unknown enchantment " + key);
			}
			Map<String, ItemComponentValue> entry = new LinkedHashMap<>();
			entry.put("id", ItemComponentValue.of(id));
			entry.put("level", ItemComponentValue.of(level));
			entries.add(ItemComponentValue.fields(entry));
		});
		Map<String, ItemComponentValue> fields = new LinkedHashMap<>();
		fields.put("enchantments", ItemComponentValue.list(entries));
		if (showInTooltip != null) {
			fields.put("show_in_tooltip", ItemComponentValue.of(showInTooltip));
		}
		return ItemComponentValue.fields(fields);
	}

	public boolean hasEnchantments() {
		return !levels.isEmpty();
	}

	public boolean hasEnchantment(MinecraftKey enchantment) {
		return levels.containsKey(enchantment);
	}

	public int enchantmentLevel(MinecraftKey enchantment) {
		return levels.getOrDefault(enchantment, 0);
	}
}

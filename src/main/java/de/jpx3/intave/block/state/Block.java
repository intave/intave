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

package de.jpx3.intave.block.state;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import de.jpx3.intave.block.Material;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.share.MinecraftKey;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static de.jpx3.intave.codec.JsonStreamCodecs.*;

public final class Block {
	private static final StreamCodec<JsonReader, JsonWriter, List<Property>> PROPERTIES = listCodecOf(Property.JSON_CODEC);
	private static final StreamCodec<JsonReader, JsonWriter, Map<String, Material>> OVERRIDES = stringMapCodec(enumCodec(Material.class));
	static final StreamCodec<JsonReader, JsonWriter, Block> JSON_CODEC = tuple(
		(writer, block) -> {
			writer.value(block.start).value(block.nameKey.fullKey());
			PROPERTIES.encode(writer, block.properties);
			writer.value(block.defaultId).value(block.material.name());
			if (!block.overrides.isEmpty()) OVERRIDES.encode(writer, block.overrides);
		},
		reader -> new Block(reader.nextInt(), reader.nextString(), PROPERTIES.decode(reader), reader.nextInt(),
			Material.valueOf(reader.nextString()), reader.hasNext() ? OVERRIDES.decode(reader) : Collections.emptyMap())
	);

	final int start, end, defaultId;
	private final MinecraftKey nameKey;
	private final List<Property> properties;
	private final Material material;
	private final Map<String, Material> overrides;
	private final Map<String, Map<String, Integer>> offsets = new HashMap<>();

	private Block(int start, String nameKey, List<Property> properties, int defaultId, Material material, Map<String, Material> overrides) {
		this.start = start;
		this.nameKey = MinecraftKey.from(nameKey);
		this.properties = properties;
		this.defaultId = defaultId;
		this.material = material;
		this.overrides = overrides;
		int stride = 1;
		for (int i = properties.size() - 1; i >= 0; i--) {
			Property property = properties.get(i);
			if (offsets.put(property.name(), property.offsets(nameKey, stride)) != null)
				throw new IllegalStateException("Duplicate block property: " + property.name());
			stride = Math.multiplyExact(stride, property.values().size());
		}
		end = Math.addExact(start, stride);
		if (defaultId < start || defaultId >= end) throw new IllegalStateException("Invalid default block state");
	}

	public String name() {
		return nameKey.fullKey();
	}

	public MinecraftKey nameKey() {
		return nameKey;
	}

	public Material material() {
		return material;
	}

	/** Overrides use absolute wire state IDs, for example the filled levels of an old cauldron. */
	void indexMaterials(Material[] table) {
		Arrays.fill(table, start, end, material);
		overrides.forEach((key, value) -> {
			int id = Integer.parseInt(key);
			if (id < start || id >= end || value == null) {
				throw new IllegalStateException("Invalid material override for " + nameKey + " at " + id);
			}
			table[id] = value;
		});
	}

	BlockState stateOf(int id, Material material) {
		if (id < start || id >= end) {
			throw new IllegalArgumentException("Invalid block state ID: " + id);
		}
		int stride = end - start;
		Map<String, String> values = new HashMap<>();
		for (Property property : properties) {
			List<String> properties = property.values();
			stride /= properties.size();
			values.put(property.name(), properties.get((id - start) / stride % properties.size()));
		}
		return new BlockState(id, nameKey, values, -1, material);
	}

	int stateIdOf(BlockState def, Map<String, String> supplied) {
		int id = def.id();
		for (Map.Entry<String, String> property : supplied.entrySet()) {
			String key = property.getKey();
			Map<String, Integer> values = offsets.get(key);
			if (values == null) {
				if (key.equals("waterlogged") && property.getValue().equals("false")) continue;
				return -1;
			}
			String previous = LegacyProperties.value(name(), key, def.properties().get(key));
			Integer offset = values.get(property.getValue());
			if (previous == null || offset == null) {
				return -1;
			}
			id += offset - values.get(previous);
		}
		return id;
	}

	int[] defaultIds() {
		// Old cauldrons have separate defaults for the empty and filled canonical block names.
		return name().equals("minecraft:cauldron") && offsets.containsKey("level")
			? new int[]{start, start + 1} : new int[]{defaultId};
	}
}

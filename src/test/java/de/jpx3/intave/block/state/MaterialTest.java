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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.jpx3.intave.block.Material;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.MinecraftKey;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

final class MaterialTest {
	@Test
	void coversEveryBlockAndStateInEveryProtocol() {
		Set<Material> found = EnumSet.noneOf(Material.class);
		JsonObject names = table("legacy_block_names");
		Index.get().protocols().forEach((id, version) -> {
			int protocol = Integer.parseInt(id);
			JsonObject registry = table(version);
			int count = registry.has("states")
				? checkLegacy(protocol, registry.getAsJsonArray("states"), names, found)
				: checkModern(protocol, registry.getAsJsonArray("blocks"), found);
			assertEquals(((Number) Index.get().sources().get(version).get("states")).intValue(), count, version);
			assertThrows(IllegalArgumentException.class, () -> BlockStates.materialOf(protocol, -1));
			assertThrows(IllegalArgumentException.class, () -> BlockStates.materialOf(protocol, Integer.MAX_VALUE));
		});
		assertEquals(EnumSet.allOf(Material.class), found);
	}

	private static JsonObject table(String name) {
		String json = Resources.resourceFromJarOrBuild("registry/block_states/" + name + ".json").readAsString();
		return JsonParser.parseString(json).getAsJsonObject();
	}

	private static int checkLegacy(int protocol, JsonArray rows, JsonObject names, Set<Material> found) {
		Map<Integer, Set<Material>> groups = new HashMap<>();
		BitSet registered = new BitSet(4096);
		for (JsonElement element : rows) {
			JsonArray row = element.getAsJsonArray();
			int id = row.get(0).getAsInt();
			int blockId = id >>> 4;
			MinecraftKey key = MinecraftKey.from(names.get(Integer.toString(blockId)).getAsString());
			JsonObject properties = row.get(2).getAsJsonObject();
			boolean filled = properties.has("level") && properties.get("level").getAsInt() > 0;
			Material expected = expectedMaterial(protocol, row.get(1).getAsString(), filled);
			checkState(protocol, id, expected);
			assertSame(expected, BlockStates.materialOf(protocol, key, id & 15));
			groups.computeIfAbsent(blockId, ignored -> EnumSet.noneOf(Material.class)).add(expected);
			registered.set(id);
			found.add(expected);
		}
		for (int i = 0; i < 256; i++) {
			int blockId = i;
			Set<Material> variants = groups.get(blockId);
			if (variants == null) {
				assertThrows(IllegalArgumentException.class, () -> BlockStates.materialOfBlockId(protocol, blockId));
				if (names.has(Integer.toString(i))) {
					MinecraftKey absent = MinecraftKey.from(names.get(Integer.toString(i)).getAsString());
					assertThrows(IllegalArgumentException.class, () -> BlockStates.materialOf(protocol, absent));
				}
				continue;
			}
			MinecraftKey key = MinecraftKey.from(names.get(Integer.toString(i)).getAsString());
			Material expected = variants.size() == 1 ? variants.iterator().next()
				: Material.valueOf("LEGACY_" + key.path().toUpperCase(Locale.ROOT));
			checkBlock(protocol, blockId, key, expected);
			found.add(expected);
		}
		for (int i = registered.nextClearBit(0); i < 4096; i = registered.nextClearBit(i + 1)) {
			int id = i;
			assertThrows(IllegalArgumentException.class, () -> BlockStates.materialOf(protocol, id));
			if (groups.containsKey(id >>> 4)) {
				MinecraftKey key = MinecraftKey.from(names.get(Integer.toString(id >>> 4)).getAsString());
				assertThrows(IllegalArgumentException.class, () -> BlockStates.materialOf(protocol, key, id & 15));
			}
		}
		return registered.cardinality();
	}

	private static int checkModern(int protocol, JsonArray rows, Set<Material> found) {
		int stateId = 0;
		for (int blockId = 0; blockId < rows.size(); blockId++) {
			JsonArray row = rows.get(blockId).getAsJsonArray();
			assertEquals(stateId, row.get(0).getAsInt());
			String name = row.get(1).getAsString();
			Material expected = expectedMaterial(protocol, name, false);
			checkBlock(protocol, blockId, MinecraftKey.from(name), expected);
			int size = 1;
			for (JsonElement property : row.get(2).getAsJsonArray()) {
				size *= property.getAsJsonArray().get(1).getAsJsonArray().size();
			}
			for (int offset = 0; offset < size; offset++) {
				Material material = name.equals("minecraft:cauldron") && offset > 0 ? Material.WATER_CAULDRON : expected;
				checkState(protocol, stateId++, material);
				found.add(material);
			}
		}
		int end = stateId;
		assertThrows(IllegalArgumentException.class, () -> BlockStates.materialOf(protocol, end));
		assertThrows(IllegalArgumentException.class, () -> BlockStates.materialOfBlockId(protocol, rows.size()));
		return end;
	}

	private static void checkBlock(int protocol, int id, MinecraftKey key, Material expected) {
		assertEquals(key, BlockStates.blockKey(protocol, id));
		assertEquals(id, BlockStates.blockId(protocol, key));
		assertSame(expected, BlockStates.materialOfBlockId(protocol, id));
		assertSame(expected, BlockStates.materialOf(protocol, key), () -> protocol + " block " + key);
	}

	private static void checkState(int protocol, int id, Material expected) {
		assertSame(expected, BlockStates.materialOf(protocol, id), () -> protocol + " state " + id);
		assertSame(expected, BlockStates.stateOf(protocol, id).material(), () -> protocol + " state " + id);
	}

	// Independent expectations from the raw rows, without using the generator or the translation code.
	private static Material expectedMaterial(int protocol, String name, boolean filled) {
		MinecraftKey key = MinecraftKey.from(name);
		String path = key.path();
		if (path.endsWith("_bark")) path = path.replace("_bark", "_wood");
		Material expected = switch (path) {
			case "grass" -> Material.SHORT_GRASS;
			case "grass_path" -> Material.DIRT_PATH;
			case "chain" -> Material.IRON_CHAIN;
			case "melon_block" -> Material.MELON;
			case "mob_spawner" -> Material.SPAWNER;
			case "portal" -> Material.NETHER_PORTAL;
			case "sign" -> Material.OAK_SIGN;
			case "wall_sign" -> Material.OAK_WALL_SIGN;
			case "skull" -> Material.LEGACY_SKULL;
			default -> Material.valueOf(path.toUpperCase(Locale.ROOT));
		};
		assertSame(expected, Material.getMaterial(key));
		if (expected == Material.STONE_SLAB && protocol < 477) return Material.SMOOTH_STONE_SLAB;
		if (expected == Material.CAULDRON && filled) return Material.WATER_CAULDRON;
		return expected;
	}

	@Test
	void distinguishesRegistryIdentityFromTheWireState() {
		MinecraftKey stone = MinecraftKey.parse("stone");
		assertSame(Material.STONE, BlockStates.materialOf(5, stone));
		assertSame(Material.LEGACY_STONE, BlockStates.materialOf(47, stone));
		assertSame(Material.GRANITE, BlockStates.materialOf(47, stone, 1));
		assertSame(Material.GRASS_BLOCK, BlockStates.materialOf(340, MinecraftKey.parse("grass")));
		assertSame(Material.SHORT_GRASS, BlockStates.materialOf(393, MinecraftKey.parse("grass")));
		assertSame(Material.SNOW_BLOCK, BlockStates.materialOf(340, MinecraftKey.parse("snow")));
		assertSame(Material.SNOW, BlockStates.materialOf(393, MinecraftKey.parse("snow")));
		assertSame(Material.LEGACY_WOOL, BlockStates.materialOf(47, MinecraftKey.parse("wool")));
		assertSame(Material.RED_WOOL, BlockStates.materialOf(47, MinecraftKey.parse("wool"), 14));
		assertSame(Material.WATER_CAULDRON, BlockStates.stateOf(404, MinecraftKey.parse("water_cauldron"), Map.of("level", "2")).material());
		assertSame(Material.SMOOTH_STONE_SLAB, BlockStates.translate(477, 7809, 404).material());
	}

	@Test
	void rejectsMissingOrInvalidInputs() {
		MinecraftKey stone = MinecraftKey.parse("stone");
		assertThrows(IllegalArgumentException.class, () -> BlockStates.materialOf(9999, 0));
		assertThrows(IllegalArgumentException.class, () -> BlockStates.materialOf(5, stone, 1));
		assertThrows(IllegalArgumentException.class, () -> BlockStates.materialOf(47, stone, -1));
		assertThrows(IllegalArgumentException.class, () -> BlockStates.materialOf(47, stone, 16));
		assertThrows(IllegalArgumentException.class, () -> BlockStates.materialOf(393, stone, 0));
		assertThrows(IllegalArgumentException.class, () -> BlockStates.materialOf(778, MinecraftKey.parse("grass")));
		assertThrows(IllegalArgumentException.class, () -> BlockStates.materialOf(47, MinecraftKey.parse("custom:stone")));
		assertThrows(IllegalArgumentException.class, () -> BlockStates.materialOfBlockId(47, -1));
	}

	@Test
	void roundTripsCanonicalKeysAndExactNames() {
		for (Material material : Material.values()) {
			assertSame(material, Material.getMaterial(material.key()));
			assertSame(material, Material.getMaterial(material.name()));
		}
		assertNull(Material.getMaterial("stone"));
		assertNull(Material.getMaterial("NOT_A_BLOCK"));
		assertNull(Material.getMaterial(MinecraftKey.from("custom:stone")));
		assertNull(Material.getMaterial(MinecraftKey.from("minecraft:diamond_sword")));
	}

	@Test
	void historicalKeysResolveWithoutChangingModernMeanings() {
		assertSame(Material.DIRT_PATH, Material.getMaterial(MinecraftKey.from("minecraft:grass_path")));
		assertSame(Material.IRON_CHAIN, Material.getMaterial(MinecraftKey.from("minecraft:chain")));
		assertSame(Material.LEGACY_SKULL, Material.getMaterial(MinecraftKey.from("minecraft:skull")));
		assertSame(Material.STONE_SLAB, Material.getMaterial(MinecraftKey.from("minecraft:stone_slab")));
		assertSame(Material.CAULDRON, Material.getMaterial(MinecraftKey.from("minecraft:cauldron")));
		assertEquals("minecraft:iron_chain", Material.IRON_CHAIN.key().fullKey());
	}

	@Test
	void airAndLiquidAreIdentityChecks() {
		Set<Material> air = EnumSet.of(Material.AIR, Material.CAVE_AIR, Material.VOID_AIR);
		Set<Material> liquids = EnumSet.of(Material.WATER, Material.LAVA);
		for (Material material : Material.values()) {
			assertEquals(air.contains(material), material.isAir(), material.name());
			assertEquals(liquids.contains(material), material.isLiquid(), material.name());
		}
	}
}

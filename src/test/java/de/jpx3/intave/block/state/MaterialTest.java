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
import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.resource.Resources;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

final class MaterialTest {
	@Test
	void declarationOrderMatchesTheLatestVanillaRegistry() {
		int table = BlockStateTables.INDEX.get(Integer.toString(Blocks.LATEST_PROTOCOL));
		JsonArray blocks = BlockStateTables.table(table).getAsJsonArray("blocks");
		Material[] materials = Material.values();
		for (int id = 0; id < blocks.size(); id++) {
			String name = blocks.get(id).getAsJsonArray().get(1).getAsString();
			assertEquals(name, materials[id].name(), "Block ID " + id);
		}
	}

	@Test
	void coversEveryBlockAndStateInEveryProtocol() {
		Set<Material> found = EnumSet.noneOf(Material.class);
		JsonObject sources = JsonParser.parseString(Resources.resourceFromJarOrTestBuild(
			"registry/block_states/sources.json").readAsString()).getAsJsonObject();
		BlockStateTables.INDEX.forEach((id, table) -> {
			BlockRegistry blocks = Blocks.forProtocol(Integer.parseInt(id));
			String json = BlockStateTables.read(table);
			assertFalse(json.contains("minecraft:"), id);
			assertFalse(json.contains("intave:"), id);
			JsonObject registry = JsonParser.parseString(json).getAsJsonObject();
			int count = registry.has("states")
				? checkLegacy(blocks, registry.getAsJsonArray("states"), found)
				: checkModern(blocks, registry.getAsJsonArray("blocks"), found);
			assertEquals(sources.getAsJsonObject(table.toString()).get("states").getAsInt(), count, id);
			assertThrows(IllegalArgumentException.class, () -> blocks.stateById(-1));
			assertThrows(IllegalArgumentException.class, () -> blocks.stateById(Integer.MAX_VALUE));
		});
		assertEquals(EnumSet.allOf(Material.class), found);
	}

	private static int checkLegacy(BlockRegistry blocks, JsonArray rows, Set<Material> found) {
		Map<Integer, Set<Material>> groups = new HashMap<>();
		Map<Material, Set<Integer>> blockIds = new EnumMap<>(Material.class);
		BitSet registered = new BitSet(4096);
		for (JsonElement element : rows) {
			JsonArray row = element.getAsJsonArray();
			int id = row.get(0).getAsInt();
			Material expected = Material.valueOf(row.get(1).getAsString());
			BlockState state = blocks.stateById(id);
			assertSame(expected, state.material(), () -> "State " + id);
			assertSame(state, blocks.stateById(blocks.stateId(state)));
			assertEquals(row.get(3).getAsInt(), blocks.legacyVariantId(id));
			groups.computeIfAbsent(id >>> 4, ignored -> EnumSet.noneOf(Material.class)).add(expected);
			blockIds.computeIfAbsent(expected, ignored -> new HashSet<>()).add(id >>> 4);
			registered.set(id);
			found.add(expected);
		}
		for (int blockId = 0; blockId < 256; blockId++) {
			Set<Material> variants = groups.getOrDefault(blockId, Collections.emptySet());
			Material expected = variants.size() == 1 ? variants.iterator().next() : null;
			assertSame(blocks.get(expected), blocks.blockById(blockId));
		}
		blockIds.forEach((material, ids) -> {
			assertNotNull(blocks.get(material));
			if (ids.size() == 1) {
				assertEquals(ids.iterator().next().intValue(), blocks.blockId(material));
			} else {
				assertThrows(IllegalArgumentException.class, () -> blocks.blockId(material));
			}
		});
		for (int i = registered.nextClearBit(0); i < 4096; i = registered.nextClearBit(i + 1)) {
			int id = i;
			assertThrows(IllegalArgumentException.class, () -> blocks.stateById(id));
		}
		return registered.cardinality();
	}

	private static int checkModern(BlockRegistry blocks, JsonArray rows, Set<Material> found) {
		int stateId = 0;
		for (int blockId = 0; blockId < rows.size(); blockId++) {
			JsonArray row = rows.get(blockId).getAsJsonArray();
			assertEquals(stateId, row.get(0).getAsInt());
			Material expected = Material.valueOf(row.get(1).getAsString());
			assertSame(blocks.get(expected), blocks.blockById(blockId));
			assertEquals(blockId, blocks.blockId(expected));
			assertEquals(row.get(3).getAsInt(), blocks.defaultStateId(expected));
			assertSame(expected, blocks.stateById(blocks.defaultStateId(expected)).material());
			int size = 1;
			for (JsonElement property : row.get(2).getAsJsonArray()) {
				size *= BlockStateTables.property(property.getAsString()).possibleValues().size();
			}
			for (int offset = 0; offset < size; offset++) {
				Material material = expected == Material.CAULDRON && offset > 0 ? Material.WATER_CAULDRON : expected;
				checkState(blocks, stateId++, material);
				found.add(material);
			}
		}
		int end = stateId;
		assertThrows(IllegalArgumentException.class, () -> blocks.stateById(end));
		assertNull(blocks.blockById(rows.size()));
		return end;
	}

	private static void checkState(BlockRegistry blocks, int id, Material expected) {
		BlockState state = blocks.stateById(id);
		assertSame(expected, state.material(), () -> "State " + id);
		assertEquals(id, blocks.stateId(state));
	}

	@Test
	void distinguishesBlockIdsFromStateIds() {
		BlockRegistry registry = Blocks.forProtocol(47);
		assertSame(Material.STONE, Blocks.forProtocol(5).blockById(1).material());
		assertNull(registry.blockById(1));
		assertSame(Material.STONE, registry.stateById(16).material());
		assertSame(Material.GRANITE, registry.stateById(17).material());
		assertNull(registry.blockById(35));
		assertSame(Material.RED_WOOL, registry.stateById((35 << 4) | 14).material());
		assertEquals(35, registry.blockId(Material.RED_WOOL));
		assertSame(Material.SKULL, registry.blockById(144).material());
		assertSame(Material.WATER, registry.blockById(8).material());
		assertSame(Material.WATER, registry.blockById(9).material());
		assertThrows(IllegalArgumentException.class, () -> registry.blockId(Material.WATER));
		assertThrows(IllegalArgumentException.class, () -> registry.defaultStateId(Material.MANGROVE_LOG));
	}

	@Test
	void acceptsOnlyExactEnumNames() {
		for (Material material : Material.values()) {
			assertFalse(material.name().startsWith("LEGACY_"));
			assertSame(material, Material.getMaterial(material.name()));
		}
		assertNull(Material.getMaterial("stone"));
		assertNull(Material.getMaterial("NOT_A_BLOCK"));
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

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
import de.jpx3.intave.block.Block;
import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.state.property.Property;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

final class BlockRegistryMappingsTest {
	@TestFactory
	Stream<DynamicTest> matchesEveryOriginalRegistry() {
		return BlockStateTables.INDEX.values().stream().distinct().sorted().map(protocol ->
			DynamicTest.dynamicTest("Protocol " + protocol, () -> {
				JsonObject fixture = BlockStateTables.table(protocol);
				BlockRegistry registry = Blocks.forProtocol(protocol);
				if (fixture.get("legacy").getAsBoolean()) {
					checkMetadata(protocol, registry, fixture.getAsJsonArray("states"));
				} else {
					checkFlattened(registry, fixture.getAsJsonArray("blocks"));
				}
			})
		);
	}

	private void checkFlattened(BlockRegistry registry, JsonArray rows) {
		int wireId = 0;
		for (int blockId = 0; blockId < rows.size(); blockId++) {
			JsonArray row = rows.get(blockId).getAsJsonArray();
			Material material = Material.valueOf(row.get(1).getAsString());
			Block block = registry.get(material);
			assertNotNull(block, material::name);
			assertSame(material, block.material());
			assertSame(block, registry.blockById(blockId), material::name);
			assertEquals(blockId, registry.blockId(material), material::name);
			assertEquals(row.get(0).getAsInt(), wireId, material::name);
			int defaultId = row.get(3).getAsInt();
			assertEquals(defaultId, registry.stateId(block.defaultBlockState()), material::name);
			assertSame(block.defaultBlockState(), registry.stateById(defaultId));

			List<Property<?>> properties = new ArrayList<>();
			int combinations = 1;
			for (JsonElement name : row.get(2).getAsJsonArray()) {
				Property<?> property = BlockStateTables.property(name.getAsString());
				properties.add(property);
				combinations *= property.possibleValues().size();
			}
			assertEquals(combinations, block.states().size(), material::name);
			JsonObject overrides = row.size() > 4 ? row.get(4).getAsJsonObject() : null;
			for (int offset = 0; offset < combinations; offset++, wireId++) {
				var state = registry.stateById(wireId);
				assertSame(block.states().get(offset), state);
				assertEquals(wireId, registry.stateId(state));
				JsonElement override = overrides == null ? null : overrides.get(Integer.toString(wireId));
				assertSame(override == null ? material : Material.valueOf(override.getAsString()), state.material());
				assertEquals(properties, List.copyOf(state.properties().keySet()), material::name);
				int remaining = offset;
				for (int i = properties.size() - 1; i >= 0; i--) {
					Property<?> property = properties.get(i);
					List<?> domain = property.possibleValues();
					assertEquals(domain.get(remaining % domain.size()), state.property(property), material::name);
					remaining /= domain.size();
				}
			}
		}
		int end = wireId;
		assertThrows(IllegalArgumentException.class, () -> registry.stateById(end));
		assertNull(registry.blockById(rows.size()));
	}

	private void checkMetadata(int protocol, BlockRegistry registry, JsonArray rows) {
		Set<Block> registered = new HashSet<>();
		Map<Integer, Integer> firstWireIds = new HashMap<>();
		int nextId = registry.stateIdAtOrAfter(0);
		for (JsonElement element : rows) {
			JsonArray row = element.getAsJsonArray();
			int wireId = row.get(0).getAsInt();
			assertEquals(wireId, nextId);
			nextId = registry.stateIdAtOrAfter(wireId + 1);
			Material material = Material.valueOf(row.get(1).getAsString());
			Block block = registry.get(material);
			var state = registry.stateById(wireId);
			assertSame(block, state.block(), material::name);
			assertSame(material, state.material());
			assertEquals(row.get(3).getAsInt(), registry.legacyVariantId(wireId));
			registered.add(block);
			int firstId = firstWireIds.computeIfAbsent(state.globalId(), ignored -> wireId);
			assertEquals(firstId, registry.stateId(state));
			assertSame(registry.stateById(firstId), state);
			assertSame(Blocks.stateByGlobalId(state.globalId()), state);
			JsonObject values = BlockStateTables.decodedProperties(protocol, row);
			assertEquals(values.size(), state.properties().size(), material::name);
			values.entrySet().forEach(entry -> {
				Property<?> property = BlockStateTables.property(entry.getKey());
				Object expected = property.parse(entry.getValue().getAsString()).orElseThrow();
				assertEquals(expected, state.property(property), () -> material + " state " + wireId + " " + entry.getKey());
			});
		}
		assertEquals(-1, nextId);
		for (Block block : registered) {
			int defaultId = registry.defaultStateId(block.material());
			assertSame(block.defaultBlockState(), registry.stateById(defaultId), block.material()::name);
			for (var state : block.states()) {
				Integer wireId = firstWireIds.get(state.globalId());
				if (wireId == null) {
					assertThrows(IllegalArgumentException.class, () -> registry.stateId(state));
				} else {
					assertEquals(wireId.intValue(), registry.stateId(state));
					assertSame(state, registry.stateById(wireId));
				}
			}
		}
	}

	@Test
	void equalDefinitionsAndOnlyEqualDefinitionsShareBlocksStatesAndGlobalIds() {
		Map<List<?>, Block> definitions = new HashMap<>();
		Set<Block> visited = Collections.newSetFromMap(new IdentityHashMap<>());
		Set<Integer> globalIds = new HashSet<>();
		for (int protocol : Blocks.supportedProtocolVersions()) {
			BlockRegistry registry = Blocks.forProtocol(protocol);
			for (Material material : Material.values()) {
				Block block = registry.get(material);
				if (block == null || !visited.add(block)) {
					continue;
				}
				List<?> key = List.of(material, block.states().indexOf(block.defaultBlockState()),
					block.states().stream().map(state -> List.of(state.material(), state.properties())).toList());
				assertNull(definitions.put(key, block), () -> "Duplicate definition of " + material + " in " + protocol);
				int combinations = block.defaultBlockState().properties().keySet().stream()
					.mapToInt(property -> property.possibleValues().size()).reduce(1, Math::multiplyExact);
				assertEquals(combinations, block.states().size(), material::name);
				Set<Map<?, ?>> uniqueValues = new HashSet<>();
				for (var state : block.states()) {
					assertTrue(uniqueValues.add(state.properties()), material::name);
					assertTrue(globalIds.add(state.globalId()));
					assertSame(state, Blocks.stateByGlobalId(state.globalId()));
				}
			}
		}
		assertEquals(globalIds.size(), Collections.max(globalIds) + 1);
		assertThrows(IllegalArgumentException.class, () -> Blocks.stateByGlobalId(globalIds.size()));
	}
}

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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.jpx3.intave.block.Material;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.MinecraftKey;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class MaterialTest {
	@Test
	void coversEveryBundledRegistryKey() {
		Set<Material> found = EnumSet.noneOf(Material.class);
		for (String version : new HashSet<>(Index.get().protocols().values())) {
			String json = Resources.resourceFromJarOrBuild("registry/block_states/" + version + ".json").readAsString();
			JsonObject registry = JsonParser.parseString(json).getAsJsonObject();
			for (JsonElement row : registry.getAsJsonArray(registry.has("states") ? "states" : "blocks")) {
				MinecraftKey key = MinecraftKey.from(row.getAsJsonArray().get(1).getAsString());
				Material material = Material.getMaterial(key);
				assertNotNull(material, () -> "Missing " + key + " from " + version + ". Run generateBlockMaterials.");
				found.add(material);
			}
		}
		assertEquals(EnumSet.allOf(Material.class), found);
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

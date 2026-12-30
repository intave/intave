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

package de.jpx3.intave.block.physics;

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.player.Enchantments;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ServerlessBukkitRegistryTest {
	@Test
	void enchantmentsDoNotInitializeBukkitRegistryWithoutServer() {
		assertNull(Bukkit.getServer());
		assertNull(Enchantments.ENCHANTMENT_RIPTIDE);
	}

	@Test
	void materialSolidityDoesNotRequireBukkitRegistryWithoutServer() {
		assertNull(Bukkit.getServer());
		assertTrue(Material.STONE.properties(Blocks.LATEST_PROTOCOL).suffocates());
		assertFalse(Material.AIR.properties(Blocks.LATEST_PROTOCOL).suffocates());
		assertFalse(Material.FIRE.properties(Blocks.LATEST_PROTOCOL).suffocates());
		assertFalse(Material.WATER.properties(Blocks.LATEST_PROTOCOL).suffocates());
		assertFalse(Material.LAVA.properties(Blocks.LATEST_PROTOCOL).suffocates());
		assertFalse(Material.LADDER.properties(Blocks.LATEST_PROTOCOL).suffocates());
	}
}

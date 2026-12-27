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

package de.jpx3.intave.block;

import de.jpx3.intave.block.type.Material;

import java.util.EnumSet;

public final class TintedParticleLeavesBlock extends LeavesBlock {
	private static final EnumSet<Material> MATERIALS = EnumSet.of(
		Material.OAK_LEAVES, Material.BIRCH_LEAVES, Material.JUNGLE_LEAVES, Material.ACACIA_LEAVES,
		Material.DARK_OAK_LEAVES
	);

	static boolean appliesTo(Material material) {
		return MATERIALS.contains(material);
	}

	TintedParticleLeavesBlock(Material material, StateDefinition definition) {
		super(material, definition);
	}
}

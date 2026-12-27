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

import static de.jpx3.intave.block.state.property.BlockStateProperties.RESPAWN_ANCHOR_CHARGES;

public final class RespawnAnchorBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(50.0F)
		.requiresCorrectTool()
		.build();

	static boolean appliesTo(Material material) {
		return material == Material.RESPAWN_ANCHOR;
	}

	RespawnAnchorBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(RESPAWN_ANCHOR_CHARGES, 0);
	}
}

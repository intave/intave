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
import de.jpx3.intave.share.PotentSulfurState;

import static de.jpx3.intave.block.state.property.BlockStateProperties.POTENT_SULFUR_STATE;

public final class PotentSulfurBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(1.5F)
		.requiresCorrectTool()
		.build();

	static boolean appliesTo(Material material) {
		return material == Material.POTENT_SULFUR;
	}

	PotentSulfurBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(POTENT_SULFUR_STATE, PotentSulfurState.DRY);
	}
}

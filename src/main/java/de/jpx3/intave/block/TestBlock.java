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
import de.jpx3.intave.share.TestBlockMode;

import static de.jpx3.intave.block.state.property.BlockStateProperties.TEST_BLOCK_MODE;

public final class TestBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(-1.0F).build();

	static boolean appliesTo(Material material) {
		return material == Material.TEST_BLOCK;
	}

	TestBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(TEST_BLOCK_MODE, TestBlockMode.START);
	}
}

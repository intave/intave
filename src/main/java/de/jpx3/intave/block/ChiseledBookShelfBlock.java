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
import de.jpx3.intave.share.Direction;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;

public final class ChiseledBookShelfBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(1.5F).build();

	static boolean appliesTo(Material material) {
		return material == Material.CHISELED_BOOKSHELF;
	}

	ChiseledBookShelfBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		builder.add(SLOT_0_OCCUPIED, false);
		builder.add(SLOT_1_OCCUPIED, false);
		builder.add(SLOT_2_OCCUPIED, false);
		builder.add(SLOT_3_OCCUPIED, false);
		builder.add(SLOT_4_OCCUPIED, false);
		builder.add(SLOT_5_OCCUPIED, false);
	}
}

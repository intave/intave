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

import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.Direction;

import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.LIT;

public abstract class AbstractFurnaceBlock extends Block {
	AbstractFurnaceBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		builder.add(LIT, false);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(HORIZONTAL_FACING, Direction.getFront(metadata));
	}
}

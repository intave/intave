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

import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.originCube;
import static de.jpx3.intave.block.state.property.BlockStateProperties.*;

public class MultifaceBlock extends Block {
	static boolean appliesTo(Material material) {
		return material == Material.RESIN_CLUMP;
	}

	MultifaceBlock(Material material, StateDefinition definition) {
		this(material, BlockProperties.NO_COLLISION, definition);
	}

	MultifaceBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(DOWN, false);
		builder.add(EAST, false);
		builder.add(NORTH, false);
		builder.add(SOUTH, false);
		builder.add(UP, false);
		builder.add(WATERLOGGED, false);
		builder.add(WEST, false);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		BlockShape shape = FaceShapes.SHEETS.get(state);
		return shape.isEmpty() ? originCube() : shape;
	}
}

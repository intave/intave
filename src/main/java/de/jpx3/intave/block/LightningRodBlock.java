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
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Direction.Axis;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.Map;

import static de.jpx3.intave.block.state.property.BlockStateProperties.FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.POWERED;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.shape.BlockShapes.rotateAxis;

public class LightningRodBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(3.0F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();
	private static final Map<Axis, BlockShape> SHAPES = rotateAxis(column(4, 0, 16));

	static boolean appliesTo(Material material) {
		String name = material.name();
		return name.startsWith("WAXED_") && name.endsWith("_LIGHTNING_ROD");
	}

	LightningRodBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(FACING, Direction.UP);
		builder.add(POWERED, false);
		builder.add(WATERLOGGED, false);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return SHAPES.get(state.property(FACING).axis());
	}
}

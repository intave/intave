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
import de.jpx3.intave.block.shape.ShiftedBlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.DripstoneThickness;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.state.property.BlockStateProperties.*;

public abstract class PointedBlock extends Block {
	private final BlockShape mergedTip;
	private final BlockShape tipUp;
	private final BlockShape tipDown;
	private final BlockShape frustum;
	private final BlockShape middle;
	private final BlockShape base;

	PointedBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
		mergedTip = spike(properties, 6, 0, 16);
		tipUp = spike(properties, 6, 0, 11);
		tipDown = spike(properties, 6, 5, 16);
		frustum = spike(properties, 8, 0, 16);
		middle = spike(properties, 10, 0, 16);
		base = spike(properties, 12, 0, 16);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(SPELEOTHEM_THICKNESS, DripstoneThickness.TIP);
		builder.add(VERTICAL_DIRECTION, Direction.UP);
		builder.add(WATERLOGGED, false);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		switch (state.property(SPELEOTHEM_THICKNESS)) {
			case TIP_MERGE: return mergedTip;
			case TIP: return state.property(VERTICAL_DIRECTION) == Direction.UP ? tipUp : tipDown;
			case FRUSTUM: return frustum;
			case MIDDLE: return middle;
			default: return base;
		}
	}

	private static BlockShape spike(BlockProperties properties, int width, int minY, int maxY) {
		BlockShape shape = column(width, minY, maxY);
		if (properties.offsetType() == BlockProperties.OffsetType.NONE) {
			return shape;
		}
		return new ShiftedBlockShape(shape, properties);
	}
}

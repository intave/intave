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
import de.jpx3.intave.share.DoubleBlockHalf;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.state.property.BlockStateProperties.AGE_4;
import static de.jpx3.intave.block.state.property.BlockStateProperties.DOUBLE_BLOCK_HALF;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.shape.BlockShapes.emptyShape;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_5;

public final class PitcherCropBlock extends Block {
	private static final BlockShape BULB = column(6, -1, 3);
	private static final BlockShape YOUNG = column(10, -1, 14);
	private static final BlockShape BOTTOM = column(10, -1, 16);
	private static final BlockShape STEM = column(10, 0, 11);
	private static final BlockShape FLOWER = column(10, 0, 15);
	private static final BlockShape ROOTS = column(10, -1, 5);

	static boolean appliesTo(Material material) {
		return material == Material.PITCHER_CROP;
	}

	PitcherCropBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.NO_COLLISION, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(AGE_4, 0);
		builder.add(DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		int age = state.property(AGE_4);
		if (state.property(DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
			if (age < 3 && user.protocolVersion() >= VER_1_21_5) {
				return emptyShape();
			}
			return age == 3 ? STEM : FLOWER;
		}
		switch (age) {
			case 0: return BULB;
			case 1: return YOUNG;
			default: return BOTTOM;
		}
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		boolean upper = state.property(DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER;
		if (state.property(AGE_4) == 0 && (!upper || user.protocolVersion() < VER_1_21_5)) {
			return BULB;
		}
		return upper ? emptyShape() : ROOTS;
	}
}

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

import static de.jpx3.intave.block.state.property.BlockStateProperties.AGE_7;
import static de.jpx3.intave.block.shape.BlockShapes.height;
import static de.jpx3.intave.block.shape.BlockShapes.originCube;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;

public class CropBlock extends BushBlock {
	private static final BlockShape LEGACY = height(4);
	private static final BlockShape[] WHEAT = {
		height(2), LEGACY, height(6), height(8), height(10), height(12), height(14), originCube()
	};
	private static final BlockShape[] ROOTS = {
		height(2), height(3), height(4), height(5), height(6), height(7), height(8), height(9)
	};

	static boolean appliesTo(Material material) {
		return material == Material.WHEAT;
	}

	CropBlock(Material material, StateDefinition definition) {
		super(material, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(AGE_7, 0);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(AGE_7, metadata);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		if (user.protocolVersion() < VER_1_9) {
			return LEGACY;
		}
		BlockShape[] growth = material() == Material.WHEAT ? WHEAT : ROOTS;
		return growth[state.property(AGE_7)];
	}
}

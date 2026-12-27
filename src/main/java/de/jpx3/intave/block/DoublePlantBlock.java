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

import static de.jpx3.intave.block.state.property.BlockStateProperties.DOUBLE_BLOCK_HALF;
import static de.jpx3.intave.block.shape.BlockShapes.originCube;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_11;

public class DoublePlantBlock extends BushBlock {
	static boolean appliesTo(Material material) {
		return material == Material.TALL_GRASS
			|| material == Material.LARGE_FERN
			|| material == Material.PITCHER_PLANT;
	}

	DoublePlantBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.OFFSET_PLANT, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_11) {
			return BlockProperties.NO_COLLISION;
		}
		return super.properties(protocolVersion);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(DOUBLE_BLOCK_HALF, (metadata & 8) != 0 ? DoubleBlockHalf.UPPER : DoubleBlockHalf.LOWER);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return originCube();
	}
}

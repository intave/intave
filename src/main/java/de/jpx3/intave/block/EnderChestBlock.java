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
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_4;

public final class EnderChestBlock extends Block {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder()
		.hardness(22.5F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(22.5F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape SHAPE = column(14, 0, 14);

	static boolean appliesTo(Material material) {
		return material == Material.ENDER_CHEST;
	}

	EnderChestBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_21_4) {
			return LEGACY_PROPERTIES;
		}
		return super.properties(protocolVersion);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		if (!builder.isLegacy()) {
			builder.add(WATERLOGGED, false);
		}
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(HORIZONTAL_FACING, Direction.getFront(metadata));
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return SHAPE;
	}
}

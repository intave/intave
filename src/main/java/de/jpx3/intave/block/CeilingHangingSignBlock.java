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

import static de.jpx3.intave.block.state.property.BlockStateProperties.ATTACHED;
import static de.jpx3.intave.block.state.property.BlockStateProperties.ROTATION_16;
import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_1_1;

public final class CeilingHangingSignBlock extends SignBlock {
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(1.0F).noCollision().build();
	private static final BlockShape NORTH_SOUTH = box(1, 0, 7, 15, 10, 9);
	private static final BlockShape EAST_WEST = box(7, 0, 1, 9, 10, 15);
	private static final BlockShape DIAGONAL = column(10, 0, 16);

	static boolean appliesTo(Material material) {
		return material.name().endsWith("_HANGING_SIGN") && !WallHangingSignBlock.appliesTo(material);
	}

	CeilingHangingSignBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		super.createBlockStateDefinition(builder);
		builder.add(ROTATION_16, builder.protocolVersion() >= VER_26_1_1 ? 8 : 0);
		builder.add(ATTACHED, false);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		switch (state.property(ROTATION_16) % 8) {
			case 0: return NORTH_SOUTH;
			case 4: return EAST_WEST;
			default: return DIAGONAL;
		}
	}
}

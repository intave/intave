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

import java.util.Map;

import static de.jpx3.intave.block.state.property.BlockStateProperties.AGE_2;
import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.rotateHorizontal;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_11;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;

public final class CocoaBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.2F)
		.doesNotSuffocate()
		.build();
	private static final Map<Direction, BlockShape> SMALL = rotateHorizontal(box(6, 7, 1, 10, 12, 5));
	private static final Map<Direction, BlockShape> MEDIUM = rotateHorizontal(box(5, 5, 1, 11, 12, 7));
	private static final Map<Direction, BlockShape> LARGE = rotateHorizontal(box(4, 3, 1, 12, 12, 9));

	static boolean appliesTo(Material material) {
		return material == Material.COCOA;
	}

	CocoaBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(AGE_2, 0);
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(HORIZONTAL_FACING, Direction.getHorizontal(metadata & 3))
			.withProperty(AGE_2, metadata >> 2);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		Direction facing = state.property(HORIZONTAL_FACING);
		switch (state.property(AGE_2)) {
			case 0: return SMALL.get(facing);
			case 1: return MEDIUM.get(facing);
			default:
				int protocol = user.protocolVersion();
				return (protocol >= VER_1_9 && protocol < VER_1_11 ? MEDIUM : LARGE).get(facing);
		}
	}
}

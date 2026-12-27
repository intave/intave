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
import de.jpx3.intave.share.AttachFace;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.Map;

import static de.jpx3.intave.block.state.property.BlockStateProperties.ATTACH_FACE;
import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.POWERED;
import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.shape.BlockShapes.rotateHorizontal;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;

public final class LeverBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(0.5F).noCollision().build();
	private static final Map<Direction, BlockShape> FLOOR = rotateHorizontal(box(5, 0, 4, 11, 6, 12));
	private static final Map<Direction, BlockShape> WALL = rotateHorizontal(box(5, 4, 10, 11, 12, 16));
	private static final Map<Direction, BlockShape> CEILING = rotateHorizontal(box(5, 10, 4, 11, 16, 12));
	private static final BlockShape LEGACY_FLOOR = column(8, 0, 9.6F);
	private static final BlockShape LEGACY_CEILING = column(8, 6.4F, 16);
	private static final Map<Direction, BlockShape> LEGACY_WALL = rotateHorizontal(box(5, 3.2F, 10, 11, 12.8F, 16));

	static boolean appliesTo(Material material) {
		return material == Material.LEVER;
	}

	LeverBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(ATTACH_FACE, AttachFace.WALL);
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		builder.add(POWERED, false);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(ATTACH_FACE, legacyFace(metadata & 7))
			.withProperty(HORIZONTAL_FACING, legacyFacing(metadata & 7))
			.withProperty(POWERED, (metadata & 8) != 0);
	}

	private static AttachFace legacyFace(int side) {
		switch (side) {
			case 0:
			case 7:
				return AttachFace.CEILING;
			case 5:
			case 6:
				return AttachFace.FLOOR;
			default:
				return AttachFace.WALL;
		}
	}

	private static Direction legacyFacing(int side) {
		switch (side) {
			case 0:
			case 6:
				return Direction.WEST;
			case 5:
			case 7:
				return Direction.NORTH;
			default:
				return Direction.getFront(6 - side);
		}
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		Direction facing = state.property(HORIZONTAL_FACING);
		boolean legacy = user.protocolVersion() < VER_1_13;
		switch (state.property(ATTACH_FACE)) {
			case FLOOR: return legacy ? LEGACY_FLOOR : FLOOR.get(facing);
			case CEILING: return legacy ? LEGACY_CEILING : CEILING.get(facing);
			default: return (legacy ? LEGACY_WALL : WALL).get(facing);
		}
	}
}

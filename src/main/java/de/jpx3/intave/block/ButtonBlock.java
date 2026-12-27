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
import static de.jpx3.intave.block.shape.BlockShapes.rotateHorizontal;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;

public final class ButtonBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(0.5F).noCollision().build();
	private static final BlockShape UNSUPPORTED_FACE = box(5, 6, 6, 11, 10, 10);
	private static final ButtonShapes PRESSED = new ButtonShapes(1);
	private static final ButtonShapes RELEASED = new ButtonShapes(2);

	static boolean appliesTo(Material material) {
		return material.name().endsWith("_BUTTON");
	}

	ButtonBlock(Material material, StateDefinition definition) {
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
		int side = metadata & 7;
		AttachFace face = legacyFace(side);
		Direction facing = face == AttachFace.WALL ? Direction.getFront(6 - side) : Direction.NORTH;
		return defaultBlockState()
			.withProperty(ATTACH_FACE, face)
			.withProperty(HORIZONTAL_FACING, facing)
			.withProperty(POWERED, (metadata & 8) != 0);
	}

	private static AttachFace legacyFace(int side) {
		switch (side) {
			case 0: return AttachFace.CEILING;
			case 5: return AttachFace.FLOOR;
			default: return AttachFace.WALL;
		}
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		if (user.protocolVersion() < VER_1_8 && state.property(ATTACH_FACE) != AttachFace.WALL) {
			return UNSUPPORTED_FACE;
		}
		ButtonShapes shapes = state.property(POWERED) ? PRESSED : RELEASED;
		Direction facing = state.property(HORIZONTAL_FACING);
		switch (state.property(ATTACH_FACE)) {
			case FLOOR: return shapes.floor.get(facing);
			case CEILING: return shapes.ceiling.get(facing);
			default: return shapes.wall.get(facing);
		}
	}

	private static final class ButtonShapes {
		private final Map<Direction, BlockShape> floor;
		private final Map<Direction, BlockShape> ceiling;
		private final Map<Direction, BlockShape> wall;

		private ButtonShapes(int thickness) {
			floor = rotateHorizontal(box(5, 0, 6, 11, thickness, 10));
			ceiling = rotateHorizontal(box(5, 16 - thickness, 6, 11, 16, 10));
			wall = rotateHorizontal(box(5, 6, 16 - thickness, 11, 10, 16));
		}
	}
}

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

import static de.jpx3.intave.block.state.property.BlockStateProperties.EXTENDED;
import static de.jpx3.intave.block.state.property.BlockStateProperties.FACING;
import static de.jpx3.intave.block.shape.BlockShapes.height;
import static de.jpx3.intave.block.shape.BlockShapes.originCube;
import static de.jpx3.intave.block.shape.BlockShapes.rotateAll;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_11;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_16;

public final class PistonBaseBlock extends Block {
	private static final BlockProperties BEFORE_1_11 = BlockProperties.builder().hardness(0.5F).doesNotSuffocate().build();
	private static final BlockProperties BEFORE_1_16 = BlockProperties.builder().hardness(0.5F).build();
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(1.5F).build();
	private static final Map<Direction, BlockShape> EXTENDED_SHAPES = rotateAll(height(12));

	static boolean appliesTo(Material material) {
		return material == Material.STICKY_PISTON || material == Material.PISTON;
	}

	PistonBaseBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_11) {
			return BEFORE_1_11;
		}
		if (protocolVersion < VER_1_16) {
			return BEFORE_1_16;
		}
		return super.properties(protocolVersion);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(EXTENDED, false);
		builder.add(FACING, Direction.NORTH);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(FACING, Direction.getFront(metadata & 7))
			.withProperty(EXTENDED, (metadata & 8) != 0);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return state.property(EXTENDED) ? EXTENDED_SHAPES.get(state.property(FACING)) : originCube();
	}
}

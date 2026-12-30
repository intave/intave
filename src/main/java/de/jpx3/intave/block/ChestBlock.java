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
import de.jpx3.intave.block.shape.ShapeCacheBehavior;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.ChestType;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Plane;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.Map;

import static de.jpx3.intave.block.state.property.BlockStateProperties.CHEST_TYPE;
import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.shape.BlockShapes.rotateHorizontal;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;

public class ChestBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(2.5F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape SINGLE = column(14, 0, 14);
	private static final Map<Direction, BlockShape> JOINED = rotateHorizontal(box(1, 0, 0, 15, 14, 15));

	static boolean appliesTo(Material material) {
		return material == Material.CHEST;
	}

	ChestBlock(Material material, StateDefinition definition) {
		this(material, PROPERTIES, definition);
	}

	ChestBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
	}

	@Override
	public ShapeCacheBehavior shapeCacheBehavior(int protocolVersion) {
		return protocolVersion < VER_1_13 ? ShapeCacheBehavior.NEIGHBORS : ShapeCacheBehavior.STATE;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		builder.add(CHEST_TYPE, ChestType.SINGLE);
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
		if (user.protocolVersion() < VER_1_13) {
			for (Direction direction : Plane.HORIZONTAL) {
				if (world.stateAt(position.offset(direction)).material() == material()) {
					return JOINED.get(direction);
				}
			}
			return SINGLE;
		}
		ChestType type = state.property(CHEST_TYPE);
		if (type == ChestType.SINGLE) {
			return SINGLE;
		}
		Direction facing = state.property(HORIZONTAL_FACING);
		return JOINED.get(type == ChestType.LEFT ? facing.rotateY() : facing.rotateYCCW());
	}
}

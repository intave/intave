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
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;

public final class ChorusPlantBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.4F)
		.doesNotSuffocate()
		.build();
	private static final FaceShapes SHAPES = new FaceShapes(column(10, 3, 13), box(3, 13, 3, 13, 16, 13));
	private static final BlockShape[] LEGACY_OUTLINES = SHAPES.localBounds();

	static boolean appliesTo(Material material) {
		return material == Material.CHORUS_PLANT;
	}

	ChorusPlantBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public ShapeCacheBehavior shapeCacheBehavior(int protocolVersion) {
		return protocolVersion < VER_1_13 ? ShapeCacheBehavior.NEIGHBORS : ShapeCacheBehavior.STATE;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(DOWN, false);
		builder.add(EAST, false);
		builder.add(NORTH, false);
		builder.add(SOUTH, false);
		builder.add(UP, false);
		builder.add(WEST, false);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		if (user.protocolVersion() < VER_1_13) {
			return LEGACY_OUTLINES[legacyConnections(world, position)];
		}
		return SHAPES.get(state);
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return user.protocolVersion() < VER_1_13 ? SHAPES.get(legacyConnections(world, position)) : SHAPES.get(state);
	}

	private static int legacyConnections(World world, BlockPosition position) {
		int mask = 0;
		for (Direction direction : Direction.values()) {
			Material neighbor = world.stateAt(position.offset(direction)).material();
			if (neighbor == Material.CHORUS_PLANT || neighbor == Material.CHORUS_FLOWER
				|| (direction == Direction.DOWN && neighbor == Material.END_STONE)) {
				mask |= FaceShapes.bit(direction);
			}
		}
		return mask;
	}
}

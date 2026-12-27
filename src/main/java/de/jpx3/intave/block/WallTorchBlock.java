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

import java.util.EnumMap;
import java.util.Map;

import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.rotateHorizontal;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;

public class WallTorchBlock extends Block {
	private static final Map<Direction, BlockShape> MODERN = rotateHorizontal(box(5.5, 3, 11, 10.5, 13, 16));
	private static final Map<Direction, BlockShape> LEGACY = new EnumMap<>(Direction.class);

	static {
		// Mirror the original float bounds without rotating a rounded edge a second time.
		LEGACY.put(Direction.NORTH, box(5.6F, 3.2F, 11.2F, 10.4F, 12.8F, 16));
		LEGACY.put(Direction.SOUTH, box(5.6F, 3.2F, 0, 10.4F, 12.8F, 4.8F));
		LEGACY.put(Direction.WEST, box(11.2F, 3.2F, 5.6F, 16, 12.8F, 10.4F));
		LEGACY.put(Direction.EAST, box(0, 3.2F, 5.6F, 4.8F, 12.8F, 10.4F));
	}

	static boolean appliesTo(Material material) {
		return material == Material.WALL_TORCH
			|| material == Material.SOUL_WALL_TORCH
			|| material == Material.COPPER_WALL_TORCH;
	}

	WallTorchBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.NO_COLLISION, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(HORIZONTAL_FACING, Direction.getFront(6 - metadata));
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		Map<Direction, BlockShape> shapes = user.protocolVersion() >= VER_1_13 ? MODERN : LEGACY;
		return shapes.get(state.property(HORIZONTAL_FACING));
	}
}

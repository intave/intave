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
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.PistonType;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.state.property.BlockStateProperties.FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.PISTON_TYPE;
import static de.jpx3.intave.block.shape.BlockShapes.emptyShape;
import static de.jpx3.intave.block.shape.BlockShapes.originCube;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;

public final class MovingPistonBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(-1.0F)
		.doesNotSuffocate()
		.build();

	static boolean appliesTo(Material material) {
		return material == Material.MOVING_PISTON;
	}

	MovingPistonBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public ShapeCacheBehavior shapeCacheBehavior(int protocolVersion) {
		return ShapeCacheBehavior.DYNAMIC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(FACING, Direction.NORTH);
		builder.add(PISTON_TYPE, PistonType.NORMAL);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(FACING, Direction.getFront(metadata & 7))
			.withProperty(PISTON_TYPE, (metadata & 8) != 0 ? PistonType.STICKY : PistonType.NORMAL);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return user.protocolVersion() < VER_1_13 ? originCube() : emptyShape();
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return emptyShape();
	}

	@Override
	public BlockShape collisionShape(
		User user, BlockState state, World world, BlockPosition position, SimulationEnvironment environment
	) {
		BlockShape moving = environment.pistonTick().collisionAt(position.getX(), position.getY(), position.getZ());
		return moving == null ? emptyShape() : moving.toLocalSpace(position);
	}
}

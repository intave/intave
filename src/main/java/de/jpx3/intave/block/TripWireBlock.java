/*
 * Copyright 2027 Intave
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
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.height;
import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_2;

public final class TripWireBlock extends Block {
	private static final BlockShape GROUND = height(1.5);
	private static final BlockShape LOOSE = height(8);
	private static final BlockShape TAUT = box(0, 1, 0, 16, 2.5, 16);

	static boolean appliesTo(Material material) {
		return material == Material.TRIPWIRE;
	}

	TripWireBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.NO_COLLISION, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(NORTH, false);
		builder.add(EAST, false);
		builder.add(SOUTH, false);
		builder.add(WEST, false);
		builder.add(POWERED, false);
		builder.add(ATTACHED, false);
		builder.add(DISARMED, false);
		if (builder.protocolVersion() < VER_1_9) {
			builder.add(SUSPENDED, false);
		}
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		BlockState state = defaultBlockState()
			.withProperty(POWERED, (metadata & 1) != 0)
			.withProperty(ATTACHED, (metadata & 4) != 0)
			.withProperty(DISARMED, (metadata & 8) != 0);
		if (state.property(SUSPENDED) != null) {
			state = state.withProperty(SUSPENDED, (metadata & 2) != 0);
		}
		return state;
	}

	@Override
	public BlockShape entityInsideCollisionShape(
		BlockState state, World world, BlockPosition position, SimulationEnvironment environment
	) {
		User user = environment.user();
		return user.protocolVersion() >= VER_1_21_2 ? outlineShape(user, state, world, position) : BlockShapes.originCube();
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		if (user.protocolVersion() < VER_1_9 && Boolean.FALSE.equals(state.property(SUSPENDED))) {
			return GROUND;
		}
		return state.property(ATTACHED) ? TAUT : LOOSE;
	}
}

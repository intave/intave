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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.emptyShape;
import static de.jpx3.intave.block.shape.BlockShapes.originCube;
import static de.jpx3.intave.block.state.property.BlockStateProperties.DRAG;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_14;

public final class BubbleColumnBlock extends Block {
	static boolean appliesTo(Material material) {
		return material == Material.BUBBLE_COLUMN;
	}

	BubbleColumnBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.NO_COLLISION, definition);
	}

	@Override
	public BlockState drainedState(BlockState state) {
		return Blocks.AIR.defaultBlockState();
	}

	@Override
	public Fluid fluidStateOf(BlockState state) {
		return Fluids.WATER_SOURCE;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(DRAG, true);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return user.protocolVersion() < VER_1_14 ? originCube() : emptyShape();
	}

	@Override
	public @Nullable Motion entityInside(
		BlockState state, World world, BlockPosition position,
		SimulationEnvironment environment, Position from, Motion motion, boolean insideBlockOrTooFast
	) {
		if (!insideBlockOrTooFast) {
			return null;
		}
		User user = environment.user();
		BlockPosition above = position.above();
		BlockState upper = world.stateAt(above);
		boolean openSurface = user.meta().protocol().bubbleColumnSurfaceUsesCollisionAndFluid()
			? upper.fluid().isDry() && upper.collisionShape(user, world, above, environment).isEmpty()
			: upper.material().isAir();
		boolean downward = state.property(DRAG);
		double speed = motion.motionY;
		if (openSurface) {
			speed = downward ? Math.max(-0.9D, speed - 0.03D) : Math.min(1.8D, speed + 0.1D);
		} else {
			speed = downward ? Math.max(-0.3D, speed - 0.03D) : Math.min(0.7D, speed + 0.06D);
			environment.resetFallDistance();
		}
		return new Motion(motion.motionX, speed, motion.motionZ);
	}

}

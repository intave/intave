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
import de.jpx3.intave.block.shape.ShapeCacheBehavior;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.module.tracker.entity.StriderEntity;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.emptyShape;
import static de.jpx3.intave.block.shape.BlockShapes.height;
import static de.jpx3.intave.block.shape.BlockShapes.originCube;
import static de.jpx3.intave.block.state.property.BlockStateProperties.LEVEL;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_14;

public final class LiquidBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(100.0F)
		.noCollision()
		.build();
	private static final BlockShape LAVA_SURFACE = height(8);
	private static final BlockShape[] LEVEL_SHAPES = new BlockShape[8];

	static {
		for (int level = 0; level < LEVEL_SHAPES.length; level++) {
			LEVEL_SHAPES[level] = height(Fluids.water(level).height() * 16);
		}
	}

	static boolean appliesTo(Material material) {
		return material.isLiquid();
	}

	LiquidBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public ShapeCacheBehavior shapeCacheBehavior(int protocolVersion) {
		if (material() == Material.LAVA) {
			return ShapeCacheBehavior.DYNAMIC;
		}
		return protocolVersion >= VER_1_13 && protocolVersion < VER_1_14 ? ShapeCacheBehavior.NEIGHBORS : ShapeCacheBehavior.STATE;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(LEVEL, 0);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(LEVEL, metadata);
	}

	@Override
	public @Nullable BlockState drainedState(BlockState state) {
		return state.fluid().isSource() ? Blocks.AIR.defaultBlockState() : null;
	}

	@Override
	public Fluid fluidStateOf(BlockState state) {
		int level = state.property(LEVEL);
		return material() == Material.WATER ? Fluids.water(level) : Fluids.lava(level);
	}

	@Override
	public boolean canCollideCheck(BlockState state, boolean hitIfLiquid) {
		return hitIfLiquid && state.property(LEVEL) == 0;
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		int protocol = user.protocolVersion();
		if (protocol >= VER_1_14) {
			return emptyShape();
		}
		if (protocol < VER_1_13 || state.fluid().similarTo(world.stateAt(position.up()).fluid())) {
			return originCube();
		}
		int level = state.property(LEVEL);
		return LEVEL_SHAPES[level >= 8 ? 0 : level];
	}

	@Override
	public BlockShape collisionShape(
		User user, BlockState state, World world, BlockPosition position, SimulationEnvironment environment
	) {
		if (material() != Material.LAVA || !(environment.mount() instanceof StriderEntity)
			|| !StriderEntity.aboveLavaSurface(environment.boundingBox().minY, position.getY())) {
			return emptyShape();
		}
		return world.fluidAt(position).isSource() && !world.fluidAt(position.up()).isOfLava() ? LAVA_SURFACE : emptyShape();
	}

	@Override
	public @Nullable Motion entityInside(
		BlockState state, World world, BlockPosition position,
		SimulationEnvironment environment, Position from, Motion motion, boolean insideBlockOrTooFast
	) {
		ProtocolMetadata protocol = environment.user().meta().protocol();
		if (state.material() == Material.LAVA && protocol.aquaticUpdate() && !protocol.usesCombinedFluidInteraction()) {
			if (protocol.fluidHeightBasedLavaMovement()) {
				updateLavaDepth(world, environment, protocol, position, state.fluid());
			} else {
				environment.setInLava(true);
			}
		}
		return null;
	}

	private void updateLavaDepth(
		World world,
		SimulationEnvironment environment,
		ProtocolMetadata protocol,
		BlockPosition location,
		Fluid fluid
	) {
		BoundingBox entityBox = environment.boundingBox();
		BoundingBox interactionBox = entityBox.shrink(0.001D);
		int blockX = location.getX();
		int blockY = location.getY();
		int blockZ = location.getZ();
		if (interactionBox.maxX <= blockX || interactionBox.minX >= blockX + 1.0D
			|| interactionBox.maxY <= blockY || interactionBox.minY >= blockY + 1.0D
			|| interactionBox.maxZ <= blockZ || interactionBox.minZ >= blockZ + 1.0D) {
			return;
		}

		Fluid fluidAbove = world.stateAt(location.above()).fluid();
		float fluidHeight = fluid.similarTo(fluidAbove) ? 1.0F : fluid.height();
		double fluidSurfaceY = protocol.fluidHeightUsesDoublePrecision()
			? blockY + (double) fluidHeight
			: (double) ((float) blockY + fluidHeight);
		if (fluidSurfaceY < interactionBox.minY) {
			return;
		}

		double depthBaseY = protocol.refreshesFluidStateAfterMove()
			? entityBox.minY
			: interactionBox.minY;
		double lavaDepth = fluidSurfaceY - depthBaseY;
		if (lavaDepth > environment.lavaDepth()) {
			environment.setLavaDepth(lavaDepth);
		}
	}
}

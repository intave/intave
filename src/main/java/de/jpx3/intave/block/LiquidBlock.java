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

import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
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
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(LEVEL, 0);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(LEVEL, metadata);
	}

	@Override
	public Fluid fluidStateOf(BlockState state) {
		int level = state.property(LEVEL);
		return material() == Material.WATER ? Fluids.water(level) : Fluids.lava(level);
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
}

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

import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13_1;

public final class ConduitBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(3.0F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape SHAPE = column(6, 5, 11);

	static boolean appliesTo(Material material) {
		return material == Material.CONDUIT;
	}

	ConduitBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public Fluid fluidStateOf(BlockState state) {
		// In 1.13.0 this block always held water and had no WATERLOGGED property.
		return Boolean.FALSE.equals(state.property(WATERLOGGED)) ? Fluid.dry() : Fluids.WATER_SOURCE;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		if (builder.protocolVersion() >= VER_1_13_1) {
			builder.add(WATERLOGGED, true);
		}
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return SHAPE;
	}
}

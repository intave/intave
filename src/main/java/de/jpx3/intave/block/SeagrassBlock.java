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

import static de.jpx3.intave.block.shape.BlockShapes.column;

public final class SeagrassBlock extends Block {
	private static final BlockShape SHAPE = column(12, 0, 12);

	static boolean appliesTo(Material material) {
		return material == Material.SEAGRASS;
	}

	SeagrassBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.NO_COLLISION, definition);
	}

	@Override
	public Fluid fluidStateOf(BlockState state) {
		return Fluids.WATER_SOURCE;
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return SHAPE;
	}
}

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
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;

import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;

public final class CoralPlantBlock extends BaseCoralPlantBlock {
	static boolean appliesTo(Material material) {
		String name = material.name();
		return name.endsWith("_CORAL") && !name.startsWith("DEAD_");
	}

	CoralPlantBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.NO_COLLISION, definition);
	}

	@Override
	public Fluid fluidStateOf(BlockState state) {
		// In 1.13.0 this block always held water and had no WATERLOGGED property.
		return Boolean.FALSE.equals(state.property(WATERLOGGED)) ? Fluid.dry() : Fluids.WATER_SOURCE;
	}
}

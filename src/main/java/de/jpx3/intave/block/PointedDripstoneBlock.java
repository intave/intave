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

import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.DripstoneThickness;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;

public final class PointedDripstoneBlock extends PointedBlock {
	static boolean appliesTo(Material material) {
		return material == Material.POINTED_DRIPSTONE;
	}

	PointedDripstoneBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.OFFSET_SPIKE, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(SPELEOTHEM_THICKNESS, DripstoneThickness.TIP);
		builder.add(VERTICAL_DIRECTION, Direction.UP);
		builder.add(WATERLOGGED, false);
	}
}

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

import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;

public final class CalibratedSculkSensorBlock extends SculkSensorBlock {
	static boolean appliesTo(Material material) {
		return material == Material.CALIBRATED_SCULK_SENSOR;
	}

	CalibratedSculkSensorBlock(Material material, StateDefinition definition) {
		super(material, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		super.createBlockStateDefinition(builder);
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
	}
}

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

import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.RailShape;

import static de.jpx3.intave.block.state.property.BlockStateProperties.RAIL_SHAPE;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_17;

public final class RailBlock extends BaseRailBlock {
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(0.7F).noCollision().build();

	static boolean appliesTo(Material material) {
		return material == Material.RAIL;
	}

	RailBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(RAIL_SHAPE, RailShape.NORTH_SOUTH);
		if (builder.protocolVersion() >= VER_1_17) {
			builder.add(WATERLOGGED, false);
		}
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(RAIL_SHAPE, RAIL_SHAPE.possibleValues().get(metadata));
	}
}

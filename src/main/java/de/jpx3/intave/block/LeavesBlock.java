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

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_19;

public class LeavesBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.2F)
		.doesNotSuffocate()
		.build();

	static boolean appliesTo(Material material) {
		return material == Material.SPRUCE_LEAVES;
	}

	LeavesBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		if (builder.isLegacy()) {
			builder.add(CHECK_DECAY, true);
			builder.add(DECAYABLE, true);
			return;
		}
		builder.add(DISTANCE, 7);
		builder.add(PERSISTENT, false);
		if (builder.protocolVersion() >= VER_1_19) {
			builder.add(WATERLOGGED, false);
		}
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(CHECK_DECAY, (metadata & 8) != 0)
			.withProperty(DECAYABLE, (metadata & 4) == 0);
	}
}

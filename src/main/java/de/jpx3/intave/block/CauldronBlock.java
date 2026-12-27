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

import static de.jpx3.intave.block.state.property.BlockStateProperties.LEVEL_CAULDRON_WITH_EMPTY;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_17;

public final class CauldronBlock extends AbstractCauldronBlock {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(2.0F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();

	static boolean appliesTo(Material material) {
		return material == Material.CAULDRON;
	}

	CauldronBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		if (builder.protocolVersion() < VER_1_17) {
			builder.add(LEVEL_CAULDRON_WITH_EMPTY, 0);
		}
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(LEVEL_CAULDRON_WITH_EMPTY, metadata);
	}

	@Override
	public Material stateMaterial(BlockState state) {
		Integer level = state.property(LEVEL_CAULDRON_WITH_EMPTY);
		return level != null && level > 0 ? Material.WATER_CAULDRON : Material.CAULDRON;
	}
}

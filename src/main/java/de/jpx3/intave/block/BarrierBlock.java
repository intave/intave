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

import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_20_2;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_16;

public final class BarrierBlock extends Block {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder()
		.hardness(-1.0F)
		.requiresCorrectTool()
		.build();
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(-1.0F).build();

	static boolean appliesTo(Material material) {
		return material == Material.BARRIER;
	}

	BarrierBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_16) {
			return LEGACY_PROPERTIES;
		}
		return super.properties(protocolVersion);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		if (builder.protocolVersion() >= VER_1_20_2) {
			builder.add(WATERLOGGED, false);
		}
	}
}

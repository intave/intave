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

import static de.jpx3.intave.block.state.property.BlockStateProperties.UNSTABLE;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13_1;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;

public final class TntBlock extends Block {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder().doesNotSuffocate().build();

	static boolean appliesTo(Material material) {
		return material == Material.TNT;
	}

	TntBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.DEFAULT, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_8) {
			return LEGACY_PROPERTIES;
		}
		return super.properties(protocolVersion);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		if (builder.isLegacy() || builder.protocolVersion() >= VER_1_13_1) {
			builder.add(UNSTABLE, false);
		}
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(UNSTABLE, (metadata & 1) != 0);
	}
}

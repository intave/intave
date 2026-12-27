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
import de.jpx3.intave.share.VaultState;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21;

public final class VaultBlock extends Block {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder()
		.hardness(50.0F)
		.requiresCorrectTool()
		.build();
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(50.0F).build();

	static boolean appliesTo(Material material) {
		return material == Material.VAULT;
	}

	VaultBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_21) {
			return LEGACY_PROPERTIES;
		}
		return super.properties(protocolVersion);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		builder.add(OMINOUS, false);
		builder.add(VAULT_STATE, VaultState.INACTIVE);
	}
}

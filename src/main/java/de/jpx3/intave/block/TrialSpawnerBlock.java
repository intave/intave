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
import de.jpx3.intave.share.TrialSpawnerState;

import static de.jpx3.intave.block.state.property.BlockStateProperties.OMINOUS;
import static de.jpx3.intave.block.state.property.BlockStateProperties.TRIAL_SPAWNER_STATE;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_20_5;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21;

public final class TrialSpawnerBlock extends Block {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder()
		.hardness(50.0F)
		.requiresCorrectTool()
		.build();
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(50.0F).build();

	static boolean appliesTo(Material material) {
		return material == Material.TRIAL_SPAWNER;
	}

	TrialSpawnerBlock(Material material, StateDefinition definition) {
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
		builder.add(TRIAL_SPAWNER_STATE, TrialSpawnerState.INACTIVE);
		if (builder.protocolVersion() >= VER_1_20_5) {
			builder.add(OMINOUS, false);
		}
	}
}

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
import de.jpx3.intave.share.Creaking;
import de.jpx3.intave.share.CreakingHeartState;
import de.jpx3.intave.share.Direction.Axis;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_4;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_5;

public final class CreakingHeartBlock extends Block {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder().hardness(5.0F).build();
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(10.0F).build();

	static boolean appliesTo(Material material) {
		return material == Material.CREAKING_HEART;
	}

	CreakingHeartBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_21_4) {
			return LEGACY_PROPERTIES;
		}
		return super.properties(protocolVersion);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(AXIS, Axis.Y_AXIS);
		if (builder.protocolVersion() < VER_1_21_4) {
			builder.add(CREAKING, Creaking.DISABLED);
			return;
		}
		builder.add(NATURAL, false);
		if (builder.protocolVersion() >= VER_1_21_5) {
			builder.add(CREAKING_HEART_STATE, CreakingHeartState.UPROOTED);
		} else {
			builder.add(ACTIVE, false);
		}
	}
}

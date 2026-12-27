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
import de.jpx3.intave.share.Direction;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;

public final class CommandBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(-1.0F)
		.requiresCorrectTool()
		.build();

	static boolean appliesTo(Material material) {
		return material == Material.COMMAND_BLOCK
			|| material == Material.REPEATING_COMMAND_BLOCK
			|| material == Material.CHAIN_COMMAND_BLOCK;
	}

	CommandBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		if (builder.protocolVersion() < VER_1_9) {
			builder.add(TRIGGERED, false);
			return;
		}
		builder.add(CONDITIONAL, false);
		builder.add(FACING, Direction.NORTH);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		BlockState state = defaultBlockState();
		if (state.property(TRIGGERED) != null) {
			return state.withProperty(TRIGGERED, (metadata & 1) != 0);
		}
		return state.withProperty(FACING, Direction.getFront(metadata & 7))
			.withProperty(CONDITIONAL, (metadata & 8) != 0);
	}
}

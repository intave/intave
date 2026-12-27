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
import de.jpx3.intave.share.StructureMode;

import static de.jpx3.intave.block.state.property.BlockStateProperties.STRUCTUREBLOCK_MODE;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_17;

public final class StructureBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(-1.0F)
		.requiresCorrectTool()
		.build();

	static boolean appliesTo(Material material) {
		return material == Material.STRUCTURE_BLOCK;
	}

	StructureBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(STRUCTUREBLOCK_MODE, builder.protocolVersion() >= VER_1_17 ? StructureMode.LOAD : StructureMode.SAVE);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(STRUCTUREBLOCK_MODE, STRUCTUREBLOCK_MODE.possibleValues().get(metadata));
	}
}

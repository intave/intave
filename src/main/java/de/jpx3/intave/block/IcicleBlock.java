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

import static de.jpx3.intave.block.state.property.BlockStateProperties.ATTACHED;

public final class IcicleBlock extends PointedBlock {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.5F)
		.doesNotSuffocate()
		.maxHorizontalOffset(0.125F)
		.build();

	static boolean appliesTo(Material material) {
		return material == Material.ICICLE;
	}

	IcicleBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		super.createBlockStateDefinition(builder);
		builder.add(ATTACHED, false);
	}
}

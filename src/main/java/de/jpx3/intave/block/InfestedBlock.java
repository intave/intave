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

import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_17;

public final class InfestedBlock extends Block {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder().hardness(0.75F).build();

	static boolean appliesTo(Material material) {
		return material.name().startsWith("INFESTED_") && !InfestedRotatedPillarBlock.appliesTo(material);
	}

	private static BlockProperties propertiesFor(Material material) {
		if (material == Material.INFESTED_COBBLESTONE) {
			return BlockProperties.builder().hardness(1.0F).build();
		}
		return BlockProperties.builder().hardness(0.75F).build();
	}

	InfestedBlock(Material material, StateDefinition definition) {
		super(material, propertiesFor(material), definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_13) {
			return LEGACY_PROPERTIES;
		}
		if (protocolVersion < VER_1_17) {
			return BlockProperties.DEFAULT;
		}
		return super.properties(protocolVersion);
	}
}

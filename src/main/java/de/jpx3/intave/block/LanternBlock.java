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

import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.state.property.BlockStateProperties.HANGING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.shape.BlockShapes.merge;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_16_2;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_4;

public class LanternBlock extends Block {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder()
		.hardness(3.5F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(3.5F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape STANDING = merge(column(6, 0, 7), column(4, 7, 9));
	private static final BlockShape SUSPENDED = merge(column(6, 1, 8), column(4, 8, 10));

	static boolean appliesTo(Material material) {
		String name = material.name();
		return material == Material.LANTERN || material == Material.SOUL_LANTERN
			|| (name.startsWith("WAXED_") && name.endsWith("_COPPER_LANTERN"));
	}

	LanternBlock(Material material, StateDefinition definition) {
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
		builder.add(HANGING, false);
		if (builder.protocolVersion() >= VER_1_16_2) {
			builder.add(WATERLOGGED, false);
		}
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return state.property(HANGING) ? SUSPENDED : STANDING;
	}
}

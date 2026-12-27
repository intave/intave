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

import static de.jpx3.intave.block.state.property.BlockStateProperties.HAS_BOTTLE_0;
import static de.jpx3.intave.block.state.property.BlockStateProperties.HAS_BOTTLE_1;
import static de.jpx3.intave.block.state.property.BlockStateProperties.HAS_BOTTLE_2;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.shape.BlockShapes.height;
import static de.jpx3.intave.block.shape.BlockShapes.merge;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_4;

public final class BrewingStandBlock extends Block {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder()
		.hardness(0.5F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.5F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape BASE = height(2);
	private static final BlockShape STEM = column(2, 2, 14);
	private static final BlockShape LEGACY = merge(BASE, STEM);
	private static final BlockShape SHAPE = merge(column(14, 0, 2), STEM);

	static boolean appliesTo(Material material) {
		return material == Material.BREWING_STAND;
	}

	BrewingStandBlock(Material material, StateDefinition definition) {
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
		builder.add(HAS_BOTTLE_0, false);
		builder.add(HAS_BOTTLE_1, false);
		builder.add(HAS_BOTTLE_2, false);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(HAS_BOTTLE_0, (metadata & 1) != 0)
			.withProperty(HAS_BOTTLE_1, (metadata & 2) != 0)
			.withProperty(HAS_BOTTLE_2, (metadata & 4) != 0);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return user.protocolVersion() < VER_1_13 ? BASE : SHAPE;
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return user.protocolVersion() < VER_1_13 ? LEGACY : SHAPE;
	}
}

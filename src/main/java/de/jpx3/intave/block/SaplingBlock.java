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

import static de.jpx3.intave.block.state.property.BlockStateProperties.STAGE;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.shape.BlockShapes.legacyColumn;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;

public class SaplingBlock extends BushBlock {
	private static final BlockShape SHAPE = column(12, 0, 12);
	private static final BlockShape LEGACY = legacyColumn(6.4F, 12.8F);

	static boolean appliesTo(Material material) {
		return material.name().endsWith("_SAPLING")
			&& !BambooSaplingBlock.appliesTo(material)
			&& !FlowerPotBlock.appliesTo(material);
	}

	SaplingBlock(Material material, StateDefinition definition) {
		super(material, definition);
	}

	SaplingBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(STAGE, 0);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(STAGE, metadata >> 3);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return user.protocolVersion() < VER_1_13 ? LEGACY : SHAPE;
	}
}

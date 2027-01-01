/*
 * Copyright 2027 Intave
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

import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.shape.BlockShapes.legacyColumn;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_11;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_17;

public final class TallGrassBlock extends BushBlock {
	private static final BlockProperties LEGACY_OFFSET = BlockProperties.builder()
		.noCollision()
		.offsetType(OffsetType.XYZ)
		.maxVerticalOffset(0.2D)
		.build();
	private static final BlockShape SHAPE = column(12, 0, 13);
	private static final BlockShape LEGACY = legacyColumn(6.4F, 12.8F);

	static boolean appliesTo(Material material) {
		return material == Material.SHORT_GRASS || material == Material.FERN;
	}

	TallGrassBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.OFFSET_GRASS, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_11) {
			return BlockProperties.NO_COLLISION;
		}
		return protocolVersion < VER_1_17 ? LEGACY_OFFSET : super.properties(protocolVersion);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return user.protocolVersion() < VER_1_13 ? LEGACY : SHAPE;
	}
}

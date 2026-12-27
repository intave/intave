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
import de.jpx3.intave.block.shape.ShiftedBlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.column;

public final class BambooSaplingBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(1.0F)
		.noCollision()
		.offsetType(BlockProperties.OffsetType.XZ)
		.build();

	private static final BlockShape SHOOT = new ShiftedBlockShape(column(8, 0, 12), PROPERTIES);

	static boolean appliesTo(Material material) {
		return material == Material.BAMBOO_SAPLING;
	}

	BambooSaplingBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return SHOOT;
	}
}

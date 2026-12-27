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

import static de.jpx3.intave.block.shape.BlockShapes.column;

public final class NetherRootsBlock extends Block {
	private static final BlockShape SHAPE = column(12, 0, 13);

	static boolean appliesTo(Material material) {
		return material == Material.WARPED_ROOTS || material == Material.CRIMSON_ROOTS;
	}

	NetherRootsBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.OFFSET_PLANT, definition);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return SHAPE;
	}
}

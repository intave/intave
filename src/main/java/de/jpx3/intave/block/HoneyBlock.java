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

public final class HoneyBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.speedFactor(0.4F)
		.jumpFactor(0.5F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape COLLISION = column(14, 0, 15);

	static boolean appliesTo(Material material) {
		return material == Material.HONEY_BLOCK;
	}

	HoneyBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return COLLISION;
	}
}

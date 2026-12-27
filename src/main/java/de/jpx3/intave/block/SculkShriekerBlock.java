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

import static de.jpx3.intave.block.state.property.BlockStateProperties.CAN_SUMMON;
import static de.jpx3.intave.block.state.property.BlockStateProperties.SHRIEKING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.block.shape.BlockShapes.height;

public final class SculkShriekerBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(3.0F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape COLLISION = height(8);

	static boolean appliesTo(Material material) {
		return material == Material.SCULK_SHRIEKER;
	}

	SculkShriekerBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(CAN_SUMMON, false);
		builder.add(SHRIEKING, false);
		builder.add(WATERLOGGED, false);
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return COLLISION;
	}
}

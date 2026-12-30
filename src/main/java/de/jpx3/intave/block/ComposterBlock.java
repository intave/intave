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
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.state.property.BlockStateProperties.LEVEL_COMPOSTER;

public final class ComposterBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.6F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape[] LEVELS = new BlockShape[9];

	static {
		LEVELS[0] = BlockShapes.openBox(0, 2);
		for (int level = 1; level <= 7; level++) {
			LEVELS[level] = BlockShapes.openBox(0, 1 + level * 2);
		}
		LEVELS[8] = LEVELS[7];
	}

	static boolean appliesTo(Material material) {
		return material == Material.COMPOSTER;
	}

	ComposterBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(LEVEL_COMPOSTER, 0);
	}

	@Override
	public BlockShape interactionShape(User user, BlockState state, World world, BlockPosition position) {
		return BlockShapes.originCube();
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return LEVELS[state.property(LEVEL_COMPOSTER)];
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return LEVELS[0];
	}
}

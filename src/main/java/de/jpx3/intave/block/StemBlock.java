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

import static de.jpx3.intave.block.state.property.BlockStateProperties.AGE_7;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;

public final class StemBlock extends Block {
	private static final BlockShape[] GROWTH = stages(2);
	private static final BlockShape[] LEGACY = stages(4);

	static boolean appliesTo(Material material) {
		return material == Material.PUMPKIN_STEM || material == Material.MELON_STEM;
	}

	StemBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.NO_COLLISION, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(AGE_7, 0);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(AGE_7, metadata);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		BlockShape[] stages = user.protocolVersion() < VER_1_13 ? LEGACY : GROWTH;
		return stages[state.property(AGE_7)];
	}

	private static BlockShape[] stages(int width) {
		BlockShape[] shapes = new BlockShape[8];
		for (int age = 0; age < shapes.length; age++) {
			shapes[age] = column(width, 0, 2 * (age + 1));
		}
		return shapes;
	}
}

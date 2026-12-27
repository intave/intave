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

import static de.jpx3.intave.block.state.property.BlockStateProperties.BITES;
import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;

public final class CakeBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.5F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape[] SLICES = slices(8);
	private static final BlockShape[] LEGACY_COLLISION = slices(7);

	static boolean appliesTo(Material material) {
		return material == Material.CAKE;
	}

	CakeBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(BITES, 0);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(BITES, metadata);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return SLICES[state.property(BITES)];
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		BlockShape[] slices = user.protocolVersion() < VER_1_8 ? LEGACY_COLLISION : SLICES;
		return slices[state.property(BITES)];
	}

	private static BlockShape[] slices(int height) {
		BlockShape[] slices = new BlockShape[7];
		for (int bites = 0; bites < slices.length; bites++) {
			slices[bites] = box(1 + 2 * bites, 0, 1, 15, height, 15);
		}
		return slices;
	}
}

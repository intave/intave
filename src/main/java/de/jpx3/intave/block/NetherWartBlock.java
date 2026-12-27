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

import static de.jpx3.intave.block.state.property.BlockStateProperties.AGE_3;
import static de.jpx3.intave.block.shape.BlockShapes.height;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;

public final class NetherWartBlock extends Block {
	private static final BlockShape[] GROWTH = {height(5), height(8), height(11), height(14)};
	private static final BlockShape LEGACY = height(4);

	static boolean appliesTo(Material material) {
		return material == Material.NETHER_WART;
	}

	NetherWartBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.NO_COLLISION, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(AGE_3, 0);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(AGE_3, metadata);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return user.protocolVersion() < VER_1_9 ? LEGACY : GROWTH[state.property(AGE_3)];
	}
}

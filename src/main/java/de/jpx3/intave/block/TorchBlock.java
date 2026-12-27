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
import static de.jpx3.intave.block.shape.BlockShapes.legacyColumn;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;

public class TorchBlock extends Block {
	private static final BlockShape MODERN = column(4, 0, 10);
	private static final BlockShape LEGACY = legacyColumn(1.6F, 9.6F);

	static boolean appliesTo(Material material) {
		return material == Material.TORCH
			|| material == Material.SOUL_TORCH
			|| material == Material.COPPER_TORCH;
	}

	TorchBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.NO_COLLISION, definition);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return user.protocolVersion() >= VER_1_13 ? MODERN : LEGACY;
	}
}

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
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.Map;

import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.shape.BlockShapes.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;

public final class AnvilBlock extends HorizontalDirectionalBlock {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(5.0F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();
	private static final Map<Direction, BlockShape> LEGACY = rotateHorizontal(box(2, 0, 0, 14, 16, 16));
	private static final Map<Direction, BlockShape> MODERN = rotateHorizontal(merge(
		column(12, 0, 4),
		box(4, 4, 3, 12, 5, 13),
		box(6, 5, 4, 10, 10, 12),
		box(3, 10, 0, 13, 16, 16)
	));

	static boolean appliesTo(Material material) {
		return material == Material.ANVIL
			|| material == Material.CHIPPED_ANVIL
			|| material == Material.DAMAGED_ANVIL;
	}

	AnvilBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		Map<Direction, BlockShape> shapes = user.protocolVersion() >= VER_1_13 ? MODERN : LEGACY;
		return shapes.get(state.property(HORIZONTAL_FACING));
	}
}

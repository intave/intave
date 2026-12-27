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
import de.jpx3.intave.share.BedPart;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.Map;

import static de.jpx3.intave.block.state.property.BlockStateProperties.BED_PART;
import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.shape.BlockShapes.*;

public final class StrawBedBlock extends BedBlock {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.2F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape FOOT = height(4);
	private static final Map<Direction, BlockShape> HEAD = rotateHorizontal(merge(FOOT, box(0, 4, 0, 16, 5, 8)));

	static boolean appliesTo(Material material) {
		return material == Material.STRAW_BED;
	}

	StrawBedBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return state.property(BED_PART) == BedPart.HEAD ? HEAD.get(state.property(HORIZONTAL_FACING)) : FOOT;
	}
}

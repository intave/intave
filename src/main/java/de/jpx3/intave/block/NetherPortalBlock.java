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
import de.jpx3.intave.share.Direction.Axis;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_AXIS;
import static de.jpx3.intave.block.shape.BlockShapes.box;

public final class NetherPortalBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(-1.0F)
		.noCollision()
		.build();
	private static final BlockShape X = box(0, 0, 6, 16, 16, 10);
	private static final BlockShape Z = box(6, 0, 0, 10, 16, 16);

	static boolean appliesTo(Material material) {
		return material == Material.NETHER_PORTAL;
	}

	NetherPortalBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_AXIS, Axis.X_AXIS);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(HORIZONTAL_AXIS, metadata == 2 ? Axis.Z_AXIS : Axis.X_AXIS);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return state.property(HORIZONTAL_AXIS) == Axis.X_AXIS ? X : Z;
	}
}

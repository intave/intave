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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.*;
import static de.jpx3.intave.block.state.property.BlockStateProperties.LAYERS;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;

public final class SnowLayerBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.1F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();
	private static final BlockShape[] HEIGHTS = {
		emptyShape(), height(2), height(4), height(6), height(8), height(10), height(12), height(14), originCube()
	};
	private static final BlockShape LEGACY_SURFACE = box(0, 0, 0, 16, 0, 16);

	static boolean appliesTo(Material material) {
		return material == Material.SNOW;
	}

	SnowLayerBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public boolean canReplace(BlockState state, Block placed, @Nullable Direction face, float hitY) {
		int layers = state.property(LAYERS);
		return placed == this ? layers < 8 && (face == null || face == Direction.UP) : layers == 1;
	}

	@Override
	public BlockState stateForPlacement(BlockPlaceContext context) {
		int layers = context.present.block() == this ? Math.min(8, context.present.property(LAYERS) + 1) : 1;
		return defaultBlockState().withProperty(LAYERS, layers);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(LAYERS, 1);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(LAYERS, (metadata & 7) + 1);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return HEIGHTS[state.property(LAYERS)];
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		int layers = state.property(LAYERS);
		if (layers == 1 && user.protocolVersion() < VER_1_13) {
			return LEGACY_SURFACE;
		}
		return HEIGHTS[layers - 1];
	}
}

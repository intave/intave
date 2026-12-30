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
import de.jpx3.intave.share.Half;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.Map;

import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.height;
import static de.jpx3.intave.block.shape.BlockShapes.rotateHorizontal;
import static de.jpx3.intave.block.state.property.BlockStateProperties.*;

public class TrapDoorBlock extends Block {
	private static final BlockShape BOTTOM = height(3);
	private static final BlockShape TOP = box(0, 13, 0, 16, 16, 16);
	private static final Map<Direction, BlockShape> OPEN_SHAPES = rotateHorizontal(box(0, 0, 13, 16, 16, 16));

	static boolean appliesTo(Material material) {
		return material.name().endsWith("_TRAPDOOR") && !WeatheringCopperTrapDoorBlock.appliesTo(material);
	}

	private static BlockProperties propertiesFor(Material material) {
		switch (material) {
			case WAXED_COPPER_TRAPDOOR:
			case WAXED_EXPOSED_COPPER_TRAPDOOR:
			case WAXED_WEATHERED_COPPER_TRAPDOOR:
			case WAXED_OXIDIZED_COPPER_TRAPDOOR:
				return BlockProperties.builder().hardness(3.0F).requiresCorrectTool().doesNotSuffocate().build();
			case IRON_TRAPDOOR:
				return BlockProperties.builder().hardness(5.0F).requiresCorrectTool().doesNotSuffocate().build();
			default:
				return BlockProperties.builder().hardness(3.0F).doesNotSuffocate().build();
		}
	}

	TrapDoorBlock(Material material, StateDefinition definition) {
		this(material, propertiesFor(material), definition);
	}

	TrapDoorBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
	}

	@Override
	public boolean climbable(User user, BlockState state, World world, BlockPosition position) {
		if (!user.meta().protocol().combatUpdate() || !state.property(OPEN)) {
			return false;
		}
		BlockState below = world.stateAt(position.down());
		return below.block() instanceof LadderBlock && state.property(HORIZONTAL_FACING) == below.property(HORIZONTAL_FACING);
	}

	@Override
	public boolean interact(User user, BlockState state, BlockPosition position, int sequence) {
		if (material() != Material.IRON_TRAPDOOR) {
			user.predictBlock(position, state.withProperty(OPEN, !state.property(OPEN)), sequence);
			return true;
		}
		return false;
	}

	@Override
	public BlockState stateForPlacement(BlockPlaceContext context) {
		boolean side = !context.replacingClicked && context.face.axis().isHorizontal();
		Direction facing = side ? context.face : context.horizontalDirection().getOpposite();
		boolean top = side ? context.hitY > 0.5F : context.face == Direction.DOWN;
		return super.stateForPlacement(context)
			.withProperty(HORIZONTAL_FACING, facing)
			.withProperty(HALF, top ? Half.TOP : Half.BOTTOM);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		builder.add(HALF, Half.BOTTOM);
		builder.add(OPEN, false);
		if (!builder.isLegacy()) {
			builder.add(POWERED, false);
			builder.add(WATERLOGGED, false);
		}
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(HORIZONTAL_FACING, Direction.getFront(2 + (metadata & 3)))
			.withProperty(OPEN, (metadata & 4) != 0)
			.withProperty(HALF, (metadata & 8) != 0 ? Half.TOP : Half.BOTTOM);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		if (state.property(OPEN)) {
			return OPEN_SHAPES.get(state.property(HORIZONTAL_FACING));
		}
		return state.property(HALF) == Half.TOP ? TOP : BOTTOM;
	}
}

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

import java.util.EnumSet;
import java.util.Map;

import static de.jpx3.intave.block.state.property.BlockStateProperties.FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.NODROP;
import static de.jpx3.intave.block.state.property.BlockStateProperties.ROTATION_16;
import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.shape.BlockShapes.rotateHorizontal;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_3;

public class SkullBlock extends AbstractSkullBlock {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(1.0F)
		.doesNotSuffocate()
		.build();
	private static final EnumSet<Material> MATERIALS = EnumSet.of(
		Material.SKELETON_SKULL, Material.ZOMBIE_HEAD, Material.CREEPER_HEAD, Material.DRAGON_HEAD,
		Material.PIGLIN_HEAD, Material.SKULL
	);
	private static final BlockShape STANDING = column(8, 0, 8);
	private static final BlockShape DRAGON = column(8, 0, 8.5);
	private static final BlockShape PIGLIN = column(10, 0, 8);
	private static final Map<Direction, BlockShape> WALL = rotateHorizontal(box(4, 4, 8, 12, 12, 16));

	static boolean appliesTo(Material material) {
		return MATERIALS.contains(material);
	}

	SkullBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		if (builder.isLegacy()) {
			builder.add(FACING, Direction.NORTH);
			builder.add(NODROP, false);
			return;
		}
		super.createBlockStateDefinition(builder);
		builder.add(ROTATION_16, 0);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(FACING, Direction.getFront(metadata & 7))
			.withProperty(NODROP, (metadata & 8) != 0);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		if (material() == Material.DRAGON_HEAD && user.protocolVersion() >= VER_26_3) {
			return DRAGON;
		}
		return skullShape(state);
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return skullShape(state);
	}

	private BlockShape skullShape(BlockState state) {
		if (material() == Material.PIGLIN_HEAD) {
			return PIGLIN;
		}
		Direction facing = state.property(FACING);
		return facing != null && facing.axis().isHorizontal() ? WALL.get(facing) : STANDING;
	}
}

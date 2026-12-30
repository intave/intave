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
import de.jpx3.intave.block.shape.ShapeCacheBehavior;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.emptyShape;
import static de.jpx3.intave.block.shape.BlockShapes.originCube;
import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.*;

public final class VineBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.2F)
		.climbable()
		.noCollision()
		.build();

	static boolean appliesTo(Material material) {
		return material == Material.VINE;
	}

	VineBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public ShapeCacheBehavior shapeCacheBehavior(int protocolVersion) {
		return protocolVersion < VER_1_13 ? ShapeCacheBehavior.NEIGHBORS : ShapeCacheBehavior.STATE;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(EAST, false);
		builder.add(NORTH, false);
		builder.add(SOUTH, false);
		builder.add(UP, false);
		builder.add(WEST, false);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(SOUTH, (metadata & 1) != 0)
			.withProperty(WEST, (metadata & 2) != 0)
			.withProperty(NORTH, (metadata & 4) != 0)
			.withProperty(EAST, (metadata & 8) != 0);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		int protocol = user.protocolVersion();
		if (protocol < VER_1_13) {
			return legacyShape(user, state, world, position);
		}
		BlockShape shape = FaceShapes.SHEETS.get(state);
		return shape.isEmpty() && protocol >= VER_1_17 ? originCube() : shape;
	}

	private static BlockShape legacyShape(User user, BlockState state, World world, BlockPosition position) {
		int protocol = user.protocolVersion();
		int mask = 0;
		if (state.property(NORTH)) {
			mask |= FaceShapes.bit(Direction.NORTH);
		}
		if (state.property(EAST)) {
			mask |= FaceShapes.bit(Direction.EAST);
		}
		if (state.property(SOUTH)) {
			mask |= FaceShapes.bit(Direction.SOUTH);
		}
		if (state.property(WEST)) {
			mask |= FaceShapes.bit(Direction.WEST);
		}
		if (mask == 0 || protocol >= VER_1_9) {
			BlockPosition above = position.up();
			if (canHangFrom(user, world, above)) {
				mask |= FaceShapes.bit(Direction.UP);
			}
		}
		if (mask == 0 && protocol < VER_1_8) {
			return emptyShape();
		}
		return Integer.bitCount(mask) == 1 ? FaceShapes.SHEETS.get(mask) : originCube();
	}

	private static boolean canHangFrom(User user, World world, BlockPosition position) {
		int protocol = user.protocolVersion();
		BlockState above = world.stateAt(position);
		Block block = above.block();
		if (block instanceof ChorusFlowerBlock || block instanceof BedBlock || block instanceof BrewingStandBlock
			|| block instanceof AbstractCauldronBlock || block instanceof HopperBlock) {
			return false;
		}
		if (protocol >= VER_1_12) {
			return block instanceof SnowLayerBlock || above.collisionShape(user, world, position).hasFullDownFace();
		}
		if (block instanceof TransparentBlock || block instanceof StainedGlassBlock || block instanceof BeaconBlock
			|| block instanceof PistonBaseBlock || block instanceof ShulkerBoxBlock || block instanceof FarmlandBlock) {
			return false;
		}
		if (block instanceof EndPortalFrameBlock) {
			return protocol < VER_1_9;
		}
		return block instanceof SoulSandBlock || above.collisionShape(user, world, position).isCubic();
	}
}

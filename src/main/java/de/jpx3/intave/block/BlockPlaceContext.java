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

import static de.jpx3.intave.version.ProtocolVersions.VER_1_16;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_20_2;

public final class BlockPlaceContext {
	public final User user;
	public final BlockPosition position;
	public final BlockState present;
	public final boolean replacingClicked;
	public final Direction face;
	public final float hitY;
	final boolean extension;

	public BlockPlaceContext(User user, BlockPosition position, BlockState present, boolean replacingClicked, Direction face, float hitY) {
		this(user, position, present, replacingClicked, face, hitY, false);
	}

	private BlockPlaceContext(User user, BlockPosition position, BlockState present, boolean replacingClicked, Direction face,
	                          float hitY, boolean extension) {
		this.user = user;
		this.position = position;
		this.present = present;
		this.replacingClicked = replacingClicked;
		this.face = face;
		this.hitY = hitY;
		this.extension = extension;
	}

	BlockPlaceContext extendTo(BlockPosition destination, BlockState state, Direction direction) {
		float height = 0.5F + 0.5F * direction.getFrontOffsetY();
		return new BlockPlaceContext(user, destination, state, true, direction, height, true);
	}

	public Direction horizontalDirection() {
		return Direction.fromAngle(user.meta().movement().rotationYaw());
	}

	public boolean topHalf() {
		return face == Direction.DOWN || (face.axis().isHorizontal() && hitY > 0.5F);
	}

	public BlockState neighbor(Direction direction) {
		return user.blocks().stateAt(position.offset(direction));
	}

	boolean canAttachTo(Direction side) {
		return canAttachTo(side, neighbor(side));
	}

	boolean canAttachTo(Direction side, BlockState state) {
		Block block = state.block();
		int protocol = user.protocolVersion();
		if (state.isAir() || block instanceof LeavesBlock || (protocol >= VER_1_20_2 && block instanceof ChorusFlowerBlock)) {
			return false;
		}
		boolean supportShapes = protocol >= VER_1_16;
		if (supportShapes && (block instanceof HoneyBlock || block instanceof SoulSandBlock || state.material() == Material.MUD)) {
			return true;
		}
		BlockPosition support = position.offset(side);
		World world = user.blocks();
		BlockShape shape = supportShapes && block instanceof SnowLayerBlock ? state.outlineShape(user, world, support)
			: state.collisionShape(user, world, support);
		return shape.hasFullFace(side.getOpposite());
	}
}

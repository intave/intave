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

import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;

public final class BlockPlaceContext {
	public final User user;
	public final BlockPosition position;
	public final BlockState present;
	public final boolean replacingClicked;
	public final Direction face;
	public final float hitY;

	public BlockPlaceContext(User user, BlockPosition position, BlockState present, boolean replacingClicked, Direction face, float hitY) {
		this.user = user;
		this.position = position;
		this.present = present;
		this.replacingClicked = replacingClicked;
		this.face = face;
		this.hitY = hitY;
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
}

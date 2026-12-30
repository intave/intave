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

package de.jpx3.intave.world.permission;

import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;

final class AllowAllPlacePermissionResolver implements BlockPlacePermissionCheck {
  @Override
  public boolean hasPermission(User user, boolean mainHand, BlockPosition position, Direction face, BlockState state) {
    return true;
  }
}

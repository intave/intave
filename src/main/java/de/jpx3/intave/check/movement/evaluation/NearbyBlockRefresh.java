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

package de.jpx3.intave.check.movement.evaluation;

import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;

import java.util.List;

public final class NearbyBlockRefresh implements Runnable {
  private final User user;
  private final List<Position> positions;
  private final long epoch;

  public NearbyBlockRefresh(User user, List<Position> positions) {
    this.user = user;
    this.positions = positions;
    this.epoch = user.world().epoch();
  }

  @Override
  public void run() {
    if (user.player().isOnline()) {
      user.world().runOnEventLoopIfEpochMatches(epoch, () -> {
        for (Position position : positions) {
          user.sendBlockUpdate(position.toBlockPosition());
        }
      });
    }
  }
}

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

package de.jpx3.intave.check.movement.branch;

import de.jpx3.intave.user.User;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public final class ItemUsePrediction {
  private final User user;

  public ItemUsePrediction(User user) {
    this.user = user;
  }

  private List<MovementSearchBranch> moves(int forward, int strafe) {
    var input = MovementSearchInput.forTick(user, null, user.meta().movement(), true);
    var movement = MovementSearchBranch.blank(input).withKeypress(forward, strafe).withSprintingSetTo(true);
    var candidates = new ArrayList<MovementSearchBranch>();
    new UseItemBrancher().branch(input, movement, candidates);
    return candidates;
  }

  // In 1.8 a legitimate slot change can first become visible one move before its packet.
  public void selectUnannouncedSwitch() {
    var movement = user.meta().movement();
    var switchMove = moves(1, 0).stream()
      .filter(move -> !move.moveConfig().isHandActive())
      .findFirst().orElseThrow(() -> new AssertionError("Expected one speculative slot change"));
    switchMove.modifiedMutableView(movement).commitTo(movement);
    assertTrue(movement.legacyItemUseSlotSwitchPending());
  }

  public void assertSlowdownRequired() {
    for (int forward = -1; forward <= 1; forward++) {
      for (int strafe = -1; strafe <= 1; strafe++) {
        if (forward != 0 || strafe != 0) {
          assertSlowdownRequired(forward, strafe);
        }
      }
    }
  }

  private void assertSlowdownRequired(int forward, int strafe) {
    var candidates = moves(forward, strafe);
    String direction = "forward " + forward + ", strafe " + strafe;
    assertFalse(candidates.isEmpty(), direction);
    for (var move : candidates) {
      assertTrue(move.moveConfig().isHandActive(), "unexpected full-speed movement, " + direction);
      assertFalse(move.moveConfig().isSprinting(), direction);
      assertEquals(0.2F, move.modifiedImmutableView(user.meta().movement()).itemUseSpeedMultiplier(), direction);
    }
  }
}

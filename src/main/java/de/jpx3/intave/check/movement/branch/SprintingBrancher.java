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

import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ProtocolMetadata;

import java.util.Collection;

import static de.jpx3.intave.check.movement.environment.MoveMetric.SPRINT_CHANGE;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_5;

final class SprintingBrancher extends MovementSearchBrancher {
  private static final boolean[] ALWAYS = new boolean[]{true};
  private static final boolean[] OPTIMISTIC = new boolean[]{true, false};
  private static final boolean[] PESSIMISTIC = new boolean[]{false, true};
  private static final boolean[] NEVER = new boolean[]{false};

  @Override
  public void branch(
    MovementSearchInput input, MovementSearchBranch inputBranch,
    Collection<MovementSearchBranch> outputBranches
  ) {
    if (input.simulator() == Simulators.MOUNT || !input.sprintingBranchNecessary()) {
      outputBranches.add(inputBranch);
      return;
    }

    boolean[] selector = sprintSelector(input, inputBranch);
    if (selector.length == 1) {
      outputBranches.add(inputBranch.withSprintingSetTo(selector[0]));
      return;
    }

    boolean certain = input.environment().ticksPast(SPRINT_CHANGE) > 1;
    for (boolean sprinting : selector) {
      if (certain) {
        outputBranches.add(inputBranch.withPredictedSprintingSetTo(sprinting));
      } else {
        outputBranches.add(inputBranch.withSprintingSetTo(sprinting));
      }
    }
  }

  private boolean[] sprintSelector(MovementSearchInput input, MovementSearchBranch inputBranch) {
    User user = input.user();
    ProtocolMetadata protocol = user.meta().protocol();
    SimulationEnvironment environment = input.environment();
    boolean continuingSwim = protocol.swimmingMechanics() && environment.isSwimming() && environment.inWater()
      && (environment.lastOnGround() || environment.isSneaking());
    // Before 1.21.5 the client tested hunger together with forward input while swimming.
    boolean needsFood = !continuingSwim || user.protocolVersion() >= VER_1_21_5;
    if (needsFood && !user.meta().abilities().allowFlying() && user.meta().abilities().foodLevel <= 6) {
      return NEVER;
    }
    if (!continuingSwim && !input.isAfterTick()
      && input.simulator() != null
      && input.simulator().affectedByMovementKeys()
      && !environment.flying()
      && inputBranch.moveConfig().forward() != 1) {
      return NEVER;
    }
    if (protocol.combatUpdate()) {
      boolean sprintPossible = environment.sprintingAllowed() || environment.hasSprintSpeed()
        || (continuingSwim && environment.isSprinting());
      return sprintPossible ? PESSIMISTIC : NEVER;
    }
    boolean certain = environment.ticksPast(SPRINT_CHANGE) > 1;
    if (environment.isSprinting()) {
      return certain ? ALWAYS : OPTIMISTIC;
    }
    return certain ? NEVER : PESSIMISTIC;
  }
}

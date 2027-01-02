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

import de.jpx3.intave.check.movement.environment.MoveMetric;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;

import java.util.Collection;

final class CrouchingInputBrancher extends MovementSearchBrancher {
	@Override
	public void branch(
		MovementSearchInput input,
		MovementSearchBranch inputBranch,
		Collection<MovementSearchBranch> outputBranches
	) {
		outputBranches.add(inputBranch);
		SimulationEnvironment environment = input.environment();
		// A one-tick tap first slows input on release. Skipping it would leave both ticks at full speed.
		if (input.user().meta().protocol().trailsAndTailsUpdate()
			&& environment.lastSneaking() && !environment.isSneaking()
			&& environment.ticks(MoveMetric.SNEAKING) > 1
			&& environment.isPoseClear(Pose.STANDING)) {
			outputBranches.add(inputBranch.withoutCrouchingInputSlowdown());
		}
	}
}

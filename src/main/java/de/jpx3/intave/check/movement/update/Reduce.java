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

package de.jpx3.intave.check.movement.update;

import de.jpx3.intave.check.movement.environment.MoveMetric;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.user.meta.MovementMetadata;

public final class Reduce extends TickAmbiguousUpdate {
	private final boolean lastActiveInTick;
	private final boolean mandatory;
	private final CausalConstraint constraint;
	private final boolean explicitClientTick;

	public Reduce(boolean lastActiveInTick, CausalConstraint constraint) {
		this(lastActiveInTick, true, constraint);
	}

	public Reduce(boolean lastActiveInTick, boolean mandatory, CausalConstraint constraint) {
		this(lastActiveInTick, mandatory, constraint, false);
	}

	private Reduce(boolean lastActiveInTick, boolean mandatory, CausalConstraint constraint, boolean explicitClientTick) {
		this.lastActiveInTick = lastActiveInTick;
		this.mandatory = mandatory;
		this.constraint = constraint;
		this.explicitClientTick = explicitClientTick;
	}

	public boolean lastActiveInTick() {
		return lastActiveInTick;
	}

	public boolean mandatory() {
		return mandatory;
	}

	@Override
	public void applyTo(SimulationEnvironment environment) {
		environment.setBaseMotion(environment.mutableBaseMotionCopy().multiplyXZByFactor(0.6D));
		// ATTACK_REDUCE counts queued attacks, including ones this simulation skips.
		environment.activeTick(MoveMetric.ATTACK_REDUCE_APPLIED);
	}

	@Override
	public CausalConstraint constraint() {
		return constraint;
	}

	@Override
	public boolean canBePostponed(SimulationEnvironment environment) {
		return !mandatory
			|| constraint.notBefore() >= environment.currentTick()
			|| appliedLastActiveReduceFor(environment);
	}

	@Override
	public boolean mustRunBeforeExplicitTick() {
		return mandatory;
	}

	@Override
	public boolean canBeSkipped() {
		return !mandatory;
	}

	@Override
	public boolean canRunInSameTickWith(TickAmbiguousUpdate other) {
		if (!lastActiveInTick || !(other instanceof Reduce)) return true;
		Reduce reduction = (Reduce) other;
		if (!reduction.lastActiveInTick) return true;
		// Attacks on separate idle client ticks can share the next position report.
		return explicitClientTick && reduction.explicitClientTick
			&& constraint.notBefore() != reduction.constraint.notBefore();
	}

	@Override
	public boolean expired(SimulationEnvironment environment) {
		return environment.activeSequence() >= constraint.sequenceNumber()
			|| (explicitClientTick && !mandatory && environment.currentTick() > constraint.notBefore())
			|| super.expired(environment);
	}

	public static Reduce openEnded(
		boolean lastActiveInTick, boolean mandatory, MovementMetadata metadata
	) {
		return new Reduce(
			lastActiveInTick,
			mandatory,
			CausalConstraint.openEnded(metadata.currentTick(), metadata.newSequenceNumber()),
			metadata.user().meta().protocol().sendsClientTickEnd()
		);
	}

	private boolean appliedLastActiveReduceFor(SimulationEnvironment environment) {
		long activeSequence = environment.activeSequence();
		for (TickAmbiguousUpdate update : environment.allTickAmbiguousUpdates()) {
			if (update.constraint().sequenceNumber() > activeSequence) {
				continue;
			}
			if (update instanceof Reduce
				&& ((Reduce) update).lastActiveInTick
				&& update.constraint().notBefore() == constraint.notBefore()) {
				return true;
			}
		}
		return false;
	}

	@Override
	public String toString() {
		return "Reduce{lastActiveInTick=" + lastActiveInTick
			+ ", mandatory=" + mandatory + ", at=" + constraint + '}';
	}
}

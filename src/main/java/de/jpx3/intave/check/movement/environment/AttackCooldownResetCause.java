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

package de.jpx3.intave.check.movement.environment;

public enum AttackCooldownResetCause {
	START("Start"), ATTACK("Attack"), STAB("Stab"),
	ITEM("Item change", "The held item may have changed."), RESPAWN("Respawn"),
	SWING("Swing", "An air miss resets charge. A block swing can preserve it."),
	DIG_ABORT("Dig abort", "Stopping a dig can reset charge. Switching blocks can preserve it."),
	UNKNOWN("Unknown", "A cooldown reset could not be confirmed.");

	private final String label;
	final String possibleResetHint;

	AttackCooldownResetCause(String label) {
		this(label, label + " may have reset charge.");
	}

	AttackCooldownResetCause(String label, String possibleResetHint) {
		this.label = label;
		this.possibleResetHint = possibleResetHint;
	}

	public String label() {
		return label;
	}
}

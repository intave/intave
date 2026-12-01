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

package de.jpx3.intave.packet;

public enum ListenerStage {
	/** Inferred from the packet contract and an explicit Cancellable parameter. */
	AUTOMATIC,
	/** Observes the original packet, including one already cancelled at dispatch. */
	BEFORE,
	/** Allows mutation and explicit cancellation. Cancelled delivery requires an opt-in. */
	MUTABLE,
	/** Observes the final packet only when it will be forwarded. */
	AFTER;

	public boolean allowMutations() {
		return this == MUTABLE;
	}

	public boolean receivesCancelled(CancellationPolicy policy) {
		return this == BEFORE || (this == MUTABLE && policy == CancellationPolicy.RECEIVE_CANCELLED);
	}
}

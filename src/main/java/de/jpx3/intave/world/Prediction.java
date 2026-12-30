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

package de.jpx3.intave.world;

import de.jpx3.intave.block.state.BlockState;

final class Prediction {
	private BlockState state;
	private int sequence;

	Prediction(BlockState state, int sequence) {
		this.state = state;
		this.sequence = sequence;
	}

	BlockState state() {
		return state;
	}

	void update(BlockState state, int sequence) {
		this.state = state;
		this.sequence = Math.max(this.sequence, sequence);
	}

	boolean isSequenced() {
		return sequence >= 0;
	}

	boolean isAcknowledgedBy(int sequence) {
		return isSequenced() && this.sequence <= sequence;
	}
}

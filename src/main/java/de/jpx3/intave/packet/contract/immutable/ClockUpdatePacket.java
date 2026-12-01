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

package de.jpx3.intave.packet.contract.immutable;

import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.PacketContract;
import de.jpx3.intave.packet.contract.PacketType;

import java.util.Map;

public interface ClockUpdatePacket extends PacketContract {
	long gameTime();

	/** Changed clocks keyed by their ID in the client's world_clock registry. */
	Map<Integer, Clock> clocks();

	@Override
	default boolean appliesTo(ConnectionState state, PacketType type) {
		return state == ConnectionState.PLAY && type == PacketType.Server.UPDATE_TIME;
	}

	final class Clock {
		private final long totalTicks;
		private final float partialTick;
		private final float rate;

		public Clock(long totalTicks, float partialTick, float rate) {
			this.totalTicks = totalTicks;
			this.partialTick = partialTick;
			this.rate = rate;
		}

		public long totalTicks() {
			return totalTicks;
		}

		public float partialTick() {
			return partialTick;
		}

		public float rate() {
			return rate;
		}
	}
}

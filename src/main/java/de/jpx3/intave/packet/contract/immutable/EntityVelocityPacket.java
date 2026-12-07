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

import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.share.Motion;

import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_VELOCITY;

public interface EntityVelocityPacket extends Packet, SingleEntityAddressed, MotionUpdate {
	/** An independent copy for listeners observing the final velocity. */
	default Motion motionSnapshot() { return motion().copy(); }

	@Override
	default MotionUpdate.Mode motionMode() {
		return MotionUpdate.Mode.OVERRIDE;
	}

	@Override
	default boolean hasMotion() {
		return true;
	}

	@Override
	default PacketType type() {
		return ENTITY_VELOCITY;
	}
}

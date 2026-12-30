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
import de.jpx3.intave.share.BlockUpdate;

import java.util.List;

import static de.jpx3.intave.packet.contract.PacketType.Server.EXPLOSION;

public interface ExplosionPacket extends Packet, MotionUpdate {
	double x();

	double y();

	double z();

	float power();

	List<BlockUpdate> destroyedBlocks(int protocol);

	@Override
	default MotionUpdate.Mode motionMode() {
		return MotionUpdate.Mode.ADDITIVE;
	}

	@Override
	default PacketType type() {
		return EXPLOSION;
	}
}

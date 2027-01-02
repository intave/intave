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

package de.jpx3.intave.packet.contract.mutable;

import de.jpx3.intave.packet.contract.immutable.PlayerTeleportPacket;
import de.jpx3.intave.share.PositionMoveRotation;
import de.jpx3.intave.share.Relative;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.share.Teleport;

import java.util.Set;

public interface MutablePlayerTeleportPacket extends PlayerTeleportPacket, MutablePositioned, MutableRotated, MutableMotionUpdate, Mutable {
	void setTeleportId(int teleportId);

	Rotation mutableRotation();

	Set<Relative> flags();

	void setFlags(Set<Relative> flags);

	void setTeleport(Teleport teleport);

	default void setPosMoveRot(PositionMoveRotation posRotMove) {
		setPosition(posRotMove.position());
		setRotation(posRotMove.rotation());
		setMotion(posRotMove.motion());
	}
}

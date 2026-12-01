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

import de.jpx3.intave.packet.contract.immutable.PlayerRotation;
import de.jpx3.intave.share.Rotation;

public interface MutablePlayerRotation extends PlayerRotation, MutableRotated {
	/** Returns the live rotation and marks the packet for re-encoding. */
	Rotation mutableRotation();

	default void setYaw(float yaw) {
		mutableRotation().setYaw(yaw);
	}

	default void setPitch(float pitch) {
		mutableRotation().setPitch(pitch);
	}
}

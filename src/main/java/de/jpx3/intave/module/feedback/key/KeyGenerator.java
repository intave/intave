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

package de.jpx3.intave.module.feedback.key;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.user.User;

public interface KeyGenerator {
	long next(User user, long lastKey);

	Packet packetFor(User user, long key);

	@Nullable Long keyFromPacket(Packet packet);

	boolean supportedOn(int protocolVersion);

	default boolean requiresInBundle() {
		return false;
	}

	default int weight() {
		return 1;
	}
}

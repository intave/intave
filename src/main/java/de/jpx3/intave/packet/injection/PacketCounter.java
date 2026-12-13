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

package de.jpx3.intave.packet.injection;

import de.jpx3.intave.packet.contract.PacketType;

public final class PacketCounter {
	private final PacketType type;
	private long count, bytes;

	PacketCounter(PacketType type) {
		this.type = type;
	}

	void record(int size) {
		count++;
		bytes += size;
	}

	public PacketType type() {
		return type;
	}

	public long count() {
		return count;
	}

	/** Uncompressed bytes including the packet ID and payload. */
	public long bytes() {
		return bytes;
	}
}

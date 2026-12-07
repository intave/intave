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

package de.jpx3.intave.packet.event;

import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.user.User;

public final class PacketReceiveEvent extends PacketEvent {
	private final long incomingPacketNumber;

	public PacketReceiveEvent(User user, Packet packet) {
		this(user, packet, false);
	}

	public PacketReceiveEvent(User user, Packet packet, boolean cancelled) {
		this(user, packet, cancelled, 0L);
	}

	public PacketReceiveEvent(User user, Packet packet, boolean cancelled, long incomingPacketNumber) {
		super(user, packet, cancelled);
		if (!(packet.type() instanceof PacketType.Client)) {
			throw new IllegalArgumentException("Expected a serverbound packet, got " + packet.type());
		}
		this.incomingPacketNumber = incomingPacketNumber;
	}

	@Override
	public PacketDirection direction() {
		return PacketDirection.SERVERBOUND;
	}

	public PacketType.Client packetId() {
		return (PacketType.Client) packet().type();
	}

	public long incomingPacketNumber() {
		return incomingPacketNumber;
	}
}

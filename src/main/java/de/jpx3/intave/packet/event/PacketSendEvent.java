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

import de.jpx3.intave.annotate.Immutable;
import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.user.User;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;

public final class PacketSendEvent extends PacketEvent {
	private List<Packet> sendBefore;
	private List<Packet> sendAfter;
	private boolean bundleRequired;

	public PacketSendEvent(User user, Packet packet) {
		this(user, packet, false);
	}

	public PacketSendEvent(User user, Packet packet, boolean cancelled) {
		super(user, packet, cancelled);
		if (!(packet.type() instanceof PacketType.Server)) {
			throw new IllegalArgumentException("Expected a clientbound packet, got " + packet.type());
		}
	}

	public PacketType.Server packetType() {
		return (PacketType.Server) packet().type();
	}

	public void requireInBundle() {
		bundleRequired = true;
	}

	boolean bundleRequired() {
		return bundleRequired;
	}

	public @Immutable List<Packet> sendBefore() {
		return sendBefore == null ? Collections.emptyList() : sendBefore;
	}

	public void addSendBefore(Packet packet) {
		if (sendBefore == null) {
			sendBefore = new ArrayList<>(1);
		}
		sendBefore.add(packet);
	}

	public @Immutable List<Packet> sendAfter() {
		return sendAfter == null ? Collections.emptyList() : sendAfter;
	}

	public void addSendAfter(Packet packet) {
		if (sendAfter == null) {
			sendAfter = new ArrayList<>(1);
		}
		sendAfter.add(packet);
	}

	public boolean otherPacketsToSend() {
		return (sendBefore != null && !sendBefore.isEmpty()) || (sendAfter != null && !sendAfter.isEmpty());
	}

	@Override
	public PacketDirection direction() {
		return CLIENTBOUND;
	}
}

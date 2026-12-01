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
import de.jpx3.intave.packet.contract.PacketContract;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.TypedPacketContract;
import de.jpx3.intave.user.User;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;

public final class PacketSendEvent extends PacketEvent {
	private final PacketType.Server type;
	private List<TypedPacketContract> sendBefore;
	private List<TypedPacketContract> sendAfter;
	private boolean bundleRequired;

	public PacketSendEvent(
		User user, TypedPacketContract tpc
	) {
		this(user, (PacketType.Server) Objects.requireNonNull(tpc.type()), tpc.contract());
	}

	public PacketSendEvent(
		User user, PacketType.Server type, PacketContract contract
	) {
		this(user, type, contract, false);
	}

	public PacketSendEvent(User user, PacketType.Server type, PacketContract contract, boolean cancelled) {
		super(user, contract, cancelled);
		this.type = type;
	}

	public PacketType.Server packetType() {
		return type;
	}

	public TypedPacketContract typedPacket() {
		return super.packet().typedTo(type);
	}

	public void requireInBundle() {
		bundleRequired = true;
	}

	boolean bundleRequired() {
		return bundleRequired;
	}

	public @Immutable List<TypedPacketContract> sendBefore() {
		return sendBefore == null ? Collections.emptyList() : sendBefore;
	}

	public void addSendBefore(TypedPacketContract packet) {
		if (sendBefore == null) {
			sendBefore = new ArrayList<>(1);
		}
		sendBefore.add(packet);
	}

	public @Immutable List<TypedPacketContract> sendAfter() {
		return sendAfter == null ? Collections.emptyList() : sendAfter;
	}

	public void addSendAfter(TypedPacketContract packet) {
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

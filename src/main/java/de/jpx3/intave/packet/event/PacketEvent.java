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
import de.jpx3.intave.packet.contract.mutable.Mutable;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.user.User;

import java.util.Objects;
import java.util.function.BiConsumer;

public abstract class PacketEvent implements AutoCloseable {
	private User user;
	private Packet packet;
	private boolean dirty;
	private boolean cancelled;

	public PacketEvent(User user, Packet packet) {
		this(user, packet, false);
	}

	protected PacketEvent(User user, Packet packet, boolean cancelled) {
		this.user = user;
		this.packet = Objects.requireNonNull(packet, "packet cannot be null");
		this.cancelled = cancelled;
	}

	public abstract PacketDirection direction();

	public User user() {
		return user;
	}

	public Packet packet() {
		return packet;
	}

	public void setPacket(Packet newPacket) {
		Objects.requireNonNull(newPacket, "newPacket");
		if (newPacket.type() != packet.type()) {
			throw new IllegalArgumentException("Cannot replace " + packet.type() + " with " + newPacket.type());
		}
		this.packet = newPacket;
		this.dirty = true;
	}

	public boolean dirty() {
		return dirty || packet instanceof Mutable && ((Mutable) packet).couldHaveBeenMutated();
	}

	public boolean isCancelled() {
		return cancelled;
	}

	void setCancelled(boolean cancelled) {
		this.cancelled = cancelled;
	}

	private Cancellation cancellation;

	final void invokeWithCancellation(BiConsumer<PacketEvent, Cancellable> listener) {
		if (cancellation == null) {
			cancellation = new Cancellation();
		}
		boolean wasActive = cancellation.active;
		cancellation.active = true;
		try {
			listener.accept(this, cancellation);
		} finally {
			cancellation.active = wasActive;
		}
	}

	@Override
	public void close() throws Exception {
		user = null;
		packet = null;
	}

	private final class Cancellation implements Cancellable {
		private boolean active;

		@Override
		public boolean isCancelled() {
			return PacketEvent.this.isCancelled();
		}

		@Override
		public void setCancelled(boolean value) {
			if (!active) {
				throw new IllegalStateException("The cancellation handle is outside its listener callback");
			}
			PacketEvent.this.setCancelled(value);
		}
	}
}

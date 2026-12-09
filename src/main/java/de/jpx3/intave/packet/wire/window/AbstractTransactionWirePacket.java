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

package de.jpx3.intave.packet.wire.window;

import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.mutable.MutableWindowTransaction;
import de.jpx3.intave.packet.wire.AbstractMutable;

abstract class AbstractTransactionWirePacket extends AbstractMutable implements Packet, MutableWindowTransaction {
	private int containerId;
	private short actionNumber;
	private boolean accepted;

	AbstractTransactionWirePacket() {
		this(0, (short) 0, false);
	}

	AbstractTransactionWirePacket(int containerId, short actionNumber, boolean accepted) {
		this.containerId = containerId;
		this.actionNumber = actionNumber;
		this.accepted = accepted;
	}

	@Override
	public int containerId() {
		return this.containerId;
	}

	@Override
	public void setContainerId(int value) {
		markMutated();
		this.containerId = value;
	}

	@Override
	public short actionNumber() {
		return this.actionNumber;
	}

	@Override
	public void setActionNumber(short value) {
		markMutated();
		this.actionNumber = value;
	}

	@Override
	public boolean accepted() {
		return this.accepted;
	}

	@Override
	public void setAccepted(boolean value) {
		markMutated();
		this.accepted = value;
	}
}

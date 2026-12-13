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

package de.jpx3.intave.packet.wire.chat;

import de.jpx3.intave.packet.contract.mutable.MutableOutboundChat;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.ChatComponent;

import java.util.Objects;

abstract class AbstractOutboundChat extends AbstractMutable implements MutableOutboundChat {
	private ChatComponent message;

	AbstractOutboundChat(ChatComponent message) {
		this.message = message;
	}

	@Override
	public ChatComponent message() {
		return message;
	}

	@Override
	public void setMessage(ChatComponent message) {
		this.message = Objects.requireNonNull(message);
		markMutated();
	}
}

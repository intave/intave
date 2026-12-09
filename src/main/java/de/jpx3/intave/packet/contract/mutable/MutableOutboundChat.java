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

import de.jpx3.intave.packet.contract.immutable.OutboundChat;
import de.jpx3.intave.share.ChatComponent;

import java.util.ArrayList;
import java.util.List;

public interface MutableOutboundChat extends OutboundChat, Mutable {
	void setMessage(ChatComponent message);

	default void setLinesJson(List<String> lines) {
		if (lines.size() != 1) throw new IllegalArgumentException("Expected one chat component");
		setLineJson(lines.get(0));
	}

	void setChannel(Channel channel);

	default void setLineJson(int index, String line) {
		List<String> lines = new ArrayList<>(linesJson());
		lines.set(index, line);
		setLinesJson(lines);
	}

	default void setLineJson(String line) {
		setMessage(ChatComponent.json(line));
	}

	default void addLineJson(String line) {
		List<String> lines = new ArrayList<>(linesJson());
		lines.add(line);
		setLinesJson(lines);
	}
}

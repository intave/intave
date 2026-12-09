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

package de.jpx3.intave.packet.contract.immutable;

import de.jpx3.intave.share.ChatComponent;

import java.util.Collections;
import java.util.List;

public interface OutboundChat extends ActionBarDisplay {
	ChatComponent message();

	default List<String> linesJson() {
		return Collections.singletonList(message().json());
	}

	Channel channel();

	@Override
	default boolean isActionBar() {
		return channel() == Channel.ACTION_BAR;
	}

	default String lineJson(int index) {
		return linesJson().get(index);
	}

	enum Channel {
		CHAT,
		SYSTEM,
		ACTION_BAR
	}
}

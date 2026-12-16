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

import de.jpx3.intave.packet.contract.immutable.TabCompleteResponsePacket;

import java.util.List;
import java.util.function.Predicate;

public interface MutableTabCompleteResponsePacket extends TabCompleteResponsePacket, Mutable {
	void setReplacementRange(int start, int length);

	void addSuggestion(String suggestion);

	void setSuggestions(List<String> suggestions);

	void removeSuggestionsIf(Predicate<String> hidden);
}

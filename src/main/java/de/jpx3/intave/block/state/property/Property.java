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

package de.jpx3.intave.block.state.property;

import de.jpx3.intave.codec.StreamCodec;
import io.netty.buffer.ByteBuf;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

public interface Property<T extends Comparable<T>> {
	String propertyName();

	Class<T> valueType();

	StreamCodec<ByteBuf, ByteBuf, T> codec();

	List<T> possibleValues();

	default String valueName(T value) {
		return value.toString().toLowerCase(Locale.ROOT);
	}

	Optional<T> parse(String value);
}

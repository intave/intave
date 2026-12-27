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

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

public final class BooleanProperty implements Property<Boolean> {
	private static final List<Boolean> POSSIBLE_VALUES = Collections.unmodifiableList(Arrays.asList(true, false));
	private final String name;

	private BooleanProperty(String name) {
		this.name = name;
	}

	@Override
	public String propertyName() {
		return this.name;
	}

	@Override
	public Class<Boolean> valueType() {
		return Boolean.class;
	}

	@Override
	public StreamCodec<ByteBuf, ByteBuf, Boolean> codec() {
		return ByteBufStreamCodecs.BOOLEAN;
	}

	@Override
	public List<Boolean> possibleValues() {
		return POSSIBLE_VALUES;
	}

	@Override
	public Optional<Boolean> parse(String value) {
		switch (value) {
			case "true":
				return Optional.of(true);
			case "false":
				return Optional.of(false);
			default:
				return Optional.empty();
		}
	}

	static BooleanProperty named(String name) {
		return new BooleanProperty(name);
	}
}

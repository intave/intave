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
import de.jpx3.intave.share.opt.IntegerRangeList;
import io.netty.buffer.ByteBuf;

import java.util.List;
import java.util.Optional;

public final class IntegerProperty implements Property<Integer> {
	private final String name;
	private final List<Integer> possibleValues;

	private IntegerProperty(String name, int min, int max) {
		this.name = name;
		this.possibleValues = new IntegerRangeList(min, max);
	}

	static IntegerProperty range(String name, int min, int max) {
		if (min > max) {
			throw new IllegalArgumentException("Invalid range for " + name);
		}
		return new IntegerProperty(name, min, max);
	}

	@Override
	public String propertyName() {
		return name;
	}

	@Override
	public Class<Integer> valueType() {
		return Integer.class;
	}

	@Override
	public StreamCodec<ByteBuf, ByteBuf, Integer> codec() {
		return ByteBufStreamCodecs.VARINT;
	}

	@Override
	public List<Integer> possibleValues() {
		return possibleValues;
	}

	@Override
	public Optional<Integer> parse(String value) {
		try {
			Integer parsed = Integer.valueOf(value);
			if (!possibleValues.contains(parsed)) {
				return Optional.empty();
			}
			return Optional.of(parsed);
		} catch (NumberFormatException exception) {
			return Optional.empty();
		}
	}
}

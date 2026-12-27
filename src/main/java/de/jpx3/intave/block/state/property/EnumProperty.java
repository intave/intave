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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

public final class EnumProperty<T extends Enum<T>> implements Property<T> {
	private final String name;
	private final Class<T> type;
	private final List<T> possibleValues;
	private final Map<String, T> byName = new HashMap<>();

	private EnumProperty(String name, Class<T> type, Collection<T> values) {
		this.name = name;
		this.type = type;
		if (values.isEmpty() || EnumSet.copyOf(values).size() != values.size()) {
			throw new IllegalArgumentException("Invalid enum values for " + name);
		}
		this.possibleValues = Collections.unmodifiableList(new ArrayList<>(values));
		for (T value : possibleValues) {
			byName.put(value.name(), value);
			byName.put(valueName(value), value);
		}
	}

	@Override
	public String propertyName() {
		return name;
	}

	@Override
	public Class<T> valueType() {
		return type;
	}

	@Override
	public StreamCodec<ByteBuf, ByteBuf, T> codec() {
		return ByteBufStreamCodecs.namedRestrictedEnumCodec(type, EnumSet.copyOf(possibleValues));
	}

	@Override
	public List<T> possibleValues() {
		return possibleValues;
	}

	@Override
	public Optional<T> parse(String value) {
		return Optional.ofNullable(byName.get(value));
	}

	static <T extends Enum<T>> EnumProperty<T> create(String name, Class<T> type) {
		return new EnumProperty<>(name, type, EnumSet.allOf(type));
	}

	static <T extends Enum<T>> EnumProperty<T> create(String name, Class<T> type, Predicate<T> filter) {
		EnumSet<T> values = EnumSet.allOf(type);
		values.removeIf(filter.negate());
		return new EnumProperty<>(name, type, values);
	}

	@SafeVarargs
	static <T extends Enum<T>> EnumProperty<T> ordered(String name, Class<T> type, T... values) {
		return new EnumProperty<>(name, type, Arrays.asList(values));
	}
}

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

package de.jpx3.intave.block;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Iterables;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.state.property.Property;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;

public final class StateDefinition {
	private final int protocolVersion;
	private final Map<Property<?>, Integer> defaultIndices = new TreeMap<>(Comparator.comparing(Property::propertyName));
	private int stateCount = 1;

	public StateDefinition() {
		this(Blocks.LATEST_PROTOCOL);
	}

	public StateDefinition(int protocolVersion) {
		this.protocolVersion = protocolVersion;
	}

	public int protocolVersion() {
		return protocolVersion;
	}

	public boolean isLegacy() {
		return protocolVersion < VER_1_13;
	}

	public void add(Property<?>... properties) {
		for (Property<?> property : properties) {
			register(property, 0);
		}
	}

	public <T extends Comparable<T>> void add(Property<T> property, T defaultValue) {
		int index = property.possibleValues().indexOf(defaultValue);
		if (index < 0) {
			throw new IllegalArgumentException("Invalid default for " + property.propertyName() + ": " + defaultValue);
		}
		register(property, index);
	}

	private void register(Property<?> property, int defaultIndex) {
		if (defaultIndices.putIfAbsent(property, defaultIndex) != null) {
			throw new IllegalArgumentException("Duplicate property " + property.propertyName());
		}
		stateCount = Math.multiplyExact(stateCount, property.possibleValues().size());
	}

	boolean matches(Block block) {
		List<BlockState> states = block.states();
		return states.size() == stateCount && block.defaultBlockState() == states.get(defaultStateIndex())
			&& Iterables.elementsEqual(defaultIndices.keySet(), states.get(0).properties().keySet());
	}

	int defaultStateIndex() {
		int index = 0;
		for (Map.Entry<Property<?>, Integer> entry : defaultIndices.entrySet()) {
			index = index * entry.getKey().possibleValues().size() + entry.getValue();
		}
		return index;
	}

	List<BlockState> build(Block block) {
		ImmutableList.Builder<BlockState> states = ImmutableList.builder();
		for (int index = 0; index < stateCount; index++) {
			states.add(new BlockState(block, index, valuesAt(index)));
		}
		return states.build();
	}

	private ImmutableMap<Property<?>, Comparable<?>> valuesAt(int index) {
		// Properties are sorted by name, with the last property changing fastest.
		ImmutableMap.Builder<Property<?>, Comparable<?>> values = ImmutableMap.builder();
		int stride = stateCount;
		for (Property<?> property : defaultIndices.keySet()) {
			List<? extends Comparable<?>> domain = property.possibleValues();
			stride /= domain.size();
			values.put(property, domain.get(index / stride % domain.size()));
		}
		return values.build();
	}
}

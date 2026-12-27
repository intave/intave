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

package de.jpx3.intave.block.state;

import com.google.common.collect.ImmutableMap;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.Block;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.property.Property;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

public final class BlockState {
	private final Block block;
	private final int index;
	private final Map<Property<?>, Comparable<?>> properties;

	public BlockState(Block block, int index, ImmutableMap<Property<?>, Comparable<?>> properties) {
		if (block.states() != null) {
			throw new IllegalStateException("States already defined for " + block.material());
		}
		this.block = block;
		this.index = index;
		this.properties = properties;
	}

	public Block block() {
		return block;
	}

	public int indexInBlock() {
		return index;
	}

	public int globalId() {
		return block.firstGlobalId() + index;
	}

	public Material material() {
		return block.stateMaterial(this);
	}

	public Map<Property<?>, Comparable<?>> properties() {
		return properties;
	}

	public <T extends Comparable<T>> @Nullable T property(Property<T> property) {
		return property.valueType().cast(properties.get(property));
	}

	public <T extends Comparable<T>> BlockState withProperty(Property<T> property, T value) {
		Comparable<?> current = properties.get(property);
		if (current == null) {
			throw new IllegalArgumentException(block.material() + " has no property " + property.propertyName());
		}
		if (current.equals(value)) {
			return this;
		}

		// The last property changes fastest in the block's state list.
		int targetIndex = 0;
		for (Map.Entry<Property<?>, Comparable<?>> entry : properties.entrySet()) {
			List<?> domain = entry.getKey().possibleValues();
			int digit = domain.indexOf(entry.getKey() == property ? value : entry.getValue());
			if (digit < 0) {
				throw new IllegalArgumentException("Invalid " + property.propertyName() + " value " + value);
			}
			targetIndex = targetIndex * domain.size() + digit;
		}
		return block.states().get(targetIndex);
	}

	public RawVector3d getOffset(User user, BlockPosition position) {
		return block.getOffset(user, position);
	}

	public BlockShape outlineShape(User user, World world, BlockPosition position) {
		return block.outlineShape(user, this, world, position);
	}

	public BlockShape outlineShape(User user, World world, BlockPosition position, SimulationEnvironment environment) {
		return block.outlineShape(user, this, world, position, environment);
	}

	public BlockShape interactionShape(User user, World world, BlockPosition position) {
		return block.interactionShape(user, this, world, position);
	}

	public BlockShape collisionShape(User user, World world, BlockPosition position) {
		return block.collisionShape(user, this, world, position);
	}

	public BlockShape collisionShape(User user, World world, BlockPosition position, SimulationEnvironment environment) {
		return block.collisionShape(user, this, world, position, environment);
	}

	public Fluid fluid() {
		return block.fluidStateOf(this);
	}

	@Override
	public String toString() {
		String name = material().name();
		if (properties.isEmpty()) {
			return name;
		}
		StringJoiner values = new StringJoiner(",", name + "[", "]");
		for (Property<?> property : properties.keySet()) {
			values.add(property.propertyName() + "=" + valueName(property));
		}
		return values.toString();
	}

	private <T extends Comparable<T>> String valueName(Property<T> key) {
		return key.valueName(property(key));
	}
}

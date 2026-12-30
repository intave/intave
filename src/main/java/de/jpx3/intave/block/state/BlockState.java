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
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.Block;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.property.Property;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.JsonStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;
import io.netty.buffer.ByteBuf;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.TreeMap;

public final class BlockState {
	private static final StreamCodec<ByteBuf, ByteBuf, Comparable<?>> PROPERTY_CODEC = StreamCodec.of(
		(buffer, value) -> {
			if (value instanceof Boolean) {
				buffer.writeByte(0);
				buffer.writeBoolean((Boolean) value);
			} else if (value instanceof Integer) {
				buffer.writeByte(1);
				buffer.writeInt((Integer) value);
			} else if (value instanceof String) {
				buffer.writeByte(2);
				ByteBufStreamCodecs.STRING.encode(buffer, (String) value);
			} else {
				throw new IllegalArgumentException("Unsupported block state property: " + value);
			}
		},
		buffer -> {
			switch (buffer.readUnsignedByte()) {
				case 0:
					return buffer.readBoolean();
				case 1:
					return buffer.readInt();
				case 2:
					return ByteBufStreamCodecs.STRING.decode(buffer);
				default:
					throw new IllegalStateException("Unknown block state property type");
			}
		}
	);
	public static final StreamCodec<ByteBuf, ByteBuf, Map<String, Comparable<?>>> NAMED_PROPERTIES_CODEC =
		ByteBufStreamCodecs.mapCodec(ByteBufStreamCodecs.STRING, PROPERTY_CODEC);

	public static final StreamCodec<JsonReader, JsonWriter, BlockState> JSON_CODEC = JsonStreamCodecs.object(
		// A filled pre-1.17 cauldron can report WATER_CAULDRON while its properties belong to CAULDRON.
		JsonStreamCodecs.field("type", Material.JSON_CODEC, state -> state.block.material(), Material.AIR),
		JsonStreamCodecs.field("definitionProtocol", JsonStreamCodecs.INTEGER, state -> state.block.definitionProtocol(), Blocks.LATEST_PROTOCOL),
		JsonStreamCodecs.field("properties", JsonStreamCodecs.stringMapCodec(JsonStreamCodecs.JSON_PRIMITIVE),
			BlockState::namedProperties, Collections.emptyMap()),
		BlockState::fromProperties
	);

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

	public boolean isAir() {
		return material().isAir();
	}

	public Material material() {
		return block.stateMaterial(this);
	}

	public Map<Property<?>, Comparable<?>> properties() {
		return properties;
	}

	public Map<String, Comparable<?>> namedProperties() {
		if (properties.isEmpty()) {
			return Collections.emptyMap();
		}
		Map<String, Comparable<?>> result = new TreeMap<>();
		properties.forEach((key, value) -> result.put(key.propertyName(), value instanceof Enum<?> ? propertyName(key, value) : value));
		return Collections.unmodifiableMap(result);
	}

	private static <T extends Comparable<T>> String propertyName(Property<T> key, Comparable<?> value) {
		return key.valueName(key.valueType().cast(value));
	}

	public static BlockState fromProperties(Material type, int protocol, Map<String, ? extends Comparable<?>> values) {
		Block block = Blocks.forProtocol(protocol).blockForState(type);
		if (block == null) {
			block = Blocks.get(type);
		}
		if (block == null) {
			return Blocks.AIR.defaultBlockState();
		}
		BlockState base = block.defaultBlockState();
		return values.isEmpty() ? base : base.withProperties(values);
	}

	public BlockState withProperties(Map<String, ? extends Comparable<?>> values) {
		BlockState state = this;
		for (Property<?> property : properties.keySet()) {
			Comparable<?> value = values.get(property.propertyName());
			if (value != null) {
				state = state.withValue(property, value.toString());
			}
		}
		return state;
	}

	private <T extends Comparable<T>> BlockState withValue(Property<T> property, String value) {
		// Old recordings can contain the Java enum name (X_AXIS) instead of its block property value (x).
		Optional<T> parsed = property.parse(value);
		if (!parsed.isPresent()) {
			parsed = property.parse(value.toLowerCase(Locale.ROOT));
		}
		return parsed.isPresent() ? withProperty(property, parsed.get()) : this;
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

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

import com.google.common.collect.ImmutableBiMap;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.state.property.BlockStateProperties;
import de.jpx3.intave.block.state.property.Property;
import de.jpx3.intave.resource.Resources;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;

import static de.jpx3.intave.codec.JsonStreamCodecs.INTEGER;
import static de.jpx3.intave.codec.JsonStreamCodecs.decodeFromString;
import static de.jpx3.intave.codec.JsonStreamCodecs.stringMapCodec;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;

final class BlockStateTables {
	private static final ImmutableBiMap<String, Property<?>> BY_FIELD_NAME = indexFields();
	private static final String DIRECTORY = "registry/block_states/";
	static final Map<String, Integer> INDEX = Map.copyOf(decodeFromString(
		stringMapCodec(INTEGER), Resources.resourceFromJarOrTestBuild(DIRECTORY + "index.json").readAsString()
	));

	private BlockStateTables() {
	}

	static String read(int table) {
		return Resources.resourceFromJarOrTestBuild(DIRECTORY + table + ".json").readAsString();
	}

	static JsonObject table(int tableId) {
		JsonObject table = JsonParser.parseString(read(tableId)).getAsJsonObject();
		if (table.get("schemaVersion").getAsInt() != 5) {
			throw new IllegalArgumentException("Unsupported block state table " + tableId);
		}
		return table;
	}

	/** Keep the server exports intact. The client's getStateFromMeta differs for these four families. */
	static JsonObject decodedProperties(int protocol, JsonArray row) {
		Material material = Material.valueOf(row.get(1).getAsString());
		int metadata = row.get(0).getAsInt() & 15;
		JsonObject values = row.get(2).getAsJsonObject().deepCopy();
		if (material == Material.VINE) {
			// A vine only attaches upwards after checking the block above it.
			values.addProperty("UP", false);
		} else if (values.has("DOOR_HINGE")) {
			// The other half supplies these properties when the world is queried.
			if (values.get("DOUBLE_BLOCK_HALF").getAsString().equals("upper")) {
				values.addProperty("HORIZONTAL_FACING", "north");
			} else {
				values.addProperty("DOOR_HINGE", "left");
			}
		} else if (protocol < VER_1_9 && material == Material.TRIPWIRE) {
			// The original export omitted suspended, which sorts just before west.
			values.addProperty("SUSPENDED", (metadata & 2) != 0);
			values.add("WEST", values.remove("WEST"));
		} else if (protocol < VER_1_9 && material == Material.COMMAND_BLOCK) {
			// Facing and conditional were introduced in 1.9.
			values = new JsonObject();
			values.addProperty("TRIGGERED", metadata == 1);
		}
		return values;
	}

	static List<Property<?>> properties() {
		return BY_FIELD_NAME.values().asList();
	}

	static Property<?> property(String name) {
		Property<?> property = BY_FIELD_NAME.get(name);
		if (property == null) {
			throw new IllegalStateException("Unknown block property field: " + name);
		}
		return property;
	}

	static String fieldName(Property<?> property) {
		String name = BY_FIELD_NAME.inverse().get(property);
		if (name == null) {
			throw new IllegalArgumentException("Unregistered block property: " + property.propertyName());
		}
		return name;
	}

	private static ImmutableBiMap<String, Property<?>> indexFields() {
		ImmutableBiMap.Builder<String, Property<?>> fields = ImmutableBiMap.builder();
		try {
			for (Field field : BlockStateProperties.class.getFields()) {
				int modifiers = field.getModifiers();
				if (field.getType() == Property.class && Modifier.isStatic(modifiers) && Modifier.isFinal(modifiers)) {
					fields.put(field.getName(), (Property<?>) field.get(null));
				}
			}
		} catch (IllegalAccessException exception) {
			throw new ExceptionInInitializerError(exception);
		}
		return fields.build();
	}
}

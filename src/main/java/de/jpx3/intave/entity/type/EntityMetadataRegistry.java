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

package de.jpx3.intave.entity.type;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.registry.ProtocolRegistryFiles;

import java.util.*;

import static de.jpx3.intave.codec.JsonStreamCodecs.*;

/** Metadata fields as seen by one client protocol, including the fields inherited by each entity. */
public final class EntityMetadataRegistry {
	private static final ProtocolRegistryFiles<EntityMetadataRegistry> TABLES = new ProtocolRegistryFiles<>(
		"entity_metadata", Table.CODEC, EntityMetadataRegistry::new);
	private static final NavigableSet<Integer> PROTOCOLS = new TreeSet<>(TABLES.supportedProtocolVersions());
	private final Map<String, Layout> layouts = new HashMap<>();
	private final List<Serializer> serializers;
	private final Map<String, Integer> serializerIdsByName = new HashMap<>();
	private final Map<ValueType, Integer> serializerIds = new EnumMap<>(ValueType.class);

	public static EntityMetadataRegistry forProtocol(int protocol) {
		if (TABLES.supportedProtocolVersions().contains(protocol)) return TABLES.forProtocol(protocol);
		Integer previous = PROTOCOLS.floor(protocol);
		if (previous == null) throw new IllegalArgumentException("Unsupported entity metadata protocol " + protocol);
		return TABLES.forProtocol(previous);
	}

	public static Set<Integer> supportedProtocolVersions() {
		return TABLES.supportedProtocolVersions();
	}

	private EntityMetadataRegistry(Table table) {
		serializers = table.serializers;
		for (int id = 0; id < serializers.size(); id++) {
			Serializer serializer = serializers.get(id);
			if (serializerIdsByName.put(serializer.name, id) != null) throw new IllegalArgumentException("Duplicate serializer " + serializer.name);
			// Several serializers use the same encoding. Packet setters use its first registration.
			serializerIds.putIfAbsent(serializer.type, id);
		}
		Map<String, Definition> normalized = new HashMap<>();
		table.entities.forEach((name, definition) -> {
			if (normalized.put(normalize(name), definition) != null) throw new IllegalArgumentException("Duplicate entity " + name);
			for (Field field : definition.fields.values()) {
				if (field.serializer != null && !serializerIdsByName.containsKey(field.serializer)) {
					throw new IllegalArgumentException("Unknown serializer " + field.serializer + " for " + name + "." + field.name);
				}
			}
		});
		Set<String> resolving = new HashSet<>();
		for (String name : normalized.keySet()) resolve(name, normalized, resolving);
		table.entities.keySet().forEach(name -> layouts.put(name, layouts.get(normalize(name))));
	}

	private Layout resolve(String name, Map<String, Definition> definitions, Set<String> resolving) {
		Layout known = layouts.get(name);
		if (known != null) return known;
		Definition definition = definitions.get(name);
		if (definition == null) throw new IllegalArgumentException("Unknown metadata parent " + name);
		if (!resolving.add(name)) throw new IllegalArgumentException("Circular metadata parent for " + name);
		Layout layout = definition.parent == null ? null : resolve(normalize(definition.parent), definitions, resolving);
		if (layout == null || !definition.fields.isEmpty()) {
			Map<Integer, Field> fields = layout == null ? new TreeMap<>() : new TreeMap<>(layout.fields);
			fields.putAll(definition.fields);
			layout = new Layout(name, fields);
		}
		layouts.put(name, layout);
		resolving.remove(name);
		return layout;
	}

	public Field fieldAt(String entityName, int index) {
		Layout layout = layoutOf(entityName);
		return layout == null ? null : layout.fields.get(index);
	}

	public Field fieldAt(EntityTypeData entity, int index) {
		Layout layout = layoutOf(entity.name());
		if (layout == null) return fieldAt(entity.isLivingEntity() ? "living_entity" : "base_entity", index);
		return layout.fields.get(index);
	}

	public int indexOf(String entityName, String key) {
		Layout layout = layoutOf(entityName);
		return layout == null ? -1 : layout.indices.getOrDefault(key, -1);
	}

	private Layout layoutOf(String name) {
		Layout layout = layouts.get(name);
		return layout != null ? layout : layouts.get(normalize(name));
	}

	public Serializer serializer(int id) {
		if (id < 0 || id >= serializers.size()) {
			throw new IllegalArgumentException("Unknown entity metadata serializer " + id + " (registered serializers=" + serializers.size() + ")");
		}
		return serializers.get(id);
	}

	public int serializerId(ValueType type) {
		return serializerIds.getOrDefault(type, -1);
	}

	public int serializerId(String entity, int index) {
		Field field = fieldAt(entity, index);
		return field == null ? -1 : serializerIdsByName.getOrDefault(field.serializer, -1);
	}

	public enum ValueType {
		BYTE, SHORT, INT, FLOAT, STRING, ITEM, LEGACY_POSITION, ROTATIONS,
		VAR_INT, VAR_LONG, BLOCK_STATE, COMPONENT, OPTIONAL_COMPONENT, BOOLEAN, POSITION,
		OPTIONAL_POSITION, OPTIONAL_UUID, NBT, PARTICLE, PARTICLES, VILLAGER,
		OPTIONAL_INT, POSE, GLOBAL_POSITION, VECTOR, QUATERNION, PROFILE, PAINTING
	}

	public static final class Serializer {
		private static final StreamCodec<JsonReader, JsonWriter, Serializer> CODEC = object(
			stringField("name", (Serializer s) -> s.name),
			field("type", enumCodec(ValueType.class), s -> s.type, null), Serializer::new);
		public final String name;
		public final ValueType type;

		private Serializer(String name, ValueType type) {
			this.name = Objects.requireNonNull(name, "Missing serializer name");
			this.type = Objects.requireNonNull(type, "Missing serializer wire type");
		}
	}

	private static String normalize(String name) {
		return name.toLowerCase(Locale.ROOT).replace("_", "").replace(" ", "");
	}

	private static <T> StreamCodec<JsonReader, JsonWriter, Map<Integer, T>> indexed(StreamCodec<JsonReader, JsonWriter, T> codec) {
		return stringMapCodec(codec).beforeAndAfter(strings -> {
			Map<Integer, T> result = new TreeMap<>();
			strings.forEach((id, value) -> {
				if (result.put(Integer.parseInt(id), value) != null) throw new IllegalArgumentException("Duplicate metadata ID " + id);
			});
			return Collections.unmodifiableMap(result);
		}, ids -> {
			Map<String, T> result = new LinkedHashMap<>();
			ids.forEach((id, value) -> result.put(id.toString(), value));
			return result;
		});
	}

	private static final class Table {
		private static final StreamCodec<JsonReader, JsonWriter, Table> CODEC = object(
			field("serializers", listCodecOf(Serializer.CODEC), (Table t) -> t.serializers, null),
			field("entities", stringMapCodec(Definition.CODEC), t -> t.entities, null), Table::new);
		private final List<Serializer> serializers;
		private final Map<String, Definition> entities;

		private Table(List<Serializer> serializers, Map<String, Definition> entities) {
			this.serializers = Objects.requireNonNull(serializers, "Missing metadata serializers");
			this.entities = Objects.requireNonNull(entities, "Missing metadata entities");
		}
	}

	public static final class Field {
		private static final StreamCodec<JsonReader, JsonWriter, Map<Integer, String>> LABELS = indexed(STRING);
		private static final StreamCodec<JsonReader, JsonWriter, Field> CODEC = object(
			v -> new Field(v.value(0), v.value(1), v.value(2), v.value(3), v.value(4), v.value(5)),
			stringField("name", (Field f) -> f.name), stringField("key", f -> f.key),
			stringField("label", f -> f.label), stringField("serializer", f -> f.serializer),
			field("flags", LABELS, f -> f.flags, Collections.emptyMap()),
			field("values", LABELS, f -> f.values, Collections.emptyMap()));

		public final String name, key, label, serializer;
		public final Map<Integer, String> flags, values;

		private Field(String name, String key, String label, String serializer, Map<Integer, String> flags, Map<Integer, String> values) {
			this.name = Objects.requireNonNull(name, "Missing metadata field name");
			this.key = key == null ? name : key;
			this.label = label == null ? name : label;
			this.serializer = serializer;
			this.flags = flags;
			this.values = values;
		}
	}

	private static final class Definition {
		private static final StreamCodec<JsonReader, JsonWriter, Definition> CODEC = object(
			stringField("parent", (Definition d) -> d.parent),
			field("fields", indexed(Field.CODEC), d -> d.fields, Collections.emptyMap()), Definition::new);
		private final String parent;
		private final Map<Integer, Field> fields;

		private Definition(String parent, Map<Integer, Field> fields) {
			this.parent = parent;
			this.fields = fields;
		}
	}

	private static final class Layout {
		private final Map<Integer, Field> fields;
		private final Map<String, Integer> indices = new HashMap<>();

		private Layout(String entity, Map<Integer, Field> fields) {
			this.fields = fields;
			fields.forEach((index, field) -> {
				if (index < 0 || index >= 255) throw new IllegalArgumentException("Invalid entity metadata index " + index);
				if (indices.put(field.key, index) != null) {
					throw new IllegalArgumentException("Ambiguous metadata key " + entity + "." + field.key);
				}
			});
		}
	}
}

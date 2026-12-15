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

import com.google.common.collect.BiMap;
import com.google.common.collect.HashBiMap;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.Material;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.MaterialAndVariant;
import de.jpx3.intave.share.MinecraftKey;

import java.io.IOException;
import java.util.*;

import static de.jpx3.intave.codec.JsonStreamCodecs.*;

public final class BlockStates {
	private static final String DIRECTORY = "registry/block_states/";
	private static final StreamCodec<JsonReader, JsonWriter, List<BlockState>> STATES = listCodecOf(BlockState.JSON_CODEC);
	private static final StreamCodec<JsonReader, JsonWriter, List<Block>> BLOCKS = listCodecOf(Block.JSON_CODEC);
	static final StreamCodec<JsonReader, JsonWriter, BlockStates> JSON_CODEC = of(
		(writer, registry) -> {
			writer.beginObject().name("schemaVersion").value(2).name("legacy").value(registry.legacy);
			if (registry.legacy) {
				STATES.encode(writer.name("states"), new ArrayList<>(registry.legacyStates.values()));
			} else {
				BLOCKS.encode(writer.name("blocks"), new ArrayList<>(registry.blocks.values()));
			}
			writer.endObject();
		},
		BlockStates::read
	);

	private final boolean legacy;
	private final Map<Integer, BlockState> legacyStates = new TreeMap<>();
	private final BiMap<Integer, MinecraftKey> blockNames = HashBiMap.create();
	private final NavigableMap<Integer, Block> blocks = new TreeMap<>();
	private final Map<String, List<BlockState>> defaultsByName;
	private final Material[] materialsByStateId;
	private final Material[] materialsByBlockId;

	private BlockStates(boolean legacy, List<BlockState> states, List<Block> blocks) {
		this.legacy = legacy;
		if (legacy) {
			materialsByStateId = new Material[4096];
			materialsByBlockId = new Material[256];
			for (BlockState state : states) {
				int id = state.id();
				if (id < 0 || id >= 4096 || legacyStates.put(id, state) != null) {
					throw new IllegalStateException("Invalid legacy registry ID: " + id);
				}
				int blockId = id >> 4;
				MinecraftKey key = blockNames.computeIfAbsent(blockId, LegacyBlockNames.BY_ID::get);
				if (key == null) throw new IllegalStateException("Missing legacy block name for " + blockId);
				Material material = state.material();
				materialsByStateId[id] = material;
				Material previous = materialsByBlockId[blockId];
				if (previous == null) {
					materialsByBlockId[blockId] = material;
				} else if (previous != material) {
					Material aggregate = Material.getMaterial("LEGACY_" + key.path().toUpperCase(Locale.ROOT));
					if (aggregate == null) throw new IllegalStateException("Missing legacy material for " + key);
					materialsByBlockId[blockId] = aggregate;
				}
			}
		} else {
			int end = 0;
			for (Block block : blocks) {
				if (block.start != end) {
					throw new IllegalStateException("Noncontiguous block registry at " + block.start);
				}
				this.blocks.put(block.start, block);
				// Vanilla assigns states by iterating the block registry in numeric ID order.
				blockNames.put(blockNames.size(), block.nameKey());
				end = block.end;
			}
			materialsByStateId = new Material[end];
			materialsByBlockId = new Material[blocks.size()];
			for (int i = 0; i < blocks.size(); i++) {
				Block block = blocks.get(i);
				materialsByBlockId[i] = block.material();
				block.indexMaterials(materialsByStateId);
			}
		}
		defaultsByName = indexDefaults();
	}

	public static Set<Integer> supportedProtocolVersions() {
		return Registries.BY_PROTOCOL.keySet();
	}

	public static @Nullable MinecraftKey blockKey(int protocolVersion, int blockId) {
		return registryFor(protocolVersion).blockNames.get(blockId);
	}

	public static int blockId(int protocolVersion, MinecraftKey key) {
		Integer id = registryFor(protocolVersion).blockNames.inverse().get(key);
		if (id == null) throw new IllegalArgumentException("Unknown block " + key + " for protocol " + protocolVersion);
		return id;
	}

	public static boolean hasBlock(int protocolVersion, MinecraftKey key) {
		return registryFor(protocolVersion).blockNames.containsValue(key);
	}

	/** Resolves a wire state ID directly, without constructing its property map. */
	public static Material materialOf(int protocolVersion, int stateId) {
		Material[] materials = registryFor(protocolVersion).materialsByStateId;
		if (stateId < 0 || stateId >= materials.length || materials[stateId] == null) {
			throw new IllegalArgumentException("Unknown block state " + stateId + " for protocol " + protocolVersion);
		}
		return materials[stateId];
	}

	/** Resolves a registry name. Ambiguous pre-flattening names return a LEGACY_ aggregate. */
	public static Material materialOf(int protocolVersion, MinecraftKey key) {
		return materialOfBlockId(protocolVersion, blockId(protocolVersion, key));
	}

	public static Material materialOfBlockId(int protocolVersion, int blockId) {
		Material[] materials = registryFor(protocolVersion).materialsByBlockId;
		if (blockId < 0 || blockId >= materials.length || materials[blockId] == null) {
			throw new IllegalArgumentException("Unknown block ID " + blockId + " for protocol " + protocolVersion);
		}
		return materials[blockId];
	}

	/** Metadata is the four-bit value from the legacy wire, before native normalization. */
	public static Material materialOf(int protocolVersion, MinecraftKey key, int metadata) {
		if (!registryFor(protocolVersion).legacy || (metadata & ~15) != 0) {
			throw new IllegalArgumentException("Invalid legacy metadata " + metadata + " for protocol " + protocolVersion);
		}
		return materialOf(protocolVersion, blockId(protocolVersion, key) << 4 | metadata);
	}

	public static BlockState stateOf(int protocolVersion, int stateId) {
		BlockState state = registryFor(protocolVersion).stateOf(stateId);
		if (state == null)
			throw new IllegalArgumentException("Unknown block state " + stateId + " for protocol " + protocolVersion);
		return state;
	}

	public static BlockState stateOf(int protocolVersion, MinecraftKey key, Map<String, String> properties) {
		BlockState state = registryFor(protocolVersion).find(key.fullKey(), properties);
		if (state == null) throw new IllegalArgumentException("Unknown block state " + key + properties + " for protocol " + protocolVersion);
		return state;
	}


	public static Optional<MaterialAndVariant> materialAndVariantOf(int protocolVersion, int stateId) {
		return Resolution.resolve(protocolVersion, stateId);
	}

	public static void invalidateMaterialAndVariantCache() {
		Resolution.invalidateCache();
	}

	/**
	 * Translates by block identity and properties, never by numeric ID similarity.
	 * Added properties use the target block's actual default; unsupported values fail explicitly.
	 * Legacy targets project onto native metadata: neighbor-derived and block-entity
	 * properties are supplied by the world, not reconstructed by this state-only API.
	 */
	public static BlockState translate(int sourceProtocol, int stateId, int targetProtocol) {
		BlockState source = stateOf(sourceProtocol, stateId);
		BlockState result = findTranslation(sourceProtocol, source, targetProtocol);
		if (result == null)
			throw new UnsupportedOperationException("Block state " + source + " from protocol " + sourceProtocol
				+ " cannot be represented in protocol " + targetProtocol);
		return result;
	}

	/** The equivalent wire ID, or empty if the client cannot represent the server's state. */
	public static OptionalInt clientStateId(int serverProtocol, int serverStateId, int clientProtocol) {
		if (serverProtocol == clientProtocol) return OptionalInt.of(serverStateId);
		BlockState source = registryFor(serverProtocol).stateOf(serverStateId);
		if (source == null) return OptionalInt.empty();
		BlockState target = findTranslation(serverProtocol, source, clientProtocol);
		return target == null ? OptionalInt.empty() : OptionalInt.of(target.id());
	}

	static @Nullable BlockState findTranslation(int sourceProtocol, BlockState source, int targetProtocol) {
		if (sourceProtocol == targetProtocol) {
			return source;
		}
		BlockStates target = registryFor(targetProtocol);
		String name = LegacyProperties.nameForTarget(source, sourceProtocol, targetProtocol);
		if (source.legacy() && target.legacy) {
			BlockState candidate = target.stateOf(source.id());
			if (candidate != null && LegacyProperties.name(candidate).equals(name))
				return candidate;
		}
		return name == null ? null : target.find(name, LegacyProperties.propertiesForTarget(source, targetProtocol));
	}

	static BlockStates registryFor(int protocol) {
		BlockStates registry = Registries.BY_PROTOCOL.get(protocol);
		if (registry == null) {
			throw new IllegalArgumentException("Unsupported block-state protocol: " + protocol);
		}
		return registry;
	}

	private static Map<Integer, BlockStates> loadRegistries() {
		Index index = Index.get();
		Map<String, BlockStates> byVersion = new HashMap<>();
		Map<Integer, BlockStates> byProtocol = new LinkedHashMap<>();
		index.protocols().forEach((protocol, version) -> {
			BlockStates registry = byVersion.computeIfAbsent(version, BlockStates::loadRegistry);
			byProtocol.put(Integer.parseInt(protocol), registry);
		});
		return Collections.unmodifiableMap(byProtocol);
	}

	private static BlockStates loadRegistry(String version) {
		String json = Resources.resourceFromJarOrBuild(DIRECTORY + version + ".json").readAsString();
		return decodeFromString(JSON_CODEC, json);
	}

	private static BlockStates read(JsonReader reader) throws IOException {
		int version = 0;
		Boolean legacy = null;
		List<BlockState> states = null;
		List<Block> blocks = null;
		reader.beginObject();
		while (reader.hasNext()) {
			switch (reader.nextName()) {
				case "schemaVersion": version = reader.nextInt(); break;
				case "legacy": legacy = reader.nextBoolean(); break;
				case "states": states = STATES.decode(reader); break;
				case "blocks": blocks = BLOCKS.decode(reader); break;
				default: reader.skipValue();
			}
		}
		reader.endObject();
		if (version != 2) {
			throw new IllegalStateException("Unsupported block-state table schema: " + version);
		}
		if (legacy == null || (legacy ? states == null : blocks == null)) {
			throw new IllegalStateException("Missing block-state table data");
		}
		return new BlockStates(legacy, states, blocks);
	}

	private BlockState stateOf(int id) {
		if (legacy) {
			return legacyStates.get(id);
		}
		Map.Entry<Integer, Block> entry = blocks.floorEntry(id);
		if (entry == null || id >= entry.getValue().end) {
			return null;
		}
		return entry.getValue().stateOf(id, materialsByStateId[id]);
	}

	BlockState find(String name, Map<String, String> properties) {
		List<BlockState> candidates = defaultsByName.getOrDefault(name, Collections.emptyList());
		if (legacy) {
			Map<String, String> wanted = new HashMap<>(properties);
			wanted.remove("waterlogged", "false");
			LegacyProperties.removeDerivedLegacyProperties(name, wanted);
			for (BlockState candidate : candidates) {
				Map<String, String> actual = LegacyProperties.properties(candidate);
				actual.remove("waterlogged", "false");
				LegacyProperties.removeDerivedLegacyProperties(name, actual);
				if (wanted.equals(actual)) {
					return candidate;
				}
			}
		} else {
			for (BlockState defaults : candidates) {
				Block block = blocks.floorEntry(defaults.id()).getValue();
				int id = block.stateIdOf(defaults, properties);
				if (id >= 0) {
					return id == defaults.id() ? defaults : block.stateOf(id, materialsByStateId[id]);
				}
			}
		}
		return null;
	}

	private Map<String, List<BlockState>> indexDefaults() {
		List<BlockState> candidates = new ArrayList<>(legacyStates.values());
		for (Block block : blocks.values()) {
			for (int id : block.defaultIds()) {
				candidates.add(block.stateOf(id, materialsByStateId[id]));
			}
		}
		Map<String, List<BlockState>> index = new HashMap<>();
		for (BlockState candidate : candidates) {
			String name = LegacyProperties.name(candidate);
			index.computeIfAbsent(name, key -> new ArrayList<>()).add(candidate);
		}
		return index;
	}

	private static final class Registries {
		private static final Map<Integer, BlockStates> BY_PROTOCOL = loadRegistries();
	}

	private static final class LegacyBlockNames {
		private static final Map<Integer, MinecraftKey> BY_ID = load();

		private static Map<Integer, MinecraftKey> load() {
			String json = Resources.resourceFromJarOrBuild(DIRECTORY + "legacy_block_names.json").readAsString();
			Map<Integer, MinecraftKey> names = new HashMap<>();
			decodeFromString(stringMapCodec(STRING), json).forEach((id, key) ->
				names.put(Integer.parseInt(id), MinecraftKey.from(key)));
			return names;
		}
	}
}


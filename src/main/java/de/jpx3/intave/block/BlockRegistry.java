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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.state.property.Property;
import de.jpx3.intave.block.type.Material;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static de.jpx3.intave.block.LegacyBlockMappings.METADATA_COUNT;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_17;

public final class BlockRegistry {
	private final int protocol;
	private final Block[] blocksByMaterial = new Block[Material.blocks().size()];
	private final int[] blockIds = new int[blocksByMaterial.length];
	private final Block[] blocksById;
	private final BlockState[] statesById;
	private final int[] firstStateIds;
	private final int[][] legacyStateIds;

	BlockRegistry(int protocol) {
		this.protocol = protocol;
		Arrays.fill(blockIds, -1);
		if (isLegacy()) {
			blocksById = new Block[LegacyBlockMappings.BLOCK_ID_COUNT];
			firstStateIds = null;
			legacyStateIds = new int[blocksByMaterial.length][];
			statesById = indexLegacyBlocks();
		} else {
			List<Material> order = BlockOrder.forProtocol(protocol);
			blocksById = new Block[order.size()];
			firstStateIds = new int[blocksByMaterial.length];
			legacyStateIds = null;
			statesById = indexFlattenedBlocks(order);
		}
	}

	private boolean isLegacy() {
		return protocol < VER_1_13;
	}

	private BlockState[] indexFlattenedBlocks(List<Material> order) {
		List<BlockState> orderedStates = new ArrayList<>();
		for (int blockId = 0; blockId < order.size(); blockId++) {
			Material material = order.get(blockId);
			int index = material.ordinal();
			if (blocksByMaterial[index] != null) {
				throw new IllegalStateException("Duplicate block " + material + " in protocol " + protocol);
			}
			Block block = Blocks.resolve(material, protocol);
			blocksByMaterial[index] = block;
			blocksById[blockId] = block;
			blockIds[index] = blockId;
			firstStateIds[index] = orderedStates.size();
			orderedStates.addAll(block.states());
		}
		return orderedStates.toArray(new BlockState[0]);
	}

	private BlockState[] indexLegacyBlocks() {
		BlockState[] mappings = LegacyBlockMappings.forProtocol(protocol, blocksByMaterial);
		for (int blockId = 0; blockId < blocksById.length; blockId++) {
			int firstStateId = blockId * METADATA_COUNT;
			Block first = null;
			boolean mixed = false;
			for (int id = firstStateId; id < firstStateId + METADATA_COUNT; id++) {
				BlockState state = mappings[id];
				if (state == null) {
					continue;
				}
				if (first == null) {
					first = state.block();
				} else if (first != state.block()) {
					mixed = true;
				}
				indexLegacyState(blockId, id, state);
			}
			if (!mixed) {
				blocksById[blockId] = first;
			}
		}
		return mappings;
	}

	private void indexLegacyState(int blockId, int id, BlockState state) {
		Block block = state.block();
		int material = block.material().ordinal();
		int[] ids = legacyStateIds[material];
		if (ids == null) {
			blockIds[material] = blockId;
			ids = new int[block.states().size()];
			Arrays.fill(ids, -1);
			legacyStateIds[material] = ids;
		} else if (blockIds[material] != blockId) {
			blockIds[material] = -1;
		}

		int index = state.indexInBlock();
		if (ids[index] == -1) {
			ids[index] = id;
		}
	}

	public @Nullable Block get(@Nullable Material material) {
		return material == null || !material.isBlock() ? null : blocksByMaterial[material.ordinal()];
	}

	/** From 1.13 to 1.16 the water level selected a material within the single cauldron block. */
	public @Nullable Block blockForState(Material material) {
		if (material == Material.WATER_CAULDRON && protocol >= VER_1_13 && protocol < VER_1_17) {
			return get(Material.CAULDRON);
		}
		return get(material);
	}

	public @Nullable Block get(@Nullable String name) {
		return get(Material.getMaterial(name));
	}

	/** @deprecated Use {@link #get(Material)} with the client material. */
	@Deprecated
	public @Nullable Block get(@Nullable org.bukkit.Material material) {
		return material == null ? null : get(material.name());
	}

	/** Null for unknown IDs or when different metadata values select different materials. */
	public @Nullable Block blockById(int blockId) {
		return blockId < 0 || blockId >= blocksById.length ? null : blocksById[blockId];
	}

	public int blockId(Material material) {
		int id = material.isBlock() ? blockIds[material.ordinal()] : -1;
		if (id < 0) {
			throw new IllegalArgumentException("No unique block ID for " + material + " in protocol " + protocol);
		}
		return id;
	}

	public int defaultStateId(Material material) {
		Block block = get(material);
		if (block == null) {
			throw new IllegalArgumentException("No default state for " + material + " in protocol " + protocol);
		}
		return stateId(block.defaultBlockState());
	}

	public boolean hasStateId(int stateId) {
		return stateId >= 0 && stateId < statesById.length && statesById[stateId] != null;
	}

	/** Legacy metadata leaves gaps between valid wire IDs. Returns -1 at the end of the registry. */
	public int stateIdAtOrAfter(int start) {
		for (int id = start; id >= 0 && id < statesById.length; id++) {
			if (statesById[id] != null) {
				return id;
			}
		}
		return -1;
	}

	public BlockState stateById(int stateId) {
		if (!hasStateId(stateId)) {
			throw new IllegalArgumentException("Unknown wire state ID " + stateId + " for protocol " + protocol);
		}
		return statesById[stateId];
	}

	/** Returns the first wire ID when multiple legacy IDs share the same state. */
	public int stateId(BlockState state) {
		Block block = state.block();
		int material = block.material().ordinal();
		if (get(block.material()) != block) {
			throw new IllegalArgumentException("Unregistered block definition for " + block.material() + " in protocol " + protocol);
		}
		int index = state.indexInBlock();
		if (!isLegacy()) {
			return firstStateIds[material] + index;
		}
		int id = legacyStateIds[material][index];
		if (id < 0) {
			throw new IllegalArgumentException("No metadata for " + block.material() + " " + state.properties() + " in protocol " + protocol);
		}
		return id;
	}

	/** Preserve the original legacy encoding when the changed state has a matching slot. */
	public <T extends Comparable<T>> int withProperty(int wireId, Property<T> property, T value) {
		BlockState state = stateById(wireId);
		BlockState changed = state.withProperty(property, value);
		if (changed == state) {
			return wireId;
		}
		int targetId = stateId(changed);
		if (!isLegacy()) {
			return targetId;
		}

		// Still water uses another block ID, while tripwire differs by a metadata bit.
		int offset = wireId - stateId(state);
		int candidate = targetId + offset;
		return hasStateId(candidate) && statesById[candidate] == changed ? candidate : targetId;
	}

	int legacyVariantId(BlockState state) {
		return isLegacy() ? stateId(state) & 15 : -1;
	}

	public int legacyVariantId(int wireId) {
		if (!isLegacy()) {
			return -1;
		}
		BlockState state = stateById(wireId);
		// Tripwire kept the old slots when 1.9 removed its suspended flag.
		return state.block().material() == Material.TRIPWIRE ? legacyVariantId(state) : wireId & 15;
	}
}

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

import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static de.jpx3.intave.version.ProtocolVersions.*;

public final class Blocks {
	private static final Map<Material, List<Block>> DEFINITIONS = new EnumMap<>(Material.class);
	private static volatile BlockState[] globalStates = new BlockState[16];
	private static volatile int globalStateCount;
	private static final Map<Integer, Supplier<BlockRegistry>> REGISTRIES = new LinkedHashMap<>();
	private static final Set<Integer> SUPPORTED_PROTOCOLS = Collections.unmodifiableSet(REGISTRIES.keySet());
	public static final int LATEST_PROTOCOL = VER_26_4_1;

	// Reserve global state ID zero for air.
	public static final AirBlock AIR = (AirBlock) resolve(Material.AIR, LATEST_PROTOCOL);

	static {
		protocols(VER_1_7_10);
		protocols(VER_1_8);
		protocols(VER_1_9, VER_1_9_1, VER_1_9_2, VER_1_9_3);
		protocols(VER_1_10);
		protocols(VER_1_11, VER_1_11_1);
		protocols(VER_1_12, VER_1_12_1, VER_1_12_2);
		protocols(VER_1_13);
		protocols(VER_1_13_1, VER_1_13_2);
		protocols(VER_1_14, VER_1_14_1, VER_1_14_2, VER_1_14_3, VER_1_14_4);
		protocols(VER_1_15, VER_1_15_1, VER_1_15_2);
		protocols(VER_1_16, VER_1_16_1);
		protocols(VER_1_16_2, VER_1_16_3, VER_1_16_4);
		protocols(VER_1_17, VER_1_17_1, VER_1_18, VER_1_18_2);
		protocols(VER_1_19, VER_1_19_2);
		protocols(VER_1_19_3);
		protocols(VER_1_19_4);
		protocols(VER_1_20_1);
		protocols(VER_1_20_2);
		protocols(VER_1_20_3);
		protocols(VER_1_20_5, VER_1_21);
		protocols(VER_1_21_2);
		protocols(VER_1_21_4);
		protocols(VER_1_21_5);
		protocols(VER_1_21_6, VER_1_21_7);
		protocols(VER_1_21_9, VER_1_21_11);
		protocols(VER_26_1_1);
		protocols(VER_26_2);
		protocols(VER_26_3);
		protocols(VER_26_4, VER_26_4_1);
	}

	private Blocks() {
	}

	private static void share(Block block) {
		int firstId = globalStateCount;
		int nextId = firstId + block.states().size();
		BlockState[] states = globalStates;
		if (nextId > states.length) {
			states = Arrays.copyOf(states, Math.max(nextId, states.length * 2));
		}
		block.registerStates(states, firstId);
		// Publish the count last. Readers can use any later array because IDs are append-only.
		globalStates = states;
		globalStateCount = nextId;
		DEFINITIONS.computeIfAbsent(block.material(), material -> new ArrayList<>()).add(block);
	}

	private static void protocols(int first, int... compatible) {
		Supplier<BlockRegistry> registry = Suppliers.memoize(() -> new BlockRegistry(first));
		REGISTRIES.put(first, registry);
		for (int protocol : compatible) {
			REGISTRIES.put(protocol, registry);
		}
	}

	public static Set<Integer> supportedProtocolVersions() {
		return SUPPORTED_PROTOCOLS;
	}

	static synchronized Block resolve(Material material, int protocol) {
		List<Block> candidates = DEFINITIONS.get(material);
		if (candidates != null) {
			// Compare declarations before allocating the Cartesian product of states.
			StateDefinition definition = new StateDefinition(protocol);
			candidates.get(0).createBlockStateDefinition(definition);
			for (Block candidate : candidates) {
				if (definition.matches(candidate)) {
					return candidate;
				}
			}
		}

		Block block = BlockFamilies.create(material, new StateDefinition(protocol));
		share(block);
		return block;
	}

	public static BlockRegistry forProtocol(int protocolVersion) {
		Supplier<BlockRegistry> registry = REGISTRIES.get(protocolVersion);
		if (registry == null) {
			throw new IllegalArgumentException("Unsupported block protocol " + protocolVersion);
		}
		return registry.get();
	}

	public static int globalStateCount() {
		return globalStateCount;
	}

	public static BlockState stateByGlobalId(int globalId) {
		if (globalId < 0 || globalId >= globalStateCount) {
			throw new IllegalArgumentException("Unknown global state ID " + globalId);
		}
		return globalStates[globalId];
	}

	public static @Nullable Block get(@Nullable String name) {
		return get(Material.getMaterial(name));
	}

	public static @Nullable Block get(@Nullable Material material) {
		return material == null ? null : forProtocol(LATEST_PROTOCOL).get(material);
	}

	/** @deprecated Use {@link #get(Material)} with the client material. */
	@Deprecated
	public static @Nullable Block get(@Nullable org.bukkit.Material material) {
		return material == null ? null : get(material.name());
	}
}

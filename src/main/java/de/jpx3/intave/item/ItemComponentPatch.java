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

package de.jpx3.intave.item;

import de.jpx3.intave.share.MinecraftKey;

import java.util.*;

/**
 * Explicit component changes carried on the wire, without inventing item defaults.
 */
public final class ItemComponentPatch {
	public static final ItemComponentPatch EMPTY = new ItemComponentPatch(Collections.emptyMap(), Collections.emptySet());
	private final Map<MinecraftKey, ItemComponentValue> added;
	private final Set<MinecraftKey> removed;

	public ItemComponentPatch(Map<MinecraftKey, ItemComponentValue> added, Set<MinecraftKey> removed) {
		Map<MinecraftKey, ItemComponentValue> copy = new LinkedHashMap<>();
		added.forEach((key, value) -> copy.put(Objects.requireNonNull(key), Objects.requireNonNull(value)));
		Set<MinecraftKey> removals = new LinkedHashSet<>(removed);
		removals.forEach(key -> {
			Objects.requireNonNull(key);
			if (copy.containsKey(key)) throw new IllegalArgumentException("Component is both added and removed: " + key);
		});
		this.added = Collections.unmodifiableMap(copy);
		this.removed = Collections.unmodifiableSet(removals);
	}

	public Map<MinecraftKey, ItemComponentValue> added() {
		return added;
	}

	public Set<MinecraftKey> removed() {
		return removed;
	}

	@Override public boolean equals(Object other) {
		if (this == other) return true;
		if (!(other instanceof ItemComponentPatch)) return false;
		ItemComponentPatch patch = (ItemComponentPatch) other;
		return added.equals(patch.added) && removed.equals(patch.removed);
	}

	@Override public int hashCode() {
		return 31 * added.hashCode() + removed.hashCode();
	}

	public ItemComponentValue get(MinecraftKey key) {
		return added.get(key);
	}

	/** Either patch may omit a component that the other explicitly sets to its vanilla default. */
	boolean mayMatch(ItemComponentPatch other) {
		return acceptsAdditions(other) && other.acceptsAdditions(this);
	}

	private boolean acceptsAdditions(ItemComponentPatch other) {
		for (Map.Entry<MinecraftKey, ItemComponentValue> entry : other.added.entrySet()) {
			MinecraftKey key = entry.getKey();
			if (removed.contains(key)) return false;
			ItemComponentValue value = added.get(key);
			if (value == null) {
				if (!couldBeDefault(key, entry.getValue())) return false;
			} else if (!value.equals(entry.getValue())) {
				return false;
			}
		}
		return true;
	}

	private static boolean couldBeDefault(MinecraftKey key, ItemComponentValue value) {
		if (!"minecraft".equals(key.namespace())) return true;
		switch (key.path()) {
			case "damage": return value.number().intValue() == 0;
			case "custom_name":
			case "custom_data": return false;
			default: return true;
		}
	}

	public ItemComponentPatch with(MinecraftKey key, ItemComponentValue value) {
		Map<MinecraftKey, ItemComponentValue> additions = new LinkedHashMap<>(added);
		Set<MinecraftKey> removals = new LinkedHashSet<>(removed);
		additions.put(key, value);
		removals.remove(key);
		return new ItemComponentPatch(additions, removals);
	}

	public ItemComponentPatch without(MinecraftKey key) {
		Map<MinecraftKey, ItemComponentValue> additions = new LinkedHashMap<>(added);
		Set<MinecraftKey> removals = new LinkedHashSet<>(removed);
		additions.remove(key);
		removals.add(key);
		return new ItemComponentPatch(additions, removals);
	}
}

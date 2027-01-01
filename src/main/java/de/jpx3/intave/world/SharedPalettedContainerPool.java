/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.world;

import com.google.common.collect.MapMaker;
import de.jpx3.intave.block.BlockRegistry;

import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;

final class SharedPalettedContainerPool implements PalettedContainerPool {
	private final Map<BlockRegistry, Bucket[]> bucketsByRegistry = new MapMaker().weakKeys().makeMap();

	@Override
	public PalettedContainer intern(BlockRegistry registry, PalettedContainer container) {
		Bucket[] buckets = bucketsByRegistry.computeIfAbsent(registry, key -> {
			Bucket[] created = new Bucket[16];
			Arrays.setAll(created, index -> new Bucket());
			return created;
		});
		int hash = container.hashCode();
		return buckets[(hash ^ (hash >>> 16)) & (buckets.length - 1)].intern(container);
	}

	private static final class Bucket {
		private final WeakHashMap<PalettedContainer, WeakReference<PalettedContainer>> containers = new WeakHashMap<>();

		synchronized PalettedContainer intern(PalettedContainer container) {
			Reference<PalettedContainer> reference = containers.get(container);
			PalettedContainer existing = reference == null ? null : reference.get();
			if (existing != null) {
				return existing;
			}
			containers.put(container, new WeakReference<>(container));
			return container;
		}
	}
}

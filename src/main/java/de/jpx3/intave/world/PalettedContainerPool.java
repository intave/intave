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

package de.jpx3.intave.world;

import com.google.common.collect.Interner;
import com.google.common.collect.Interners;
import com.google.common.collect.MapMaker;
import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.share.PalettedContainer;

import java.util.concurrent.ConcurrentMap;

@FunctionalInterface
public interface PalettedContainerPool {
	PalettedContainerPool SHARED = create();
	PalettedContainerPool UNSHARED = (registry, container) -> container;

	PalettedContainer intern(BlockRegistry registry, PalettedContainer container);

	static PalettedContainerPool create() {
		ConcurrentMap<BlockRegistry, Interner<PalettedContainer>> pools = new MapMaker().weakKeys().makeMap();
		return (registry, container) -> pools.computeIfAbsent(registry, key -> Interners.newWeakInterner()).intern(container);
	}
}

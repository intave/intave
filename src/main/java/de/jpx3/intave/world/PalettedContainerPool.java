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

import de.jpx3.intave.block.BlockRegistry;

public interface PalettedContainerPool {
	PalettedContainerPool SHARED = create();
	PalettedContainerPool UNSHARED = new UnsharedPalettedContainerPool();

	static PalettedContainerPool create() {
		return new SharedPalettedContainerPool();
	}

	PalettedContainer intern(BlockRegistry registry, PalettedContainer container);
}

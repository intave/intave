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

import de.jpx3.intave.block.type.Material;

public final class EyeblossomBlock extends FlowerBlock {
	static boolean appliesTo(Material material) {
		return material == Material.OPEN_EYEBLOSSOM || material == Material.CLOSED_EYEBLOSSOM;
	}

	EyeblossomBlock(Material material, StateDefinition definition) {
		super(material, definition);
	}
}

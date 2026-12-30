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

package de.jpx3.intave.block.view;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MockFullBlockStaticPlaneTest {

	@Test
	void filledLayersRespectBoundsAndCoexistWithIndividualBlocks() {
		var blocks = MockFullBlockStaticPlane.createWithHorizontalPlaneAt(-256);
		blocks.setStone(1, 0, 3);
		blocks.horizontalFill(255);
		assertTrue(blocks.isStone(-256, -256, 255));
		assertTrue(blocks.isStone(255, 255, -256));
		assertTrue(blocks.isStone(1, 0, 3));
		assertFalse(blocks.isStone(1, 0, 4));
		assertFalse(blocks.isStone(256, 255, 0));
		assertFalse(blocks.isStone(0, -256, -257));
		assertThrows(IllegalArgumentException.class, () -> blocks.horizontalFill(-257));
		assertThrows(IllegalArgumentException.class, () -> blocks.horizontalFill(256));
	}

	@Test
	public void testHorizontalFill() {
		MockFullBlockStaticPlane mockFullBlockStaticPlane = new MockFullBlockStaticPlane();
		mockFullBlockStaticPlane.horizontalFill(4);

		for (int x = -16; x < 16; x++) {
			for (int z = -16; z < 16; z++) {
				assertTrue(mockFullBlockStaticPlane.isStone(x, 4, z), "Expected stone at (" + x + ", 4, " + z + ")");
				for (int y = -256; y < 256; y++) {
					if (y != 4) {
						assertFalse(mockFullBlockStaticPlane.isStone(x, y, z), "Expected no stone at (" + x + ", " + y + ", " + z + ")");
					}
				}
			}
		}
	}
}

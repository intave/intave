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

import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.WallSide;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static de.jpx3.intave.block.shape.BlockShapes.*;
import static de.jpx3.intave.share.Direction.*;

/** Precomputes the horizontal connections once per geometry, independent of material and waterlogging. */
final class HorizontalShapes {
	interface ShapeFactory {
		BlockShape create(boolean north, boolean east, boolean south, boolean west);
	}

	private final int variants;
	private final BlockShape[] shapes;

	static HorizontalShapes legacyOutlines(int inset) {
		return new HorizontalShapes((north, east, south, west) -> box(
			west ? 0 : inset, 0, north ? 0 : inset, east ? 16 : 16 - inset, 16, south ? 16 : 16 - inset
		));
	}

	HorizontalShapes(ShapeFactory factory) {
		variants = 2;
		shapes = new BlockShape[16];
		for (int mask = 0; mask < shapes.length; mask++) {
			shapes[mask] = factory.create((mask & 1) != 0, (mask & 2) != 0, (mask & 4) != 0, (mask & 8) != 0);
		}
	}

	HorizontalShapes(BlockShape center, BlockShape... northArms) {
		variants = northArms.length + 1;
		shapes = new BlockShape[variants * variants * variants * variants];
		List<Map<Direction, BlockShape>> arms = new ArrayList<>();
		for (BlockShape arm : northArms) {
			arms.add(rotateHorizontal(arm));
		}
		Direction[] directions = {NORTH, EAST, SOUTH, WEST};
		for (int index = 0; index < shapes.length; index++) {
			List<BlockShape> parts = new ArrayList<>(5);
			if (!center.isEmpty()) {
				parts.add(center);
			}
			int code = index;
			for (Direction direction : directions) {
				int arm = code % variants;
				if (arm != 0) {
					parts.add(arms.get(arm - 1).get(direction));
				}
				code /= variants;
			}
			shapes[index] = optimize(merge(parts));
		}
	}

	BlockShape get(boolean north, boolean east, boolean south, boolean west) {
		return get(north ? 1 : 0, east ? 1 : 0, south ? 1 : 0, west ? 1 : 0);
	}

	BlockShape get(WallSide north, WallSide east, WallSide south, WallSide west) {
		return get(north.ordinal(), east.ordinal(), south.ordinal(), west.ordinal());
	}

	BlockShape get(int north, int east, int south, int west) {
		return shapes[north + variants * (east + variants * (south + variants * west))];
	}
}

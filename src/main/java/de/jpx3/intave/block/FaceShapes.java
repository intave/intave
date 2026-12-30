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
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static de.jpx3.intave.block.shape.BlockShapes.*;
import static de.jpx3.intave.block.state.property.BlockStateProperties.*;

final class FaceShapes {
	static final FaceShapes SHEETS = new FaceShapes(emptyShape(), box(0, 15, 0, 16, 16, 16));
	private final BlockShape[] shapes = new BlockShape[64];

	FaceShapes(BlockShape center, BlockShape up) {
		Map<Direction, BlockShape> arms = rotateAll(up);
		for (int mask = 0; mask < shapes.length; mask++) {
			List<BlockShape> parts = new ArrayList<>(7);
			if (!center.isEmpty()) {
				parts.add(center);
			}
			for (Direction direction : Direction.values()) {
				if ((mask & bit(direction)) != 0) {
					parts.add(arms.get(direction));
				}
			}
			shapes[mask] = optimize(merge(parts));
		}
	}

	BlockShape get(BlockState state) {
		int mask = 0;
		if (Boolean.TRUE.equals(state.property(DOWN))) {
			mask |= bit(Direction.DOWN);
		}
		if (state.property(UP)) {
			mask |= bit(Direction.UP);
		}
		if (state.property(NORTH)) {
			mask |= bit(Direction.NORTH);
		}
		if (state.property(EAST)) {
			mask |= bit(Direction.EAST);
		}
		if (state.property(SOUTH)) {
			mask |= bit(Direction.SOUTH);
		}
		if (state.property(WEST)) {
			mask |= bit(Direction.WEST);
		}
		return shapes[mask];
	}

	BlockShape get(int mask) {
		return shapes[mask];
	}

	BlockShape[] localBounds() {
		BlockShape[] bounds = new BlockShape[shapes.length];
		for (int mask = 0; mask < shapes.length; mask++) {
			BoundingBox box = shapes[mask].outline();
			bounds[mask] = BoundingBox.fromLocalBounds(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
		}
		return bounds;
	}

	static int bit(Direction direction) {
		return 1 << direction.getIndex();
	}
}

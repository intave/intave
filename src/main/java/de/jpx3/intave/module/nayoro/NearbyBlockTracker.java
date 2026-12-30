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

package de.jpx3.intave.module.nayoro;

import ac.intave.samples.share.Block;
import ac.intave.samples.share.BlockUpdate;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.world.WorldHeight;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static de.jpx3.intave.share.ClientMath.floor;

final class NearbyBlockTracker {
	static final double NEARBY_BLOCK_RADIUS = 2.0D;
	static final double LOOK_AHEAD_DECAY = 0.8D;
	static final double MAX_LOOK_AHEAD = 2.0D;
	static final double MIN_LOOK_AHEAD = 0.01D;
	private static final int MAX_RECORDED_BLOCKS = 10_000;

	// Insertion order gives constant-time eviction without scanning the recorded world.
	private final Long2ObjectLinkedOpenHashMap<RecordedBlock> recordedBlocks =
		new Long2ObjectLinkedOpenHashMap<>();
	private double lookAheadDistance;
	private BlockView previousView;
	private WorldHeight.Bounds previousHeight;
	private BlockView.Region previousRegion;
	private boolean evicted;

	public List<BlockUpdate> dirtyNearbyBlocks(
		BlockView blockView,
		BoundingBox playerBoundingBox,
		RawVector3d lookDirection,
		double movementDistance
	) {
		// Accumulate recent travel and let the extra reach fade when movement stops.
		double travelled = Double.isFinite(movementDistance) ? Math.max(0.0D, movementDistance) : 0.0D;
		lookAheadDistance = Math.min(MAX_LOOK_AHEAD, lookAheadDistance * LOOK_AHEAD_DECAY + travelled);
		if (lookAheadDistance < MIN_LOOK_AHEAD) {
			lookAheadDistance = 0.0D;
		}
		double extendX = 0.0D;
		double extendY = 0.0D;
		double extendZ = 0.0D;
		// MovementMetadata provides a cached unit look vector.
		if (lookAheadDistance > 0.0D
			&& Double.isFinite(lookDirection.x())
			&& Double.isFinite(lookDirection.y())
			&& Double.isFinite(lookDirection.z())
		) {
			extendX = lookDirection.x() * lookAheadDistance;
			extendY = lookDirection.y() * lookAheadDistance;
			extendZ = lookDirection.z() * lookAheadDistance;
		}
		int minX = floor(playerBoundingBox.minX - NEARBY_BLOCK_RADIUS + Math.min(0.0D, extendX));
		int minY = floor(playerBoundingBox.minY - NEARBY_BLOCK_RADIUS + Math.min(0.0D, extendY));
		int minZ = floor(playerBoundingBox.minZ - NEARBY_BLOCK_RADIUS + Math.min(0.0D, extendZ));
		int maxX = floor(playerBoundingBox.maxX + NEARBY_BLOCK_RADIUS + Math.max(0.0D, extendX));
		int maxY = floor(playerBoundingBox.maxY + NEARBY_BLOCK_RADIUS + Math.max(0.0D, extendY));
		int maxZ = floor(playerBoundingBox.maxZ + NEARBY_BLOCK_RADIUS + Math.max(0.0D, extendZ));
		WorldHeight.Bounds height = blockView.heightBounds();
		BlockView.Region previous = previousView == blockView && previousHeight == height ? previousRegion : null;
		BlockView.Region next = previous != null && previous.matches(minX, minY, minZ, maxX, maxY, maxZ)
			? previous : new BlockView.Region(minX, minY, minZ, maxX, maxY, maxZ);
		// Publish before scanning so invalidations during this scan are visible on the next one.
		if (!blockView.trackRegion(previous, next)) {
			previous = null;
		} else if (previous == next) {
			return Collections.emptyList();
		}

		previousRegion = null;
		evicted = false;
		List<BlockUpdate> updates = Collections.emptyList();
		for (int x = minX; x <= maxX; x++) {
			for (int y = minY; y <= maxY; y++) {
				for (int z = minZ; z <= maxZ; z++) {
					if (previous != null && !evicted && previous.contains(x, y, z)) {
						z = Math.min(previous.maxZ, maxZ);
						continue;
					}
					updates = sampleBlock(blockView, x, y, z, updates);
				}
			}
		}
		if (!evicted) {
			previousView = blockView;
			previousHeight = height;
			previousRegion = next;
		}
		return updates;
	}

	private List<BlockUpdate> sampleBlock(
		BlockView blockView,
		int x,
		int y,
		int z,
		List<BlockUpdate> updates
	) {
		long positionKey = BlockPosition.toLong(x, y, z);
		BlockState state = blockView.stateAt(x, y, z);
		RecordedBlock previous = recordedBlocks.get(positionKey);
		if (state.isAir()) {
			if (previous != null) {
				recordedBlocks.remove(positionKey);
				return addUpdate(updates, x, y, z, Block.AIR);
			}
			return updates;
		}
		BlockShape collision = blockView.playerCollisionShapeAt(state, x, y, z);
		if (previous != null && previous.state == state && previous.collision.equals(collision)) {
			return updates;
		}

		Block current = SampleTypes.block(state, collision, x, y, z);
		if (previous != null && current.equals(previous.block)) {
			previous.state = state;
			previous.collision = collision;
			return updates;
		}
		if (previous == null && recordedBlocks.size() >= MAX_RECORDED_BLOCKS) {
			recordedBlocks.removeFirst();
			evicted = true;
		}
		recordedBlocks.put(positionKey, new RecordedBlock(state, collision, current));
		return addUpdate(updates, x, y, z, current);
	}

	int recordedBlockCount() {
		return recordedBlocks.size();
	}

	private static List<BlockUpdate> addUpdate(List<BlockUpdate> updates, int x, int y, int z, Block block) {
		if (updates.isEmpty()) {
			updates = new ArrayList<>();
		}
		updates.add(new BlockUpdate(
			new ac.intave.samples.share.BlockPosition(x, y, z), block
		));
		return updates;
	}

	private static final class RecordedBlock {
		private BlockState state;
		private BlockShape collision;
		private final Block block;

		private RecordedBlock(BlockState state, BlockShape collision, Block block) {
			this.state = state;
			this.collision = collision;
			this.block = block;
		}
	}
}

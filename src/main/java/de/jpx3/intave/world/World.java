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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.share.ChunkColumnData;
import de.jpx3.intave.world.section.Section;
import de.jpx3.intave.world.section.SectionView;
import io.netty.channel.EventLoop;

import java.util.List;
import java.util.Set;

@FunctionalInterface
public interface World {
	static Client create() {
		return create(PalettedContainerPool.SHARED);
	}

	static Client create(PalettedContainerPool pool) {
		return new NonSharedWorld(pool);
	}

	static long chunkKey(int x, int z) {
		return (x & 0xFFFFFFFFL) | ((long) z << 32);
	}

	default WorldHeight.Bounds heightBounds() {
		return WorldHeight.Bounds.UNBOUNDED;
	}

	default boolean isChunkLoaded(int chunkX, int chunkZ) {
		return true;
	}

	default ClientChunkState chunkLoadState(int chunkX, int chunkZ) {
		return isChunkLoaded(chunkX, chunkZ) ? ClientChunkState.LOADED : ClientChunkState.UNLOADED;
	}

	@Nullable Section sectionAt(int sectionX, int sectionY, int sectionZ);

	/** Includes predictions. Borrow only until the next terrain update. */
	default SectionView sectionViewAt(int sectionX, int sectionY, int sectionZ) {
		return (x, y, z) -> stateAt((sectionX << 4) + x, (sectionY << 4) + y, (sectionZ << 4) + z);
	}

	default BlockState stateAt(int x, int y, int z) {
		BlockState state = knownStateAt(x, y, z);
		return state == null ? Blocks.AIR.defaultBlockState() : state;
	}

	default BlockState stateAt(BlockPosition position) {
		return stateAt(position.getX(), position.getY(), position.getZ());
	}

	/** Null when the client has no terrain at these coordinates. */
	default @Nullable BlockState knownStateAt(int x, int y, int z) {
		Section section = sectionAt(x >> 4, y >> 4, z >> 4);
		return section == null ? null : section.stateAt(x & 15, y & 15, z & 15);
	}

	default @Nullable BlockState knownStateAt(BlockPosition position) {
		return knownStateAt(position.getX(), position.getY(), position.getZ());
	}

	default Fluid fluidAt(int x, int y, int z) {
		return stateAt(x, y, z).fluid();
	}

	default Fluid fluidAt(BlockPosition position) {
		return fluidAt(position.getX(), position.getY(), position.getZ());
	}

	default boolean hasPredictionAt(int x, int y, int z, boolean sequencedOnly) {
		return false;
	}

	default boolean hasSequencedPrediction(int x, int y, int z) {
		return hasPredictionAt(x, y, z, true);
	}

	default boolean hasPrediction(int x, int y, int z) {
		return hasPredictionAt(x, y, z, false);
	}

	/** Player terrain is owned by its event loop. Standalone replay and test worlds run inline. */
	interface Client extends World {
		/** Bind before publishing a live user. */
		void bindToEventLoop(EventLoop eventLoop);

		void runOnEventLoop(Runnable task);

		default void runOnEventLoopIfEpochMatches(long expectedEpoch, Runnable task) {
			runOnEventLoop(() -> {
				if (epoch() == expectedEpoch) {
					task.run();
				}
			});
		}

		long epoch();

		long terrainRevision();

		void enterDimension(String dimension, WorldHeight.Bounds height, boolean join);

		void resetWorldState();

		@Nullable WorldHeight.Bounds knownDimensionBounds();

		void updateViewCenter(int chunkX, int chunkZ);

		void updateViewDistance(int distance);

		Set<Long> loadedChunkKeys();

		ChunkStorageSnapshot chunkStorageSnapshot();

		void unloadChunk(int chunkX, int chunkZ);

		/** Run the returned confirmation when the client acknowledges the chunk data. */
		Runnable stageChunkUpdate(int chunkX, int chunkZ, BlockRegistry registry, ChunkColumnData data, boolean full);

		Changes stageBlockUpdates(List<BlockUpdate> updates);

		/** Returns -1 for unknown terrain or pending updates. Never includes predictions. */
		int confirmedBlockStateIdAt(int x, int y, int z);

		default boolean predictBlockState(BlockPosition position, BlockState state, int sequence) {
			return predictBlockState(position.getX(), position.getY(), position.getZ(), state, sequence);
		}

		boolean predictBlockState(int x, int y, int z, BlockState state, int sequence);

		boolean discardPredictionAt(int x, int y, int z);

		int pendingPredictionCount();

		void acknowledgeBlockPredictions(long sentEpoch, int sequence);
	}

	@FunctionalInterface
	interface Changes extends Runnable {
		boolean applyAndReportNearbyUpdates(@Nullable BlockPosition viewer);

		@Override
		default void run() {
			applyAndReportNearbyUpdates(null);
		}
	}
}

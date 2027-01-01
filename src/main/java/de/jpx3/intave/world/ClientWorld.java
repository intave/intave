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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.world.section.PalettedSection;
import de.jpx3.intave.world.section.Section;
import de.jpx3.intave.world.section.SectionView;
import io.netty.channel.EventLoop;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

final class ClientWorld implements World.Client {
	private final PalettedContainerPool containerPool;
	private Long2ObjectOpenHashMap<ClientChunkColumn> columns = new Long2ObjectOpenHashMap<>();
	// A scan at a chunk corner touches four columns. Cache their identities, never their block states.
	private final ClientChunkColumn[] recentColumns = new ClientChunkColumn[4];
	private int centerX, centerZ;
	private int radius;
	private final Set<SectionPredictions> predictedSections = new HashSet<>();
	private SectionPredictions sparePredictions;
	private WorldBounds bounds = DimensionTypes.LEGACY;
	private String dimension;
	private volatile long epoch;
	private volatile long revision;
	private EventLoop owner;

	ClientWorld(PalettedContainerPool containerPool) {
		this.containerPool = Objects.requireNonNull(containerPool);
	}

	@Override
	public void bindToEventLoop(EventLoop eventLoop) {
		if (owner != null) {
			throw new IllegalStateException("World already has an event loop");
		}
		owner = Objects.requireNonNull(eventLoop);
	}

	@Override
	public void runOnEventLoop(Runnable task) {
		if (owner == null || owner.inEventLoop()) {
			task.run();
		} else {
			owner.execute(task);
		}
	}

	private void requireEventLoopThread() {
		if (owner != null && !owner.inEventLoop()) {
			throw new IllegalStateException("Access player terrain through its event loop");
		}
	}

	@Override
	public void enterDimension(String dimension, WorldBounds height, boolean join) {
		requireEventLoopThread();
		if (join || !dimension.equals(this.dimension) || bounds.minimum != height.minimum
			|| bounds.maximumExclusive != height.maximumExclusive) {
			int nextRadius = join ? 0 : radius;
			resetWorldState();
			radius = nextRadius;
		}
		this.dimension = dimension;
		this.bounds = height;
	}

	@Override
	public void resetWorldState() {
		requireEventLoopThread();
		columns.clear();
		Arrays.fill(recentColumns, null);
		centerX = 0;
		centerZ = 0;
		radius = 0;
		predictedSections.clear();
		sparePredictions = null;
		bounds = DimensionTypes.LEGACY;
		dimension = null;
		epoch++;
		revision++;
	}

	@Override
	public long epoch() {
		return epoch;
	}

	@Override
	public long terrainRevision() {
		return revision;
	}

	@Override
	public @Nullable WorldBounds knownDimensionBounds() {
		requireEventLoopThread();
		return dimension == null ? null : bounds;
	}

	@Override
	public WorldBounds heightBounds() {
		requireEventLoopThread();
		return bounds;
	}

	@Override
	public void updateViewCenter(int x, int z) {
		requireEventLoopThread();
		if (x != centerX || z != centerZ) {
			centerX = x;
			centerZ = z;
			Arrays.fill(recentColumns, null);
			revision++;
		}
	}

	@Override
	public void updateViewDistance(int distance) {
		requireEventLoopThread();
		int nextRadius = (int) Math.min(Integer.MAX_VALUE / 2, Math.max(2, distance) + 3L);
		if (radius == nextRadius) {
			return;
		}
		radius = nextRadius;
		Long2ObjectOpenHashMap<ClientChunkColumn> resized = new Long2ObjectOpenHashMap<>();
		for (ClientChunkColumn column : columns.values()) {
			if (isChunkInView(column.x, column.z)) {
				resized.put(columnSlotKey(column.x, column.z), column);
			} else {
				discardColumnPredictions(column);
			}
		}
		columns = resized;
		Arrays.fill(recentColumns, null);
		revision++;
	}

	/** Before 1.14 the client stores columns by coordinate until an explicit unload. */
	private boolean isChunkInView(int x, int z) {
		return radius == 0 || Math.abs((long) x - centerX) <= radius && Math.abs((long) z - centerZ) <= radius;
	}

	/** Moving the view only hides a column. Reusing its slot or resizing the view can actually evict it. */
	private long columnSlotKey(int x, int z) {
		if (radius == 0) {
			return World.chunkKey(x, z);
		}
		int diameter = 2 * radius + 1;
		return World.chunkKey(Math.floorMod(x, diameter), Math.floorMod(z, diameter));
	}

	private @Nullable ClientChunkColumn visibleColumnAt(int x, int z) {
		int index = (x & 1) | ((z & 1) << 1);
		ClientChunkColumn column = recentColumns[index];
		if (column != null && column.x == x && column.z == z) {
			return column;
		}
		return findAndCacheVisibleColumn(x, z, index);
	}

	private @Nullable ClientChunkColumn findAndCacheVisibleColumn(int x, int z, int index) {
		if (!isChunkInView(x, z)) {
			return null;
		}
		ClientChunkColumn column = columns.get(columnSlotKey(x, z));
		if (column == null || column.x != x || column.z != z) {
			return null;
		}
		recentColumns[index] = column;
		return column;
	}

	@Override
	public boolean isChunkLoaded(int x, int z) {
		return chunkLoadState(x, z) == ClientChunkState.LOADED;
	}

	@Override
	public ClientChunkState chunkLoadState(int x, int z) {
		requireEventLoopThread();
		ClientChunkColumn column = visibleColumnAt(x, z);
		if (column == null) {
			return ClientChunkState.UNLOADED;
		}
		return column.loaded ? ClientChunkState.LOADED : ClientChunkState.PENDING;
	}

	@Override
	public Set<Long> loadedChunkKeys() {
		requireEventLoopThread();
		Set<Long> chunks = new HashSet<>();
		for (ClientChunkColumn column : columns.values()) {
			if (column.loaded && isChunkInView(column.x, column.z)) {
				chunks.add(World.chunkKey(column.x, column.z));
			}
		}
		return chunks;
	}

	@Override
	public ChunkStorageSnapshot chunkStorageSnapshot() {
		requireEventLoopThread();
		return new ChunkStorageSnapshot(columns.values());
	}

	@Override
	public void unloadChunk(int x, int z) {
		requireEventLoopThread();
		ClientChunkColumn previous = visibleColumnAt(x, z);
		if (previous != null) {
			columns.remove(columnSlotKey(x, z));
			Arrays.fill(recentColumns, null);
			discardColumnPredictions(previous);
			revision++;
		}
	}

	/** Each full column has its own identity so an old acknowledgement cannot restore discarded data. */
	@Override
	public Runnable stageChunkUpdate(int x, int z, BlockRegistry registry, ChunkColumn data, boolean full) {
		requireEventLoopThread();
		if (!isChunkInView(x, z)) {
			return () -> {};
		}
		ClientChunkColumn column = full ? new ClientChunkColumn(x, z, bounds.sectionCount(), registry) : visibleColumnAt(x, z);
		if (column == null) {
			return () -> {};
		}
		PalettedSection[] sections = full ? column.sections : new PalettedSection[column.sections.length];
		for (ChunkSection section : data.sections()) {
			int index = section.relativeSectionY();
			if (index >= 0 && index < sections.length) {
				sections[index] = new PalettedSection(registry, containerPool.intern(registry, section.blockStates()));
			}
		}
		if (full) {
			discardColumnPredictions(columns.put(columnSlotKey(x, z), column));
			Arrays.fill(recentColumns, null);
			revision++;
		}
		column.pending++;
		return new Runnable() {
			private boolean confirmed;

			@Override
			public void run() {
				requireEventLoopThread();
				if (confirmed || columns.get(columnSlotKey(x, z)) != column) {
					return;
				}
				confirmed = true;
				if (!full) {
					for (int index = 0; index < sections.length; index++) {
						if (sections[index] != null) {
							column.sections[index] = sections[index];
							discardSectionPredictions(column, index);
						}
					}
				}
				column.loaded = true;
				column.pending--;
				revision++;
			}
		};
	}

	@Override
	public Section sectionAt(int x, int y, int z) {
		requireEventLoopThread();
		ClientChunkColumn column = visibleColumnAt(x, z);
		int index = y - (bounds.minimum >> 4);
		return column != null && column.canReadSection(index) ? column.sections[index] : null;
	}

	@Override
	public SectionView sectionViewAt(int x, int y, int z) {
		requireEventLoopThread();
		ClientChunkColumn column = visibleColumnAt(x, z);
		int index = y - (bounds.minimum >> 4);
		if (column == null || !column.canReadSection(index)) {
			return SectionView.AIR;
		}
		SectionView view = column.sectionViewAt(index);
		int baseY = y << 4;
		if (view == SectionView.AIR || (baseY >= bounds.minimum && baseY + 15 < bounds.maximumExclusive)) {
			return view;
		}
		return (dx, dy, dz) -> bounds.contains(baseY + dy) ? view.stateAt(dx, dy, dz) : Blocks.AIR.defaultBlockState();
	}

	@Override
	public @Nullable BlockState knownStateAt(int x, int y, int z) {
		requireEventLoopThread();
		ClientChunkColumn column = visibleColumnAt(x >> 4, z >> 4);
		if (column == null || !column.loaded || !bounds.contains(y)) {
			return null;
		}
		return column.sectionViewAt(sectionIndexForBlockY(y)).stateAt(x & 15, y & 15, z & 15);
	}

	@Override
	public int confirmedBlockStateIdAt(int x, int y, int z) {
		requireEventLoopThread();
		ClientChunkColumn column = visibleColumnAt(x >> 4, z >> 4);
		if (column == null || !column.loaded || column.pending != 0 || !bounds.contains(y)) {
			return -1;
		}
		PalettedSection section = column.sections[sectionIndexForBlockY(y)];
		return section == null ? 0 : section.wireIdAt(x & 15, y & 15, z & 15);
	}

	@Override
	public World.Changes stageBlockUpdates(List<BlockUpdate> updates) {
		requireEventLoopThread();
		return new StagedBlockUpdates(updates);
	}

	private boolean applyBlockUpdate(ClientChunkColumn column, BlockUpdate update) {
		BlockPosition position = update.position();
		int sectionIndex = sectionIndexForBlockY(position.getY());
		PalettedSection section = column.getOrCreateWritableSection(sectionIndex);
		boolean changed = section.setWireIdAt(
			position.getX() & 15, position.getY() & 15, position.getZ() & 15, update.stateId()
		);
		// Even a repeated wire ID can end an unsequenced prediction.
		SectionPredictions predictions = column.sectionPredictionsAt(sectionIndex);
		if (predictions != null && predictions.discardUnsequencedPredictionAt(position)) {
			releaseIfEmpty(predictions);
			return true;
		}
		return changed;
	}

	private final class StagedBlockUpdates implements World.Changes {
		private final BlockUpdate[] updates;
		private final ClientChunkColumn[] targets;

		private StagedBlockUpdates(List<BlockUpdate> changes) {
			updates = changes.toArray(new BlockUpdate[changes.size()]);
			targets = new ClientChunkColumn[updates.length];
			for (int i = 0; i < updates.length; i++) {
				BlockPosition position = updates[i].position();
				if (!bounds.contains(position.getY())) {
					continue;
				}
				ClientChunkColumn column = visibleColumnAt(position.getX() >> 4, position.getZ() >> 4);
				if (column != null) {
					targets[i] = column;
					column.pending++;
				}
			}
		}

		/** A discarded column must not trigger movement allowances in its replacement. */
		@Override
		public boolean applyAndReportNearbyUpdates(@Nullable BlockPosition viewer) {
			requireEventLoopThread();
			boolean nearby = false;
			boolean changed = false;
			for (int i = 0; i < updates.length; i++) {
				ClientChunkColumn column = targets[i];
				if (column == null) {
					continue;
				}
				targets[i] = null;
				column.pending--;
				if (column.loaded && columns.get(columnSlotKey(column.x, column.z)) == column) {
					changed |= applyBlockUpdate(column, updates[i]);
					nearby |= viewer != null && viewer.squareDistanceTo(updates[i].position()) < 4.0D;
				}
			}
			if (changed) {
				revision++;
			}
			return nearby;
		}
	}

	private int sectionIndexForBlockY(int blockY) {
		return (blockY >> 4) - (bounds.minimum >> 4);
	}

	@Override
	public boolean predictBlockState(int x, int y, int z, BlockState state, int sequence) {
		requireEventLoopThread();
		ClientChunkColumn column = visibleColumnAt(x >> 4, z >> 4);
		if (column == null || !column.loaded || !bounds.contains(y)) {
			return false;
		}
		int sectionIndex = sectionIndexForBlockY(y);
		SectionPredictions predictions = column.sectionPredictionsAt(sectionIndex);
		if (predictions == null) {
			predictions = sparePredictions == null ? new SectionPredictions() : sparePredictions;
			sparePredictions = null;
			predictions.attachTo(column, sectionIndex);
			predictedSections.add(predictions);
		}
		predictions.predictBlockState(x, y, z, state, sequence);
		revision++;
		return true;
	}

	@Override
	public boolean hasPredictionAt(int x, int y, int z, boolean sequencedOnly) {
		requireEventLoopThread();
		ClientChunkColumn column = visibleColumnAt(x >> 4, z >> 4);
		if (column == null || !bounds.contains(y)) {
			return false;
		}
		SectionPredictions predictions = column.sectionPredictionsAt(sectionIndexForBlockY(y));
		return predictions != null && predictions.hasPredictionAt(x, y, z, sequencedOnly);
	}

	@Override
	public boolean discardPredictionAt(int x, int y, int z) {
		requireEventLoopThread();
		ClientChunkColumn column = visibleColumnAt(x >> 4, z >> 4);
		if (column == null || !bounds.contains(y)) {
			return false;
		}
		SectionPredictions predictions = column.sectionPredictionsAt(sectionIndexForBlockY(y));
		if (predictions == null || !predictions.discardPredictionAt(x, y, z)) {
			return false;
		}
		releaseIfEmpty(predictions);
		revision++;
		return true;
	}

	private void releaseIfEmpty(SectionPredictions predictions) {
		if (predictions.isEmpty()) {
			predictedSections.remove(predictions);
			recycleEmptySectionPredictions(predictions);
		}
	}

	private void discardColumnPredictions(@Nullable ClientChunkColumn column) {
		if (column == null || !column.hasPredictionStorage()) {
			return;
		}
		for (int index = 0; index < column.sections.length; index++) {
			discardSectionPredictions(column, index);
		}
	}

	private void discardSectionPredictions(ClientChunkColumn column, int index) {
		SectionPredictions predictions = column.sectionPredictionsAt(index);
		if (predictions != null) {
			predictedSections.remove(predictions);
			predictions.detach();
		}
	}

	// Most predictions are acknowledged before the next placement. Keep one small empty map per world.
	private void recycleEmptySectionPredictions(SectionPredictions predictions) {
		predictions.detach();
		if (sparePredictions == null && predictions.trimForReuse()) {
			sparePredictions = predictions;
		}
	}

	@Override
	public int pendingPredictionCount() {
		requireEventLoopThread();
		int count = 0;
		for (SectionPredictions predictions : predictedSections) {
			count += predictions.size();
		}
		return count;
	}

	@Override
	public void acknowledgeBlockPredictions(long sentEpoch, int sequence) {
		requireEventLoopThread();
		if (sentEpoch != epoch) {
			return;
		}
		Iterator<SectionPredictions> iterator = predictedSections.iterator();
		while (iterator.hasNext()) {
			SectionPredictions predictions = iterator.next();
			if (predictions.acknowledgeThrough(sequence)) {
				revision++;
			}
			if (predictions.isEmpty()) {
				iterator.remove();
				recycleEmptySectionPredictions(predictions);
			}
		}
	}
}

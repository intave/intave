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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.shape.ShapeCacheBehavior;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.module.test.record.BlockStateKey;
import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.share.BlockPosition;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public final class PlaybackBlockView implements BlockView {
	private final MovementRecording recording;
	private final Map<BlockPosition, BlockStateKey> terrain;
	private final Map<BlockPosition, BlockStateKey> blocks = new HashMap<>();

	public PlaybackBlockView(MovementRecording recording) {
		this(recording, Map.of());
	}

	/** A replay reset restores the starting terrain. */
	public PlaybackBlockView(MovementRecording recording, Map<BlockPosition, BlockStateKey> terrain) {
		this.recording = recording;
		this.terrain = Map.copyOf(terrain);
		blocks.putAll(this.terrain);
	}

	public void updateBlocks(
		Map<BlockPosition, BlockStateKey> dirtyBlocks
	) {
		blocks.putAll(dirtyBlocks);
	}

	@Override
	public BlockState stateAt(int x, int y, int z) {
		BlockState state = knownStateAt(x, y, z);
		return state == null ? Blocks.AIR.defaultBlockState() : state;
	}

	@Override
	public @Nullable BlockState knownStateAt(int x, int y, int z) {
		BlockStateKey key = blocks.get(BlockPosition.of(x, y, z));
		return key == null ? null : recording.blockState(key);
	}

	@Override
	public Fluid fluidAt(int x, int y, int z) {
		BlockStateKey store = storeAt(x, y, z);
		Fluid fluid = recording.fluids().getOrDefault(store.type(), Collections.emptyMap()).get(store.stateIndex());
		return fluid == null ? recording.blockState(store).fluid() : fluid;
	}

	@NotNull
	@Override
	public BlockShape collisionShapeAt(int posX, int posY, int posZ) {
		BlockStateKey store = storeAt(posX, posY, posZ);
		if (store.type() == Material.AIR) {
			return BlockShapes.emptyShape();
		}
		BlockShape shape = recording.collisionShapes()
			.getOrDefault(store.type(), Collections.emptyMap())
			.getOrDefault(store.stateIndex(), BlockShapes.emptyShape());
		return shape.toWorldSpace(posX, posY, posZ);
	}

	@Override
	public BlockShape collisionShapeAt(SimulationEnvironment environment, BlockState state, int x, int y, int z) {
		// A recording stores one shape per state, which cannot describe neighbors or live movement.
		if (state.block().shapeCacheBehavior(recording.clientProtocolVersion()) != ShapeCacheBehavior.STATE) {
			BlockPosition position = new BlockPosition(x, y, z);
			return state.collisionShape(environment.user(), this, position, environment).toWorldSpace(position);
		}
		return collisionShapeAt(x, y, z);
	}

	public void invalidateAll() {
		blocks.clear();
		blocks.putAll(terrain);
	}

	private BlockStateKey storeAt(int posX, int posY, int posZ) {
		return blocks.getOrDefault(
			BlockPosition.of(posX, posY, posZ),
			BlockStateKey.air()
		);
	}
}

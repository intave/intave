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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.List;
import java.util.Objects;

import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;

/**
 * Behavior shared by all states of a block. Shapes use block-local coordinates.
 * The user selects the client protocol even when a simulation supplies predicted movement.
 * Motion hooks return null to leave the simulator's default response in effect.
 */
public abstract class Block {
	private final Material material;
	private final BlockProperties properties;
	private final List<BlockState> states;
	private final BlockState defaultState;
	private int firstGlobalId = -1;

	protected Block(Material material) {
		this(material, new StateDefinition());
	}

	Block(Material material, StateDefinition definition) {
		this(material, BlockProperties.DEFAULT, definition);
	}

	protected Block(Material material, BlockProperties properties) {
		this(material, properties, new StateDefinition());
	}

	protected Block(Material material, BlockProperties properties, int protocolVersion) {
		this(material, properties, new StateDefinition(protocolVersion));
	}

	Block(Material material, BlockProperties properties, StateDefinition builder) {
		this.material = Objects.requireNonNull(material, "material");
		this.properties = Objects.requireNonNull(properties, "properties");

		createBlockStateDefinition(builder);
		this.states = builder.build(this);
		this.defaultState = states.get(builder.defaultStateIndex());
	}

	final void registerStates(BlockState[] globalStates, int firstId) {
		if (firstGlobalId != -1) {
			throw new IllegalStateException("Already registered " + material);
		}
		firstGlobalId = firstId;
		for (int index = 0; index < states.size(); index++) {
			globalStates[firstId + index] = states.get(index);
		}
	}

	public final int firstGlobalId() {
		if (firstGlobalId < 0) {
			throw new IllegalStateException("Unregistered block " + material);
		}
		return firstGlobalId;
	}

	public Material stateMaterial(BlockState state) {
		return material;
	}

	/** Called during construction, before subclass fields are initialized. */
	protected void createBlockStateDefinition(StateDefinition builder) {
	}

	/** Decodes the four metadata bits after the legacy block ID has selected the material. */
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState();
	}

	public final Material material() {
		return material;
	}

	/** Blocks with identical states can still have different physical properties across client versions. */
	public BlockProperties properties(int protocolVersion) {
		return properties;
	}

	public BlockState defaultBlockState() {
		return defaultState;
	}

	public final List<BlockState> states() {
		return states;
	}

	public boolean isIdenticalTo(Block other) {
		return other != null && material == other.material;
	}

	public Fluid fluidStateOf(BlockState state) {
		return Boolean.TRUE.equals(state.property(WATERLOGGED)) ? Fluids.WATER_SOURCE : Fluid.dry();
	}

	public RawVector3d getOffset(User user, BlockPosition position) {
		return properties(user.protocolVersion()).offsetAt(position);
	}

	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return BlockShapes.originCube();
	}

	public BlockShape outlineShape(
		User user, BlockState state, World world, BlockPosition position, SimulationEnvironment environment
	) {
		return outlineShape(user, state, world, position);
	}

	public BlockShape interactionShape(User user, BlockState state, World world, BlockPosition position) {
		return BlockShapes.emptyShape();
	}

	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return properties(user.protocolVersion()).hasCollision() ? outlineShape(user, state, world, position) : BlockShapes.emptyShape();
	}

	public BlockShape collisionShape(
		User user, BlockState state, World world, BlockPosition position, SimulationEnvironment environment
	) {
		return collisionShape(user, state, world, position);
	}

	public BlockShape entityInsideCollisionShape(
		BlockState state, World world, BlockPosition position, SimulationEnvironment environment
	) {
		return BlockShapes.originCube();
	}

	public @Nullable Motion entityInside(
		BlockState state, World world, BlockPosition position,
		SimulationEnvironment environment, Position from, Motion motion, boolean insideBlockOrTooFast
	) {
		return null;
	}

	public @Nullable Motion stepOn(BlockState state, BlockPosition position, SimulationEnvironment environment, Motion motion) {
		return null;
	}

	public @Nullable Motion landed(BlockState state, BlockPosition position, SimulationEnvironment environment, Motion motion) {
		return null;
	}

	public void fallenUpon(BlockState state, BlockPosition position, SimulationEnvironment environment) {
	}
}

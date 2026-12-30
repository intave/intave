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
import de.jpx3.intave.block.shape.ShapeCacheBehavior;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.*;
import static de.jpx3.intave.block.state.property.BlockStateProperties.BOTTOM;
import static de.jpx3.intave.block.state.property.BlockStateProperties.STABILITY_DISTANCE;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;

public final class ScaffoldingBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.climbable()
		.withoutClimbableSneakLimit()
		.noCollision()
		.build();
	private static final MinecraftKey SCAFFOLDING = MinecraftKey.withDefaultNamespace("scaffolding");
	private static final BlockShape FRAME = merge(
		box(0, 14, 0, 16, 16, 16),
		box(0, 0, 0, 2, 14, 2), box(14, 0, 0, 16, 14, 2),
		box(0, 0, 14, 2, 14, 16), box(14, 0, 14, 16, 14, 16)
	);
	private static final BlockShape BASE = height(2);
	private static final BlockShape WITH_BASE = optimize(merge(FRAME, BASE));

	static boolean appliesTo(Material material) {
		return material == Material.SCAFFOLDING;
	}

	ScaffoldingBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public ShapeCacheBehavior shapeCacheBehavior(int protocolVersion) {
		return ShapeCacheBehavior.DYNAMIC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(BOTTOM, false);
		builder.add(STABILITY_DISTANCE, 7);
		builder.add(WATERLOGGED, false);
	}

	@Override
	public BlockShape interactionShape(User user, BlockState state, World world, BlockPosition position) {
		return originCube();
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		if (user.meta().inventory().hasEquipped(EquipmentSlot.MAIN_HAND, SCAFFOLDING)) {
			return originCube();
		}
		return state.property(BOTTOM) ? WITH_BASE : FRAME;
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return FRAME;
	}

	@Override
	public BlockShape collisionShape(
		User user, BlockState state, World world, BlockPosition position, SimulationEnvironment environment
	) {
		double feet = environment.positionY() - position.getY();
		if (feet > 1 - 1.0E-5F && !environment.isSneaking()) {
			return FRAME;
		}
		if (state.property(BOTTOM) && state.property(STABILITY_DISTANCE) != 0 && feet > -1.0E-5F) {
			return BASE;
		}
		return emptyShape();
	}
}

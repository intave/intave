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
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.state.property.BlockStateProperties.LEVEL;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.block.shape.BlockShapes.emptyShape;
import static de.jpx3.intave.block.shape.BlockShapes.originCube;

public final class LightBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(-1.0F)
		.doesNotSuffocate()
		.build();
	private static final MinecraftKey LIGHT = MinecraftKey.withDefaultNamespace("light");

	static boolean appliesTo(Material material) {
		return material == Material.LIGHT;
	}

	LightBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public ShapeCacheBehavior shapeCacheBehavior(int protocolVersion) {
		return ShapeCacheBehavior.DYNAMIC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(LEVEL, 15);
		builder.add(WATERLOGGED, false);
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return emptyShape();
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		if (user.meta().inventory().hasEquipped(EquipmentSlot.MAIN_HAND, LIGHT)) {
			return originCube();
		}
		return emptyShape();
	}
}

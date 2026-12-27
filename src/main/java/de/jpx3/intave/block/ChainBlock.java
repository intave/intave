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
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction.Axis;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.Map;

import static de.jpx3.intave.block.state.property.BlockStateProperties.AXIS;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.shape.BlockShapes.rotateAxis;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_16_2;

public class ChainBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(5.0F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();
	private static final Map<Axis, BlockShape> SHAPES = rotateAxis(column(3, 0, 16));

	static boolean appliesTo(Material material) {
		return material.name().endsWith("_CHAIN") && !WeatheringCopperChainBlock.appliesTo(material);
	}

	ChainBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		if (builder.protocolVersion() >= VER_1_16_2) {
			builder.add(AXIS, Axis.Y_AXIS);
		}
		builder.add(WATERLOGGED, false);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		Axis axis = state.property(AXIS);
		return SHAPES.get(axis == null ? Axis.Y_AXIS : axis);
	}
}

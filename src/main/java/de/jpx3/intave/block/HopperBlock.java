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

import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.state.property.BlockStateProperties;
import de.jpx3.intave.block.state.property.Property;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Plane;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.EnumMap;

import static de.jpx3.intave.block.shape.BlockShapes.merge;
import static de.jpx3.intave.block.shape.BlockShapes.openBox;
import static de.jpx3.intave.block.shape.BlockShapes.originCube;
import static de.jpx3.intave.share.BoundingBox.originFromX16;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;

public final class HopperBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(3.0F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();

	public static final Property<Direction> FACING = BlockStateProperties.FACING_HOPPER;
	public static final Property<Boolean> ENABLED = BlockStateProperties.ENABLED;

	private static final BlockShape LEGACY_COLLISION = openBox(0, 10);
	private static final EnumMap<Direction, BlockShape> SHAPES = new EnumMap<>(Direction.class);
	private static final EnumMap<Direction, BlockShape> INTERACTION_SHAPES = new EnumMap<>(Direction.class);

	static {
		BlockShape body = merge(
			originFromX16(4, 4, 4, 12, 10, 12),
			originFromX16(0, 10, 0, 16, 11, 16),
			originFromX16(0, 11, 0, 16, 16, 2),
			originFromX16(0, 11, 14, 16, 16, 16),
			originFromX16(0, 11, 2, 2, 16, 14),
			originFromX16(14, 11, 2, 16, 16, 14)
		);
		BlockShape cavity = originFromX16(2, 11, 2, 14, 16, 14);

		SHAPES.put(Direction.DOWN, merge(body, originFromX16(6, 0, 6, 10, 4, 10)));
		INTERACTION_SHAPES.put(Direction.DOWN, cavity);

		for (Direction side : Plane.HORIZONTAL) {
			int centerX = 8 + side.offsetX() * 6;
			int centerZ = 8 + side.offsetZ() * 6;
			BlockShape spout = originFromX16(centerX - 2, 4, centerZ - 2, centerX + 2, 8, centerZ + 2);
			BlockShape aboveSpout = originFromX16(centerX - 2, 8, centerZ - 2, centerX + 2, 10, centerZ + 2);
			SHAPES.put(side, merge(body, spout));
			INTERACTION_SHAPES.put(side, merge(cavity, aboveSpout));
		}
	}

	static boolean appliesTo(Material material) {
		return material == Material.HOPPER;
	}

	public HopperBlock(BlockProperties properties) {
		super(Material.HOPPER, properties);
	}

	HopperBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(FACING, ENABLED);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(FACING, Direction.getFront(metadata & 7))
			.withProperty(ENABLED, (metadata & 8) == 0);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return user.protocolVersion() < VER_1_13 ? originCube() : SHAPES.get(state.property(FACING));
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return user.protocolVersion() < VER_1_13 ? LEGACY_COLLISION : SHAPES.get(state.property(FACING));
	}

	@Override
	public BlockShape interactionShape(User user, BlockState state, World world, BlockPosition position) {
		return INTERACTION_SHAPES.get(state.property(FACING));
	}
}

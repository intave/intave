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
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.PistonType;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.EnumMap;
import java.util.Map;

import static de.jpx3.intave.block.state.property.BlockStateProperties.FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.PISTON_TYPE;
import static de.jpx3.intave.block.state.property.BlockStateProperties.SHORT;
import static de.jpx3.intave.block.shape.BlockShapes.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_16;

public final class PistonHeadBlock extends Block {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder()
		.hardness(0.5F)
		.doesNotSuffocate()
		.build();
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(1.5F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape PLATE = box(0, 12, 0, 16, 16, 16);
	private static final Map<Direction, BlockShape> SHORT_SHAPES = rotateAll(merge(PLATE, column(4, 0, 12)));
	private static final Map<Direction, BlockShape> LONG_SHAPES = rotateAll(merge(PLATE, column(4, -4, 12)));
	private static final Map<Direction, BlockShape> PLATES = rotateAll(PLATE);
	private static final Map<Direction, BlockShape> LEGACY = legacyHeads();

	static boolean appliesTo(Material material) {
		return material == Material.PISTON_HEAD;
	}

	PistonHeadBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_16) {
			return LEGACY_PROPERTIES;
		}
		return super.properties(protocolVersion);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(FACING, Direction.NORTH);
		builder.add(SHORT, false);
		builder.add(PISTON_TYPE, PistonType.NORMAL);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(FACING, Direction.getFront(metadata & 7))
			.withProperty(PISTON_TYPE, (metadata & 8) != 0 ? PistonType.STICKY : PistonType.NORMAL);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		if (user.protocolVersion() < VER_1_13) {
			return PLATES.get(state.property(FACING));
		}
		return head(state);
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		if (user.protocolVersion() < VER_1_9) {
			return LEGACY.get(state.property(FACING));
		}
		return head(state);
	}

	private static BlockShape head(BlockState state) {
		return (state.property(SHORT) ? SHORT_SHAPES : LONG_SHAPES).get(state.property(FACING));
	}

	private static Map<Direction, BlockShape> legacyHeads() {
		Map<Direction, BlockShape> heads = new EnumMap<>(SHORT_SHAPES);
		heads.put(Direction.NORTH, merge(PLATES.get(Direction.NORTH), box(4, 6, 4, 12, 10, 16)));
		heads.put(Direction.SOUTH, merge(PLATES.get(Direction.SOUTH), box(4, 6, 0, 12, 10, 12)));
		heads.put(Direction.WEST, merge(PLATES.get(Direction.WEST), box(6, 4, 4, 10, 12, 16)));
		heads.put(Direction.EAST, merge(PLATES.get(Direction.EAST), box(0, 6, 4, 12, 10, 12)));
		return heads;
	}
}

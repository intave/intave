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
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BedPart;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.Map;

import static de.jpx3.intave.block.shape.BlockShapes.*;
import static de.jpx3.intave.block.state.property.BlockStateProperties.BED_PART;
import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.OCCUPIED;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_12;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_14;

public class BedBlock extends Block {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder()
		.hardness(0.2F)
		.doesNotSuffocate()
		.build();
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.2F)
		.bounceRestitution(0.75F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape LEGACY = height(9);
	private static final Map<Direction, BlockShape> SHAPES = rotateHorizontal(merge(
		box(0, 3, 0, 16, 9, 16),
		box(0, 0, 0, 3, 3, 3),
		box(13, 0, 0, 16, 3, 3)
	));

	static boolean appliesTo(Material material) {
		return material.name().endsWith("_BED") && !StrawBedBlock.appliesTo(material);
	}

	BedBlock(Material material, StateDefinition definition) {
		this(material, PROPERTIES, definition);
	}

	BedBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_12) {
			return LEGACY_PROPERTIES;
		}
		return super.properties(protocolVersion);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		builder.add(OCCUPIED, false);
		builder.add(BED_PART, BedPart.FOOT);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(HORIZONTAL_FACING, Direction.getHorizontal(metadata & 3))
			.withProperty(OCCUPIED, (metadata & 4) != 0)
			.withProperty(BED_PART, (metadata & 8) != 0 ? BedPart.HEAD : BedPart.FOOT);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		if (user.protocolVersion() < VER_1_14) {
			return LEGACY;
		}
		Direction facing = state.property(HORIZONTAL_FACING);
		return SHAPES.get(state.property(BED_PART) == BedPart.HEAD ? facing : facing.getOpposite());
	}

	@Override
	public @Nullable Motion landed(BlockState state, BlockPosition position, SimulationEnvironment environment, Motion motion) {
		if (environment.user().protocolVersion() < VER_1_12 || environment.isSneaking() || material() == Material.STRAW_BED) {
			return null;
		}
		return motion.motionY < 0.0D ? motion.copy().multiplyYByFactor(-0.66F) : motion;
	}
}

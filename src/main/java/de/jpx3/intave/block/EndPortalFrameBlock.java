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
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.state.property.BlockStateProperties.EYE;
import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.shape.BlockShapes.height;
import static de.jpx3.intave.block.shape.BlockShapes.merge;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_16;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;

public final class EndPortalFrameBlock extends Block {
	private static final BlockProperties BEFORE_1_9 = BlockProperties.builder()
		.hardness(-1.0F)
		.requiresCorrectTool()
		.build();
	private static final BlockProperties BEFORE_1_16 = BlockProperties.builder()
		.hardness(-1.0F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(-1.0F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape FRAME = height(13);
	private static final BlockShape WITH_EYE = merge(FRAME, column(8, 13, 16));
	private static final BlockShape LEGACY_EYE = merge(FRAME, column(6, 13, 16));

	static boolean appliesTo(Material material) {
		return material == Material.END_PORTAL_FRAME;
	}

	EndPortalFrameBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_9) {
			return BEFORE_1_9;
		}
		if (protocolVersion < VER_1_16) {
			return BEFORE_1_16;
		}
		return super.properties(protocolVersion);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(EYE, false);
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(HORIZONTAL_FACING, Direction.getHorizontal(metadata & 3))
			.withProperty(EYE, (metadata & 4) != 0);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return state.property(EYE) && user.protocolVersion() >= VER_1_13 ? WITH_EYE : FRAME;
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		if (!state.property(EYE)) {
			return FRAME;
		}
		return user.protocolVersion() < VER_1_13 ? LEGACY_EYE : WITH_EYE;
	}
}

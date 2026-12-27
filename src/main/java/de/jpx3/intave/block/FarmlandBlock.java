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
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.state.property.BlockStateProperties.MOISTURE;
import static de.jpx3.intave.block.shape.BlockShapes.height;
import static de.jpx3.intave.block.shape.BlockShapes.originCube;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_10;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_15;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_16;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_16_2;

public final class FarmlandBlock extends Block {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder()
		.hardness(0.6F)
		.doesNotSuffocate()
		.build();
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(0.6F).build();
	private static final BlockShape SHAPE = height(15);

	static boolean appliesTo(Material material) {
		return material == Material.FARMLAND;
	}

	FarmlandBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_15 || (protocolVersion >= VER_1_16 && protocolVersion < VER_1_16_2)) {
			return LEGACY_PROPERTIES;
		}
		return super.properties(protocolVersion);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(MOISTURE, 0);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(MOISTURE, metadata);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return SHAPE;
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return user.protocolVersion() < VER_1_10 ? originCube() : SHAPE;
	}
}

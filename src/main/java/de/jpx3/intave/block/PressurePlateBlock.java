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

import static de.jpx3.intave.block.state.property.BlockStateProperties.POWERED;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_4;

public final class PressurePlateBlock extends Block {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder()
		.hardness(0.5F)
		.requiresCorrectTool()
		.noCollision()
		.build();
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(0.5F).noCollision().build();
	private static final BlockShape PRESSED = column(14, 0, 0.5);
	private static final BlockShape RELEASED = column(14, 0, 1);

	static boolean appliesTo(Material material) {
		return material.name().endsWith("_PRESSURE_PLATE") && !WeightedPressurePlateBlock.appliesTo(material);
	}

	PressurePlateBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_21_4
			&& (material() == Material.STONE_PRESSURE_PLATE || material() == Material.POLISHED_BLACKSTONE_PRESSURE_PLATE)) {
			return LEGACY_PROPERTIES;
		}
		return super.properties(protocolVersion);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(POWERED, false);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(POWERED, (metadata & 1) != 0);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return state.property(POWERED) ? PRESSED : RELEASED;
	}
}

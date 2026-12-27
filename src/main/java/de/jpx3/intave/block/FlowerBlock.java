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
import de.jpx3.intave.block.shape.ShiftedBlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.EnumSet;

import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.shape.BlockShapes.legacyColumn;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_11;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;

public class FlowerBlock extends BushBlock {
	private static final EnumSet<Material> MATERIALS = EnumSet.of(
		Material.DANDELION, Material.GOLDEN_DANDELION, Material.TORCHFLOWER, Material.POPPY,
		Material.BLUE_ORCHID, Material.ALLIUM, Material.AZURE_BLUET, Material.RED_TULIP, Material.ORANGE_TULIP,
		Material.WHITE_TULIP, Material.PINK_TULIP, Material.OXEYE_DAISY, Material.CORNFLOWER,
		Material.LILY_OF_THE_VALLEY
	);
	private static final BlockShape FIXED = legacyColumn(3.2F, 9.6F);
	private static final BlockShape LEGACY_FLOWER = new ShiftedBlockShape(FIXED, BlockProperties.OFFSET_PLANT);
	private static final BlockShape FLOWER = new ShiftedBlockShape(column(6, 0, 10), BlockProperties.OFFSET_PLANT);

	static boolean appliesTo(Material material) {
		return MATERIALS.contains(material);
	}

	FlowerBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.OFFSET_PLANT, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_11) {
			return BlockProperties.NO_COLLISION;
		}
		return super.properties(protocolVersion);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		int protocol = user.protocolVersion();
		if (protocol < VER_1_11) {
			return FIXED;
		}
		return protocol < VER_1_13 ? LEGACY_FLOWER : FLOWER;
	}
}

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

import static de.jpx3.intave.block.shape.BlockShapes.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;

public class IronBarsBlock extends CrossCollisionBlock {
	private static final HorizontalShapes LEGACY_OUTLINES = HorizontalShapes.legacyOutlines(7);
	private static final HorizontalShapes SHAPES = new HorizontalShapes(column(2, 0, 16), box(7, 0, 0, 9, 16, 7));
	private static final HorizontalShapes LEGACY_PANES = new HorizontalShapes(IronBarsBlock::legacyPane);

	static boolean appliesTo(Material material) {
		String name = material.name();
		return material == Material.IRON_BARS || material == Material.GLASS_PANE
			|| (name.startsWith("WAXED_") && name.endsWith("_COPPER_BARS"));
	}

	private static BlockProperties propertiesFor(Material material) {
		if (material == Material.GLASS_PANE) {
			return BlockProperties.builder().hardness(0.3F).doesNotSuffocate().build();
		}
		return BlockProperties.builder().hardness(5.0F).requiresCorrectTool().doesNotSuffocate().build();
	}

	IronBarsBlock(Material material, StateDefinition definition) {
		this(material, propertiesFor(material), definition);
	}

	IronBarsBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		int protocol = user.protocolVersion();
		HorizontalShapes outlines = protocol < VER_1_13 ? LEGACY_OUTLINES : SHAPES;
		BlockShape shape = connectedShape(user, outlines, state, world, position);
		if (protocol < VER_1_9 && shape == LEGACY_OUTLINES.get(false, false, false, false)) {
			return originCube();
		}
		return shape;
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		int protocol = user.protocolVersion();
		return connectedShape(user, protocol < VER_1_9 ? LEGACY_PANES : SHAPES, state, world, position);
	}

	@Override
	protected boolean connectsTo(CrossCollisionBlock other) {
		return other instanceof IronBarsBlock;
	}

	private static BlockShape legacyPane(boolean north, boolean east, boolean south, boolean west) {
		if (!north && !east && !south && !west) {
			return SHAPES.get(true, true, true, true);
		}
		BlockShape x = east || west ? box(west ? 0 : 8, 0, 7, east ? 16 : 8, 16, 9) : emptyShape();
		BlockShape z = north || south ? box(7, 0, north ? 0 : 8, 9, 16, south ? 16 : 8) : emptyShape();
		return merge(x, z);
	}
}

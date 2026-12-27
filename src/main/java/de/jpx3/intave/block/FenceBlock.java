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

import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;

public final class FenceBlock extends CrossCollisionBlock {
	private static final HorizontalShapes LEGACY_OUTLINES = HorizontalShapes.legacyOutlines(6);
	private static final HorizontalShapes SHAPES = new HorizontalShapes(column(4, 0, 16), box(6, 0, 0, 10, 16, 6));
	private static final HorizontalShapes COLLISION = new HorizontalShapes(column(4, 0, 24), box(6, 0, 0, 10, 24, 6));

	static boolean appliesTo(Material material) {
		return material.name().endsWith("_FENCE");
	}

	private static BlockProperties propertiesFor(Material material) {
		if (material == Material.NETHER_BRICK_FENCE) {
			return BlockProperties.builder().hardness(2.0F).requiresCorrectTool().doesNotSuffocate().build();
		}
		return BlockProperties.builder().hardness(2.0F).doesNotSuffocate().build();
	}

	FenceBlock(Material material, StateDefinition definition) {
		super(material, propertiesFor(material), definition);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		int protocol = user.protocolVersion();
		return connectedShape(user, protocol < VER_1_13 ? LEGACY_OUTLINES : SHAPES, state, world, position);
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return connectedShape(user, COLLISION, state, world, position);
	}

	@Override
	protected boolean connectsTo(CrossCollisionBlock other) {
		return other instanceof FenceBlock
			&& (material() == Material.NETHER_BRICK_FENCE) == (other.material() == Material.NETHER_BRICK_FENCE);
	}
}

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
import de.jpx3.intave.block.shape.ShapeCacheBehavior;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;

public final class WoolCarpetBlock extends CarpetBlock {
	private static final BlockShape STACKED_LEGACY_SURFACE = box(0, -1, 0, 16, 0, 16);
	private static final BlockShape LEGACY_SURFACE = box(0, 0, 0, 16, 0, 16);

	static boolean appliesTo(Material material) {
		return material.name().endsWith("_CARPET")
			&& !CarpetBlock.appliesTo(material)
			&& !MossyCarpetBlock.appliesTo(material);
	}

	WoolCarpetBlock(Material material, StateDefinition definition) {
		super(material, definition);
	}

	@Override
	public ShapeCacheBehavior shapeCacheBehavior(int protocolVersion) {
		return protocolVersion < VER_1_8 ? ShapeCacheBehavior.DYNAMIC : ShapeCacheBehavior.STATE;
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		if (user.protocolVersion() < VER_1_8) {
			return LEGACY_SURFACE;
		}
		return outlineShape(user, state, world, position);
	}

	@Override
	public BlockShape collisionShape(
		User user, BlockState state, World world, BlockPosition position, SimulationEnvironment environment
	) {
		if (user.protocolVersion() >= VER_1_8) {
			return outlineShape(user, state, world, position);
		}
		if (world.stateAt(position.down()).block() instanceof WoolCarpetBlock) {
			return STACKED_LEGACY_SURFACE;
		}
		if (!environment.boundingBox().isEmpty() && environment.boundingBox().maxY <= position.getY() + 0.1D) {
			return outlineShape(user, state, world, position);
		}
		return LEGACY_SURFACE;
	}
}

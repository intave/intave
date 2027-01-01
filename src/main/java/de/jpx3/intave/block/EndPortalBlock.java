/*
 * Copyright 2027 Intave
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
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.height;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_17;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_2;

public final class EndPortalBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(-1.0F)
		.noCollision()
		.build();
	private static final BlockShape EARLY = height(1);
	private static final BlockShape LEGACY = height(12);
	private static final BlockShape SHAPE = box(0, 6, 0, 16, 12, 16);

	static boolean appliesTo(Material material) {
		return material == Material.END_PORTAL;
	}

	EndPortalBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockShape entityInsideCollisionShape(
		BlockState state, World world, BlockPosition position, SimulationEnvironment environment
	) {
		User user = environment.user();
		return user.protocolVersion() >= VER_1_21_2 ? outlineShape(user, state, world, position) : BlockShapes.originCube();
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		int protocol = user.protocolVersion();
		if (protocol < VER_1_9) {
			return EARLY;
		}
		return protocol < VER_1_17 ? LEGACY : SHAPE;
	}
}

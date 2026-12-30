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

import java.util.ArrayList;
import java.util.List;

import static de.jpx3.intave.block.shape.BlockShapes.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_14;

public abstract class AbstractCauldronBlock extends Block {
	private static final BlockShape LEGACY_COLLISION = openBox(0, 5);
	private static final BlockShape FLAT_BASE = openBox(0, 4);
	private static final BlockShape SHAPE = withFeet();
	private static final BlockShape INSIDE = column(12, 4, 16);

	AbstractCauldronBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
	}

	private static BlockShape withFeet() {
		BlockShape foot = merge(box(0, 0, 0, 2, 3, 4), box(2, 0, 0, 4, 3, 2));
		List<BlockShape> parts = new ArrayList<>(rotateHorizontal(foot).values());
		parts.add(openBox(3, 4));
		return merge(parts);
	}

	@Override
	public BlockShape interactionShape(User user, BlockState state, World world, BlockPosition position) {
		return INSIDE;
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		int protocol = user.protocolVersion();
		if (protocol < VER_1_13) {
			return originCube();
		}
		return protocol < VER_1_14 ? FLAT_BASE : SHAPE;
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		int protocol = user.protocolVersion();
		if (protocol < VER_1_13) {
			return LEGACY_COLLISION;
		}
		return protocol < VER_1_14 ? FLAT_BASE : SHAPE;
	}
}

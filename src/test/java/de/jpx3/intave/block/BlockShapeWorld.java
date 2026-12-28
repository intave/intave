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

import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.world.section.Section;
import de.jpx3.intave.world.World;

import java.util.HashMap;
import java.util.Map;

final class BlockShapeWorld implements World {
	final User user;
	private final BlockRegistry registry;
	private final Map<BlockPosition, BlockState> states = new HashMap<>();

	BlockShapeWorld(int protocol) {
		this.user = user(protocol);
		this.registry = Blocks.forProtocol(protocol);
	}

	BlockState state(Material material) {
		return registry.get(material).defaultBlockState();
	}

	BlockState state(int wireId) {
		return registry.stateById(wireId);
	}

	void set(BlockPosition position, BlockState state) {
		states.put(position, state);
	}

	@Override
	public BlockState stateAt(BlockPosition position) {
		return states.getOrDefault(position, state(Material.AIR));
	}

	@Override
	public BlockState stateAt(int x, int y, int z) {
		return stateAt(new BlockPosition(x, y, z));
	}

	@Override
	public Section sectionAt(int x, int y, int z) {
		throw new AssertionError("Unexpected section access");
	}

	@Override
	public void setSectionAt(int x, int y, int z, Section section) {

	}

	static User user(int protocol) {
		MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
		User user = UserFactory.createFallback();
		user.meta().protocol().setProtocolVersion(protocol);
		return user;
	}
}

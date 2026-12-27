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
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BambooLeaves;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.share.Direction.Axis.*;
import static org.junit.jupiter.api.Assertions.*;

final class BambooBlockTest {
	private static final Block BAMBOO = Blocks.get(Material.BAMBOO);
	private static final Block BAMBOO_BLOCK = Blocks.get(Material.BAMBOO_BLOCK);
	private static final User USER = BlockShapeWorld.user(Blocks.LATEST_PROTOCOL);
	private static final World WORLD = (x, y, z) -> fail("Bamboo shapes do not depend on neighboring blocks");

	@Test
	void stalkPropertiesSelectExistingStates() {
		assertSame(Material.BAMBOO, BAMBOO.material());
		BlockProperties properties = BAMBOO.properties(USER.protocolVersion());
		assertSame(BlockProperties.OffsetType.XZ, properties.offsetType());
		assertEquals(1.0F, properties.hardness());
		assertFalse(properties.suffocates());
		assertEquals(12, BAMBOO.states().size());
		BlockState base = BAMBOO.defaultBlockState();
		assertSame(BAMBOO.states().get(0), base);
		assertEquals(0, base.property(AGE_1));
		assertSame(BambooLeaves.NONE, base.property(BAMBOO_LEAVES));
		assertEquals(0, base.property(STAGE));
		assertTrue(base.fluid().isDry());

		for (BlockState state : BAMBOO.states()) {
			assertSame(BAMBOO, state.block());
			assertSame(state, base.withProperty(STAGE, state.property(STAGE))
				.withProperty(AGE_1, state.property(AGE_1))
				.withProperty(BAMBOO_LEAVES, state.property(BAMBOO_LEAVES)));
			assertSame(base, state.withProperty(BAMBOO_LEAVES, BambooLeaves.NONE)
				.withProperty(STAGE, 0).withProperty(AGE_1, 0));
		}
		assertThrows(IllegalArgumentException.class, () -> base.withProperty(AGE_1, 2));
		assertThrows(IllegalArgumentException.class, () -> base.withProperty(AGE_2, 1));
		assertThrows(UnsupportedOperationException.class, () -> base.properties().put(STAGE, 1));
		assertThrows(UnsupportedOperationException.class, () -> BAMBOO.states().clear());
	}

	@Test
	void stalkOutlineDependsOnLeavesButCollisionDoesNot() {
		BlockPosition position = new BlockPosition(0, 64, 0);
		for (BlockState state : BAMBOO.states()) {
			boolean large = state.property(BAMBOO_LEAVES) == BambooLeaves.LARGE;
			assertColumn(state.outlineShape(USER, WORLD, position).contextualized(position), 0.25D, 64, 0.25D, large ? 10 : 6);
			assertColumn(state.collisionShape(USER, WORLD, position).contextualized(position), 0.25D, 64, 0.25D, 3);
		}
	}

	@Test
	void shapesAreSharedAcrossStatesAndPositions() {
		BlockPosition position = new BlockPosition(7, 64, -3);
		BlockState bare = BAMBOO.defaultBlockState();
		BlockState small = bare.withProperty(BAMBOO_LEAVES, BambooLeaves.SMALL);
		BlockState large = bare.withProperty(BAMBOO_LEAVES, BambooLeaves.LARGE);
		BlockShape outline = bare.outlineShape(USER, WORLD, position);
		BlockShape collision = bare.collisionShape(USER, WORLD, position);
		assertSame(outline, small.outlineShape(USER, WORLD, position));
		assertSame(outline, BAMBOO.outlineShape(USER, bare, WORLD, position));
		assertNotSame(outline, large.outlineShape(USER, WORLD, position));
		assertSame(collision, large.collisionShape(USER, WORLD, position));
		assertSame(collision, BAMBOO.collisionShape(USER, bare, WORLD, position));
		assertSame(outline, bare.outlineShape(USER, WORLD, BlockPosition.ORIGIN));
		assertSame(collision, bare.collisionShape(USER, WORLD, BlockPosition.ORIGIN));
		assertColumn(collision, 0.5D, 0, 0.5D, 3);
		assertColumn(collision.contextualized(BlockPosition.ORIGIN), 0.25D, 0, 0.25D, 3);
	}

	@Test
	void stalkOffsetsLineUpAcrossHeights() {
		BlockPosition bottom = new BlockPosition(7, 64, -3);
		BlockPosition top = new BlockPosition(7, 71, -3);
		BlockState state = BAMBOO.defaultBlockState();
		BlockShape collision = state.collisionShape(USER, WORLD, bottom);
		assertSame(collision, state.collisionShape(USER, WORLD, top));
		double centerX = 7.25D + 0.5D * (5 / 15.0F);
		double centerZ = -2.75D + 0.5D * (2 / 15.0F);
		assertColumn(collision.contextualized(bottom), centerX, 64, centerZ, 3);
		assertColumn(collision.contextualized(top), centerX, 71, centerZ, 3);
		assertColumn(state.outlineShape(USER, WORLD, top).contextualized(top), centerX, 71, centerZ, 6);
	}

	private static void assertColumn(BlockShape shape, double centerX, int bottom, double centerZ, int width) {
		double radius = width / 32.0D;
		assertEquals(centerX - radius, shape.min(X_AXIS));
		assertEquals(centerX + radius, shape.max(X_AXIS));
		assertEquals(bottom, shape.min(Y_AXIS));
		assertEquals(bottom + 1, shape.max(Y_AXIS));
		assertEquals(centerZ - radius, shape.min(Z_AXIS));
		assertEquals(centerZ + radius, shape.max(Z_AXIS));
	}

	@Test
	void solidBambooIsAFullCubeOnAllThreeAxes() {
		assertSame(Material.BAMBOO_BLOCK, BAMBOO_BLOCK.material());
		BlockProperties properties = BAMBOO_BLOCK.properties(USER.protocolVersion());
		assertEquals(2.0F, properties.hardness());
		assertTrue(properties.suffocates());
		assertEquals(3, BAMBOO_BLOCK.states().size());
		BlockState vertical = BAMBOO_BLOCK.defaultBlockState();
		assertSame(Y_AXIS, vertical.property(AXIS));
		BlockPosition position = new BlockPosition(7, 64, -3);
		for (BlockState state : BAMBOO_BLOCK.states()) {
			assertSame(state, vertical.withProperty(AXIS, state.property(AXIS)));
			assertSame(BlockShapes.originCube(), state.outlineShape(USER, WORLD, position));
			assertSame(BlockShapes.originCube(), state.collisionShape(USER, WORLD, position));
		}
	}

	@Test
	void stateOrderAndDefaultsMatchEverySupportedProtocolWithBamboo() {
		for (int protocol : Blocks.supportedProtocolVersions()) {
			assertStatesMatch(protocol, BAMBOO);
			assertStatesMatch(protocol, BAMBOO_BLOCK);
		}
	}

	private static void assertStatesMatch(int protocol, Block block) {
		BlockRegistry registry = Blocks.forProtocol(protocol);
		if (registry.get(block.material()) == null) {
			return;
		}
		int defaultId = registry.defaultStateId(block.material());
		int start = defaultId - block.states().indexOf(block.defaultBlockState());
		for (int i = 0; i < block.states().size(); i++) {
			BlockState mapped = registry.stateById(start + i);
			assertSame(block.material(), mapped.material());
			assertSame(block.states().get(i), mapped, "Protocol " + protocol);
		}
	}
}

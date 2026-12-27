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

import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.MockSimulationEnvironment;
import de.jpx3.intave.check.movement.environment.MoveMetric;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;
import org.junit.jupiter.api.Test;

import java.util.List;

import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static org.junit.jupiter.api.Assertions.*;

final class SlimeBlockTest {
	private static final Block SLIME_BLOCK = Blocks.get(Material.SLIME_BLOCK);
	private static final User USER = BlockShapeWorld.user(Blocks.LATEST_PROTOCOL);
	private final BlockPosition position = new BlockPosition(7, 64, -3);
	private final BlockState state = SLIME_BLOCK.defaultBlockState();
	private final MockSimulationEnvironment environment = new MockSimulationEnvironment(USER);

	@Test
	void hasOneDryStateWithoutProperties() {
		assertSame(Material.SLIME_BLOCK, SLIME_BLOCK.material());
		assertSame(SLIME_BLOCK, state.block());
		assertTrue(SLIME_BLOCK.isIdenticalTo(state.block()));
		assertEquals(List.of(state), SLIME_BLOCK.states());
		assertThrows(UnsupportedOperationException.class, () -> SLIME_BLOCK.states().clear());
		assertTrue(state.properties().isEmpty());
		assertNull(state.property(WATERLOGGED));
		assertThrows(IllegalArgumentException.class, () -> state.withProperty(WATERLOGGED, true));
		assertTrue(state.fluid().isDry());
		assertSame(SLIME_BLOCK.fluidStateOf(state), state.fluid());
	}

	@Test
	void usesBlockLocalFullCubes() {
		World world = (x, y, z) -> fail("Slime does not need its neighbors");
		assertSame(BlockShapes.originCube(), state.outlineShape(USER, world, position));
		assertSame(BlockShapes.originCube(), state.collisionShape(USER, world, position));
		assertSame(BlockShapes.originCube(), SLIME_BLOCK.entityInsideCollisionShape(state, world, position, environment));
		assertNull(SLIME_BLOCK.entityInside(state, world, position, environment, new Position(), new Motion(), false));
	}

	@Test
	void matchesSimulatorProperties() {
		BlockProperties properties = SLIME_BLOCK.properties(USER.protocolVersion());
		var simulator = de.jpx3.intave.block.physics.BlockProperties.of(org.bukkit.Material.SLIME_BLOCK);
		assertEquals(0.0F, properties.hardness());
		assertFalse(properties.requiresCorrectTool());
		assertEquals(0.8F, properties.friction());
		assertEquals(1.0F, properties.bounceRestitution());
		assertEquals(simulator.slipperiness(), properties.friction());
		assertEquals(simulator.bounceRestitution(), properties.bounceRestitution());
		assertEquals(simulator.speedFactor(), properties.speedFactor());
		assertEquals(simulator.jumpFactor(), properties.jumpFactor());
		assertEquals(simulator.climbable(), properties.climbable());
		assertEquals(simulator.climbableSneakLimit(), properties.climbableSneakLimit());
		assertEquals(simulator.soulSpeedAffected(), properties.soulSpeedAffected());
		assertEquals(simulator.suffocates(), properties.suffocates());
	}

	@Test
	void landingUsesConfiguredRestitution() {
		SlimeBlock slime = new SlimeBlock(BlockProperties.builder().bounceRestitution(0.5F).build());
		Motion input = new Motion(0.3, -0.75, -0.2);
		assertEquals(new Motion(0.3, 0.375, -0.2), slime.landed(slime.defaultBlockState(), position, environment, input));
	}

	@Test
	void landingReflectsOnlyDownwardMotionAndClearsFallDistance() {
		environment.addFallDistance(6.5);
		Motion input = new Motion(0.3, -0.75, -0.2);
		SLIME_BLOCK.fallenUpon(state, position, environment);
		assertEquals(0.0, environment.fallDistance());
		assertEquals(new Motion(0.3, 0.75, -0.2), SLIME_BLOCK.landed(state, position, environment, input));
		assertEquals(new Motion(0.3, -0.75, -0.2), input);
		assertNull(SLIME_BLOCK.landed(state, position, environment, new Motion()));
		assertNull(SLIME_BLOCK.landed(state, position, environment, new Motion(0, 0.1, 0)));
	}

	@Test
	void slowsHorizontalMovementOnlyBelowTheVerticalSpeedLimit() {
		for (double y : new double[]{-0.1, 0.1}) {
			assertNull(SLIME_BLOCK.stepOn(state, position, environment, new Motion(1, y, -2)));
		}
		assertEquals(0, environment.ticks(MoveMetric.SLIME_BLOCK));
		for (double y : new double[]{-0.05, 0.05}) {
			Motion input = new Motion(1, y, -2);
			assertEquals(new Motion(0.41, y, -0.82), SLIME_BLOCK.stepOn(state, position, environment, input));
			assertEquals(new Motion(1, y, -2), input);
		}
		assertEquals(2, environment.ticks(MoveMetric.SLIME_BLOCK));
	}

	@Test
	void sneakingSuppressesBounceSlowdownAndFallProtection() {
		environment.setSneaking(true);
		environment.addFallDistance(6.5);
		Motion input = new Motion(1, -0.05, -2);
		SLIME_BLOCK.fallenUpon(state, position, environment);
		assertEquals(6.5, environment.fallDistance());
		assertNull(SLIME_BLOCK.landed(state, position, environment, input));
		assertNull(SLIME_BLOCK.stepOn(state, position, environment, input));
		assertEquals(0, environment.ticks(MoveMetric.SLIME_BLOCK));
	}
}

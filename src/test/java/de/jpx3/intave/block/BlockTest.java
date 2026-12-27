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
import de.jpx3.intave.share.BambooLeaves;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static org.junit.jupiter.api.Assertions.*;

final class BlockTest {
	private static final Block STONE = Blocks.get(Material.STONE);
	private static final User USER = BlockShapeWorld.user(Blocks.LATEST_PROTOCOL);

	@Test
	void ordinaryBlocksHaveOneImmutableLocalState() {
		Block slime = Blocks.get(Material.SLIME_BLOCK);
		assertSame(Material.STONE, STONE.material());
		assertTrue(STONE.isIdenticalTo(new UnregisteredBlock(Material.STONE)));
		assertFalse(STONE.isIdenticalTo(slime));
		assertEquals(1, STONE.states().size());
		BlockState state = STONE.states().get(0);
		assertSame(STONE.defaultBlockState(), state);
		assertSame(STONE, state.block());
		assertThrows(UnsupportedOperationException.class, () -> STONE.states().set(0, slime.defaultBlockState()));
		assertTrue(state.fluid().isDry());
		assertTrue(state.properties().isEmpty());
		assertNull(state.property(WATERLOGGED));
		assertThrows(IllegalArgumentException.class, () -> state.withProperty(WATERLOGGED, true));
	}

	@Test
	void propertyDeclarationOrderAndDefaultsDoNotChangeStateOrder() {
		Block block = new Block(Material.BAMBOO) {
			@Override
			protected void createBlockStateDefinition(StateDefinition builder) {
				builder.add(STAGE, 1);
				builder.add(BAMBOO_LEAVES, BambooLeaves.SMALL);
				builder.add(AGE_1);
			}
		};

		Block bamboo = Blocks.get(Material.BAMBOO);
		assertEquals(bamboo.states().size(), block.states().size());
		for (int index = 0; index < block.states().size(); index++) {
			assertEquals(bamboo.states().get(index).properties(), block.states().get(index).properties());
		}
		BlockState expected = block.states().get(0)
			.withProperty(BAMBOO_LEAVES, BambooLeaves.SMALL)
			.withProperty(STAGE, 1);
		assertSame(expected, block.defaultBlockState());
	}

	@Test
	void stateDefinitionsRejectDuplicateNamesAndInvalidDefaults() {
		StateDefinition builder = new StateDefinition();
		builder.add(AGE_1);
		assertThrows(IllegalArgumentException.class, () -> builder.add(AGE_1));
		assertThrows(IllegalArgumentException.class, () -> builder.add(AGE_2));
		assertThrows(IllegalArgumentException.class, () -> builder.add(STAGE, 2));
	}

	@Test
	void stoneUsesTheDefaultShapeAndMovementHooks() {
		BlockState state = STONE.defaultBlockState();
		World world = (x, y, z) -> fail("Stone does not need its neighbors");
		BlockPosition position = new BlockPosition(7, 64, -3);
		MockSimulationEnvironment environment = new MockSimulationEnvironment();
		environment.addFallDistance(3.0);
		Motion input = new Motion(1.0, -0.05, 0.3);
		assertSame(BlockShapes.originCube(), state.outlineShape(USER, world, position));
		assertSame(BlockShapes.emptyShape(), state.interactionShape(USER, world, position));
		assertSame(BlockShapes.originCube(), state.collisionShape(USER, world, position, environment));
		assertSame(BlockShapes.originCube(), STONE.entityInsideCollisionShape(state, world, position, environment));
		assertNull(STONE.entityInside(state, world, position, environment, new Position(), input, false));
		assertNull(STONE.stepOn(state, position, environment, input));
		assertNull(STONE.landed(state, position, environment, input));
		STONE.fallenUpon(state, position, environment);
		assertEquals(3.0, environment.fallDistance());
		assertEquals(new Motion(1.0, -0.05, 0.3), input);
	}

	@Test
	void stoneOverridesOnlyHardnessAndToolRequirements() {
		BlockProperties properties = STONE.properties(USER.protocolVersion());
		assertEquals(1.5F, properties.hardness());
		assertTrue(properties.requiresCorrectTool());
		assertEquals(0.6F, properties.friction());
		assertEquals(1.0F, properties.speedFactor());
		assertEquals(1.0F, properties.jumpFactor());
		assertEquals(0.0F, properties.bounceRestitution());
		assertFalse(properties.climbable());
		assertTrue(properties.climbableSneakLimit());
		assertFalse(properties.soulSpeedAffected());
		assertTrue(properties.suffocates());
	}

	@Test
	void buildingPropertiesTakesAnImmutableSnapshot() {
		BlockProperties.Builder builder = BlockProperties.builder().hardness(2.0F);
		Block first = new UnregisteredBlock(Material.STONE, builder.build());
		BlockProperties second = builder.hardness(1.0F)
			.speedFactor(0.4F)
			.jumpFactor(0.5F)
			.climbable()
			.withoutClimbableSneakLimit()
			.soulSpeedAffected()
			.doesNotSuffocate()
			.build();

		BlockProperties snapshot = first.properties(USER.protocolVersion());
		assertEquals(2.0F, snapshot.hardness());
		assertFalse(snapshot.climbable());
		assertEquals(1.0F, second.hardness());
		assertEquals(0.4F, second.speedFactor());
		assertEquals(0.5F, second.jumpFactor());
		assertTrue(second.climbable());
		assertFalse(second.climbableSneakLimit());
		assertTrue(second.soulSpeedAffected());
		assertFalse(second.suffocates());
	}
}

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

import de.jpx3.intave.block.type.Material;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.block.Blocks.LATEST_PROTOCOL;
import static de.jpx3.intave.block.type.Material.*;
import static de.jpx3.intave.version.ProtocolVersions.*;
import static org.junit.jupiter.api.Assertions.*;

final class BlockPhysicalPropertiesTest {
	@Test
	void sharedStatesKeepTheToolRequirementOfEachClient() {
		Block spawner = Blocks.forProtocol(VER_1_20_5).get(TRIAL_SPAWNER);
		assertSame(spawner, Blocks.forProtocol(VER_1_21).get(TRIAL_SPAWNER));
		assertTrue(spawner.properties(VER_1_20_5).requiresCorrectTool());
		assertFalse(spawner.properties(VER_1_21).requiresCorrectTool());
		assertSame(spawner.properties(VER_1_21), spawner.properties(LATEST_PROTOCOL));
		assertTrue(properties(VAULT, VER_1_20_5).requiresCorrectTool());
		assertFalse(properties(VAULT, VER_1_21).requiresCorrectTool());
		assertTrue(properties(BELL, VER_1_21_2).requiresCorrectTool());
		assertFalse(properties(BELL, VER_1_21_4).requiresCorrectTool());
	}

	@Test
	void breakingPropertiesFollowTheClientVersion() {
		assertTrue(properties(BEDROCK, VER_1_7_10).requiresCorrectTool());
		assertFalse(properties(BEDROCK, VER_1_16).requiresCorrectTool());
		assertEquals(0.8F, properties(END_STONE_BRICKS, VER_1_14).hardness());
		assertEquals(3.0F, properties(END_STONE_BRICKS, VER_1_15).hardness());
		assertEquals(0.5F, properties(PISTON, VER_1_15).hardness());
		assertEquals(1.5F, properties(PISTON, VER_1_16).hardness());
		assertEquals(0.75F, properties(INFESTED_COBBLESTONE, VER_1_12).hardness());
		assertEquals(0.0F, properties(INFESTED_COBBLESTONE, VER_1_13).hardness());
		assertEquals(1.0F, properties(INFESTED_COBBLESTONE, VER_1_17).hardness());
	}

	@Test
	void movementFactorsAndClimbableBlocksMatchTheClient() {
		assertEquals(0.98F, properties(ICE, VER_1_7_10).friction());
		assertEquals(0.98F, properties(PACKED_ICE, LATEST_PROTOCOL).friction());
		assertEquals(0.989F, properties(BLUE_ICE, LATEST_PROTOCOL).friction());
		assertEquals(0.4F, properties(HONEY_BLOCK, LATEST_PROTOCOL).speedFactor());
		assertEquals(0.5F, properties(HONEY_BLOCK, LATEST_PROTOCOL).jumpFactor());
		assertFalse(properties(SOUL_SAND, VER_1_15).soulSpeedAffected());
		assertTrue(properties(SOUL_SAND, VER_1_16).soulSpeedAffected());
		assertTrue(properties(SOUL_SOIL, LATEST_PROTOCOL).soulSpeedAffected());
		assertTrue(properties(LADDER, LATEST_PROTOCOL).climbable());
		assertTrue(properties(VINE, LATEST_PROTOCOL).climbableSneakLimit());
		assertTrue(properties(SCAFFOLDING, LATEST_PROTOCOL).climbable());
		assertFalse(properties(SCAFFOLDING, LATEST_PROTOCOL).climbableSneakLimit());
	}

	@Test
	void bounceDependsOnBlockAndProtocol() {
		assertEquals(0.0F, properties(RED_BED, VER_1_11).bounceRestitution());
		assertEquals(0.75F, properties(RED_BED, VER_1_12).bounceRestitution());
		assertEquals(0.75F, properties(SHELF_MUSHROOM, LATEST_PROTOCOL).bounceRestitution());
		assertEquals(1.0F, properties(SLIME_BLOCK, LATEST_PROTOCOL).bounceRestitution());
		assertFalse(properties(SLIME_BLOCK, LATEST_PROTOCOL).suppressesBounce());
		assertFalse(properties(STONE, LATEST_PROTOCOL).suppressesBounce());
		assertTrue(properties(HONEY_BLOCK, LATEST_PROTOCOL).suppressesBounce());
	}

	@Test
	void legacySuffocationFollowsTheClientDefaultState() {
		for (Material material : new Material[]{ICE, GLOWSTONE, REDSTONE_BLOCK, TNT}) {
			assertFalse(properties(material, VER_1_7_10).suffocates());
			assertTrue(properties(material, VER_1_8).suffocates());
		}
		assertTrue(properties(END_PORTAL_FRAME, VER_1_8).suffocates());
		assertFalse(properties(END_PORTAL_FRAME, VER_1_9).suffocates());
		assertFalse(properties(PISTON, VER_1_10).suffocates());
		assertTrue(properties(PISTON, VER_1_11).suffocates());
		assertFalse(properties(BEACON, VER_1_13_2).suffocates());
		assertTrue(properties(BEACON, VER_1_14).suffocates());
	}

	@Test
	void partialBlockSuffocationChangedBetweenPatchVersions() {
		assertTrue(properties(SOUL_SAND, VER_1_13_2).suffocates());
		for (Material material : new Material[]{FARMLAND, DIRT_PATH, SOUL_SAND}) {
			assertFalse(properties(material, VER_1_14_4).suffocates());
			assertFalse(properties(material, VER_1_15_2).suffocates());
			assertFalse(properties(material, VER_1_16_1).suffocates());
			assertTrue(properties(material, VER_1_16_2).suffocates());
		}
	}

	@Test
	void defaultCollisionAndSuffocationAreIndependent() {
		assertTrue(properties(STONE, LATEST_PROTOCOL).suffocates());
		assertFalse(properties(GLASS, LATEST_PROTOCOL).suffocates());
		assertTrue(properties(GLASS, LATEST_PROTOCOL).hasCollision());
		assertFalse(properties(SCAFFOLDING, LATEST_PROTOCOL).hasCollision());
	}

	@Test
	void modelOffsetsDependOnBlockAndProtocol() {
		assertEquals(OffsetType.NONE, properties(SHORT_GRASS, VER_1_10).offsetType());
		assertEquals(OffsetType.XYZ, properties(SHORT_GRASS, VER_1_11).offsetType());
		assertEquals(0.125F, properties(POINTED_DRIPSTONE, LATEST_PROTOCOL).maxHorizontalOffset());
	}

	private static BlockProperties properties(Material material, int protocol) {
		return Blocks.forProtocol(protocol).get(material).properties(protocol);
	}
}

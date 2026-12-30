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
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Plane;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.block.HopperBlock.ENABLED;
import static de.jpx3.intave.block.HopperBlock.FACING;
import static de.jpx3.intave.share.Axis.Y_AXIS;
import static de.jpx3.intave.share.BoundingBox.originFromX16;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static org.junit.jupiter.api.Assertions.*;

final class HopperBlockTest {
	private static final Block HOPPER = Blocks.get(Material.HOPPER);
	private static final User USER = BlockShapeWorld.user(Blocks.LATEST_PROTOCOL);
	private static final World WORLD = (x, y, z) -> fail("Hopper shapes do not depend on neighboring blocks");
	private static final BlockPosition POSITION = new BlockPosition(7, 64, -3);

	@Test
	void hoppersDefaultToEnabledAndFacingDown() {
		assertSame(Material.HOPPER, HOPPER.material());
		BlockProperties properties = HOPPER.properties(USER.protocolVersion());
		assertEquals(3.0F, properties.hardness());
		assertTrue(properties.requiresCorrectTool());
		assertFalse(properties.suffocates());
		assertEquals(10, HOPPER.states().size());
		BlockState state = HOPPER.defaultBlockState();
		assertSame(HOPPER.states().get(0), state);
		assertTrue(state.property(ENABLED));
		assertSame(Direction.DOWN, state.property(FACING));
		assertTrue(state.fluid().isDry());
		assertThrows(IllegalArgumentException.class, () -> state.withProperty(FACING, Direction.UP));
	}

	@Test
	void allStatesMatchTheProtocolMappings() {
		int[] legacyOffsets = {0, 2, 3, 4, 5, 8, 10, 11, 12, 13};
		for (int protocol : Blocks.supportedProtocolVersions()) {
			BlockRegistry registry = Blocks.forProtocol(protocol);
			int first = registry.defaultStateId(Material.HOPPER);
			boolean legacy = protocol < VER_1_13;
			for (int i = 0; i < HOPPER.states().size(); i++) {
				int id = first + (legacy ? legacyOffsets[i] : i);
				assertSame(HOPPER.states().get(i), registry.stateById(id),
					"Protocol " + protocol + " state " + id);
			}
		}
	}

	@Test
	void theRimStopsWideObjectsWhileTheBowlAllowsSmallerObjectsToDrop() {
		BlockState state = HOPPER.defaultBlockState();
		BlockShape collision = state.collisionShape(USER, WORLD, POSITION);
		assertEquals(0.0D, collision.allowedOffset(Y_AXIS, originFromX16(1, 16, 1, 15, 20, 15), -1.0D));
		assertEquals(-5 / 16.0D, collision.allowedOffset(Y_AXIS, originFromX16(3, 16, 3, 13, 20, 13), -1.0D));
		assertTrue(collision.intersectsWith(originFromX16(4, 4, 4, 12, 10, 12)));
		assertFalse(collision.intersectsWith(originFromX16(2, 11, 2, 14, 16, 14)));
		assertTrue(state.interactionShape(USER, WORLD, POSITION).intersectsWith(originFromX16(7, 14, 7, 9, 16, 9)));
	}

	@Test
	void onlyTheFacingSideHasASpoutAndTheGapAboveItIsInteractionOnly() {
		for (Direction facing : FACING.possibleValues()) {
			BlockState state = HOPPER.defaultBlockState().withProperty(FACING, facing);
			BlockState disabled = state.withProperty(ENABLED, false);
			BlockShape outline = state.outlineShape(USER, WORLD, POSITION);
			BlockShape interaction = state.interactionShape(USER, WORLD, POSITION);
			assertSame(outline, state.collisionShape(USER, WORLD, POSITION));
			assertSame(outline, disabled.outlineShape(USER, WORLD, POSITION));
			assertSame(interaction, disabled.interactionShape(USER, WORLD, POSITION));
			assertEquals(facing == Direction.DOWN, outline.intersectsWith(originFromX16(6, 0, 6, 10, 4, 10)));
			for (Direction side : Plane.HORIZONTAL) {
				int x = 8 + 7 * side.offsetX();
				int z = 8 + 7 * side.offsetZ();
				assertEquals(facing == side, outline.strictlyInside(x / 16.0D, 6 / 16.0D, z / 16.0D));
				assertFalse(outline.strictlyInside(x / 16.0D, 9 / 16.0D, z / 16.0D));
				assertEquals(facing == side, interaction.strictlyInside(x / 16.0D, 9 / 16.0D, z / 16.0D));
			}
		}
	}
}

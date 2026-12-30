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
import de.jpx3.intave.share.ChestType;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.DoorHingeSide;
import de.jpx3.intave.share.Half;
import de.jpx3.intave.share.Plane;
import de.jpx3.intave.share.RedstoneSide;
import de.jpx3.intave.share.StairsShape;
import de.jpx3.intave.share.WallSide;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.share.Axis.*;
import static org.junit.jupiter.api.Assertions.*;

final class BlockFamilyShapesTest {
	private static final BlockPosition POS = new BlockPosition(-3, 70, 5);
	private final BlockShapeWorld world = new BlockShapeWorld(Blocks.LATEST_PROTOCOL);

	@Test
	void cornersRotateTogetherWithTheStepAndMirrorForTheTopHalf() {
		for (Direction facing : Plane.HORIZONTAL) {
			BlockState stairs = world.state(Material.OAK_STAIRS).withProperty(HORIZONTAL_FACING, facing);
			Direction left = facing.rotateYCCW();
			for (Half half : Half.values()) {
				double stepY = half == Half.BOTTOM ? 0.75 : 0.25;
				for (StairsShape shape : StairsShape.values()) {
					BlockState state = stairs.withProperty(HALF, half).withProperty(STAIRS_SHAPE, shape);
					BlockShape outline = state.outlineShape(world.user, world, POS);
					assertSame(outline, state.collisionShape(world.user, world, POS));
					for (int front : new int[]{-1, 1}) {
						for (int side : new int[]{-1, 1}) {
							double x = 0.5 + (front * facing.offsetX() + side * left.offsetX()) * 0.25;
							double z = 0.5 + (front * facing.offsetZ() + side * left.offsetZ()) * 0.25;
							boolean filled = switch (shape) {
								case STRAIGHT -> front > 0;
								case INNER_LEFT -> front > 0 || side > 0;
								case INNER_RIGHT -> front > 0 || side < 0;
								case OUTER_LEFT -> front > 0 && side > 0;
								case OUTER_RIGHT -> front > 0 && side < 0;
							};
							assertEquals(filled, outline.strictlyInside(x, stepY, z));
							assertTrue(outline.strictlyInside(x, 1 - stepY, z));
						}
					}
				}
			}
		}
	}

	@Test
	void wallsPreserveLowAndTallSidesAndIgnoreWaterForGeometry() {
		BlockState wall = world.state(Material.COBBLESTONE_WALL)
			.withProperty(UP, false).withProperty(NORTH_WALL, WallSide.LOW).withProperty(EAST_WALL, WallSide.TALL);
		BlockShape outline = wall.outlineShape(world.user, world, POS);
		BlockShape collision = wall.collisionShape(world.user, world, POS);
		assertFalse(outline.strictlyInside(0.5, 0.95, 0.1));
		assertTrue(outline.strictlyInside(0.9, 0.95, 0.5));
		assertFalse(outline.strictlyInside(0.1, 0.5, 0.5));
		assertTrue(collision.strictlyInside(0.5, 1.4, 0.1));
		assertTrue(collision.strictlyInside(0.9, 1.4, 0.5));
		assertSame(collision, wall.withProperty(NORTH_WALL, WallSide.TALL).collisionShape(world.user, world, POS));
		assertSame(outline, wall.withProperty(WATERLOGGED, true).outlineShape(world.user, world, POS));
		assertSame(outline, world.state(Material.ANDESITE_WALL).withProperty(UP, false)
			.withProperty(NORTH_WALL, WallSide.LOW).withProperty(EAST_WALL, WallSide.TALL).outlineShape(world.user, world, POS));
	}

	@Test
	void openDoorsRotateAroundTheirHingeAndDoubleChestsJoinOnOneSide() {
		BlockState door = world.state(Material.IRON_DOOR).withProperty(HORIZONTAL_FACING, Direction.NORTH);
		assertEquals(13.0 / 16, door.collisionShape(world.user, world, POS).min(Z_AXIS));
		BlockState opened = door.withProperty(OPEN, true);
		assertEquals(3.0 / 16, opened.withProperty(DOOR_HINGE, DoorHingeSide.LEFT).outlineShape(world.user, world, POS).max(X_AXIS));
		assertEquals(13.0 / 16, opened.withProperty(DOOR_HINGE, DoorHingeSide.RIGHT).outlineShape(world.user, world, POS).min(X_AXIS));

		BlockState chest = world.state(Material.CHEST).withProperty(HORIZONTAL_FACING, Direction.NORTH);
		assertEquals(15.0 / 16, chest.outlineShape(world.user, world, POS).max(X_AXIS));
		assertEquals(1.0, chest.withProperty(CHEST_TYPE, ChestType.LEFT).outlineShape(world.user, world, POS).max(X_AXIS));
		assertEquals(0.0, chest.withProperty(CHEST_TYPE, ChestType.RIGHT).outlineShape(world.user, world, POS).min(X_AXIS));
	}

	@Test
	void wireClimbsTheSideWithoutBecomingSolid() {
		BlockState wire = world.state(Material.REDSTONE_WIRE).withProperty(NORTH_REDSTONE, RedstoneSide.UP);
		assertTrue(wire.collisionShape(world.user, world, POS).isEmpty());
		assertTrue(wire.outlineShape(world.user, world, POS).strictlyInside(0.5, 0.7, 0.025));
		assertFalse(wire.outlineShape(world.user, world, POS).strictlyInside(0.5, 0.7, 0.5));
		assertEquals(1.0 / 16, wire.withProperty(NORTH_REDSTONE, RedstoneSide.SIDE).outlineShape(world.user, world, POS).max(Y_AXIS));
		assertSame(wire.outlineShape(world.user, world, POS), wire.withProperty(POWER, 15).outlineShape(world.user, world, POS));
	}

	@Test
	void gatesFencesAndSnowHaveDifferentWalkingAndSelectionHeights() {
		BlockState gate = world.state(Material.OAK_FENCE_GATE).withProperty(IN_WALL, true);
		assertEquals(13.0 / 16, gate.outlineShape(world.user, world, POS).max(Y_AXIS));
		assertEquals(1.5, gate.collisionShape(world.user, world, POS).max(Y_AXIS));
		assertTrue(gate.withProperty(OPEN, true).collisionShape(world.user, world, POS).isEmpty());
		BlockState fence = world.state(Material.OAK_FENCE).withProperty(SOUTH, true);
		assertEquals(1.0, fence.outlineShape(world.user, world, POS).max(Y_AXIS));
		assertTrue(fence.collisionShape(world.user, world, POS).strictlyInside(0.5, 1.3, 0.9));

		BlockState snow = world.state(Material.SNOW);
		assertTrue(snow.collisionShape(world.user, world, POS).isEmpty());
		for (int count = 2; count <= 8; count++) {
			BlockState layered = snow.withProperty(LAYERS, count);
			assertEquals(count / 8.0, layered.outlineShape(world.user, world, POS).max(Y_AXIS));
			assertEquals((count - 1) / 8.0, layered.collisionShape(world.user, world, POS).max(Y_AXIS));
		}
	}

	@Test
	void hollowContainersAndLecternsKeepTheirSeparateCollisionGeometry() {
		BlockState cauldron = world.state(Material.CAULDRON);
		BlockShape shape = cauldron.collisionShape(world.user, world, POS);
		assertFalse(shape.strictlyInside(0.5, 0.1, 0.5));
		assertTrue(shape.strictlyInside(0.5, 0.22, 0.5));
		assertFalse(shape.strictlyInside(0.5, 0.5, 0.5));
		assertTrue(shape.strictlyInside(0.05, 0.1, 0.05));
		assertSame(shape, world.state(Material.LAVA_CAULDRON).outlineShape(world.user, world, POS));

		BlockState full = world.state(Material.COMPOSTER).withProperty(LEVEL_COMPOSTER, 8);
		assertTrue(full.outlineShape(world.user, world, POS).strictlyInside(0.5, 0.8, 0.5));
		assertFalse(full.collisionShape(world.user, world, POS).strictlyInside(0.5, 0.8, 0.5));
		BlockState lectern = world.state(Material.LECTERN);
		assertEquals(18.0 / 16, lectern.outlineShape(world.user, world, POS).max(Y_AXIS));
		assertEquals(14.0 / 16, lectern.collisionShape(world.user, world, POS).max(Y_AXIS));
	}
}

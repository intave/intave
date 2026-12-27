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
import de.jpx3.intave.block.tick.ShulkerBox;
import de.jpx3.intave.block.tick.piston.PistonMovement;
import de.jpx3.intave.block.tick.piston.PistonTick;
import de.jpx3.intave.check.movement.environment.MockSimulationEnvironment;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static de.jpx3.intave.block.state.property.BlockStateProperties.BOTTOM;
import static de.jpx3.intave.block.state.property.BlockStateProperties.STABILITY_DISTANCE;
import static de.jpx3.intave.share.Direction.Axis.X_AXIS;
import static de.jpx3.intave.share.Direction.Axis.Y_AXIS;
import static org.junit.jupiter.api.Assertions.*;

final class BlockShapeContextTest {
	private static final BlockPosition POS = new BlockPosition(9, 43, -17);
	private final BlockShapeWorld world = new BlockShapeWorld(Blocks.LATEST_PROTOCOL);
	private final User user = world.user;

	@Test
	void aRayAndAFallingBoxCanEnterTheCauldronButStopAtItsFloor() {
		BlockState cauldron = world.state(Material.CAULDRON);
		BlockShape outline = cauldron.outlineShape(user, world, POS).contextualized(POS);
		BlockShape collision = cauldron.collisionShape(user, world, POS).contextualized(POS);
		double x = POS.getX() + 0.5;
		double y = POS.getY();
		double z = POS.getZ() + 0.5;
		Position from = new Position(x, y + 2, z);
		assertNull(outline.clip(from, new Position(x, y + 0.5, z), POS, false));
		assertEquals(new Position(x, y + 0.25, z),
			outline.clip(from, new Position(x, y, z), POS, false).hitVec.toPosition());

		BoundingBox inside = BoundingBox.fromBounds(x - 0.2, y + 1.5, z - 0.2, x + 0.2, y + 2, z + 0.2);
		BoundingBox acrossRim = BoundingBox.fromBounds(x - 0.5, y + 1.5, z - 0.2, x + 0.5, y + 2, z + 0.2);
		assertEquals(-1.25, collision.allowedOffset(Y_AXIS, inside, -2.0));
		assertEquals(-0.5, collision.allowedOffset(Y_AXIS, acrossRim, -2.0));
	}

	@Test
	void twoUsersSeeDifferentShapesForTheSameStateInTheSameWorld() {
		BlockState hopper = world.state(Material.HOPPER);
		User legacy = BlockShapeWorld.user(47);
		MockSimulationEnvironment simulation = new MockSimulationEnvironment(user);
		assertFalse(hopper.outlineShape(user, world, POS).isCubic());
		assertTrue(hopper.outlineShape(legacy, world, POS).isCubic());
		assertFalse(hopper.collisionShape(legacy, world, POS).isCubic());
		assertTrue(hopper.collisionShape(legacy, world, POS, simulation).strictlyInside(0.1, 0.1, 0.1));
		assertFalse(hopper.collisionShape(user, world, POS, simulation).strictlyInside(0.1, 0.1, 0.1));
	}

	@Test
	void scaffoldingSeparatesTheFrameFromTheBottomAndAllowsDescending() {
		BlockState scaffold = world.state(Material.SCAFFOLDING).withProperty(BOTTOM, true).withProperty(STABILITY_DISTANCE, 1);
		MockSimulationEnvironment simulation = new MockSimulationEnvironment();
		BlockShape frame = scaffold.collisionShape(user, world, POS);
		assertTrue(frame.strictlyInside(0.05, 0.5, 0.05));
		assertFalse(frame.strictlyInside(0.5, 0.05, 0.5));
		assertTrue(scaffold.outlineShape(user, world, POS).strictlyInside(0.5, 0.05, 0.5));

		simulation.setPositionY(POS.getY() + 1);
		assertSame(frame, scaffold.collisionShape(user, world, POS, simulation));
		simulation.setSneaking(true);
		assertEquals(2.0 / 16, scaffold.collisionShape(user, world, POS, simulation).max(Y_AXIS));
		assertTrue(scaffold.withProperty(BOTTOM, false).collisionShape(user, world, POS, simulation).isEmpty());
		simulation.setSneaking(false);
		simulation.setPositionY(POS.getY() + 0.5);
		assertEquals(2.0 / 16, scaffold.collisionShape(user, world, POS, simulation).max(Y_AXIS));
		assertTrue(scaffold.withProperty(STABILITY_DISTANCE, 0).collisionShape(user, world, POS, simulation).isEmpty());
		simulation.setPositionY(POS.getY() - 0.5);
		assertTrue(scaffold.collisionShape(user, world, POS, simulation).isEmpty());
	}

	@Test
	void holdingTheMatchingItemOnlyChangesTheOutline() {
		BlockState light = world.state(Material.LIGHT);
		BlockState scaffold = world.state(Material.SCAFFOLDING);
		assertTrue(light.outlineShape(user, world, POS).isEmpty());
		equip(user, EquipmentSlot.MAIN_HAND, "light");
		assertTrue(light.outlineShape(user, world, POS).isCubic());
		assertTrue(light.collisionShape(user, world, POS).isEmpty());
		BlockShape frame = scaffold.outlineShape(user, world, POS);
		assertFalse(frame.isCubic());
		equip(user, EquipmentSlot.MAIN_HAND, "scaffolding");
		assertTrue(scaffold.outlineShape(user, world, POS).isCubic());
		assertSame(frame, scaffold.collisionShape(user, world, POS));
		assertTrue(light.outlineShape(user, world, POS).isEmpty());
	}

	@Test
	void powderSnowUsesFallDistanceBootsAndSneaking() {
		MockSimulationEnvironment simulation = new MockSimulationEnvironment();
		simulation.setVerifiedPositionY(POS.getY() + 1);
		BlockState snow = world.state(Material.POWDER_SNOW);
		assertTrue(snow.outlineShape(user, world, POS).isCubic());
		assertTrue(snow.collisionShape(user, world, POS, simulation).isEmpty());
		equip(user, EquipmentSlot.FEET, "leather_boots");
		assertTrue(snow.collisionShape(user, world, POS, simulation).isCubic());
		simulation.setSneaking(true);
		assertTrue(snow.collisionShape(user, world, POS, simulation).isEmpty());
		simulation.addFallDistance(2.5);
		assertTrue(snow.collisionShape(user, world, POS, simulation).isEmpty());
		simulation.addFallDistance(0.01);
		assertEquals((double) 0.9F, snow.collisionShape(user, world, POS, simulation).max(Y_AXIS));
	}

	@Test
	void shulkerExpansionStaysLocalToTheTrackedBox() {
		BlockState shulker = world.state(Material.SHULKER_BOX);
		MockSimulationEnvironment simulation = new MockSimulationEnvironment();
		simulation.setShulkerBoxes(Map.of(POS, ShulkerBox.closing(Direction.EAST)));
		assertEquals(1.5, shulker.outlineShape(user, world, POS, simulation).max(X_AXIS));
		assertEquals(1.5, shulker.collisionShape(user, world, POS, simulation).max(X_AXIS));
		assertTrue(shulker.collisionShape(user, world, POS.east(), simulation).isCubic());
		assertTrue(shulker.outlineShape(user, world, POS).isCubic());
	}

	@Test
	void movingPistonsNormalizeTheTrackedWorldShapeExactlyOnce() {
		BlockState moving = world.state(Material.MOVING_PISTON);
		PistonTick tick = PistonTick.EMPTY.start(new PistonMovement(POS, Direction.EAST, true, List.of()));
		Position position = new Position(POS.getX(), POS.getY(), POS.getZ());
		SimulationEnvironment simulation = new MockSimulationEnvironment().mutableViewBeforePush(position, null, tick);
		BlockPosition destination = POS.east();
		assertTrue(moving.outlineShape(user, world, destination).isEmpty());
		assertTrue(moving.collisionShape(user, world, destination).isEmpty());
		BlockShape local = moving.collisionShape(user, world, destination, simulation);
		assertEquals(-1.0, local.min(X_AXIS));
		assertEquals(0.0, local.max(X_AXIS));
		assertEquals(POS.getX(), local.contextualized(destination).min(X_AXIS));
	}

	private static void equip(User user, EquipmentSlot slot, String item) {
		ItemStack stack = new ItemStack(MinecraftKey.withDefaultNamespace(item), 1, user.protocolVersion());
		user.meta().inventory().playerInventory().restoreContents(Map.of(slot.inventorySlot(0), stack));
	}
}

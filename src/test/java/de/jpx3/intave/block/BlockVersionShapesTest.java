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
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.MockSimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.RailShape;
import de.jpx3.intave.share.RedstoneSide;
import de.jpx3.intave.share.SlabType;
import de.jpx3.intave.share.WallSide;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.share.Axis.*;
import static de.jpx3.intave.version.ProtocolVersions.*;
import static org.junit.jupiter.api.Assertions.*;

final class BlockVersionShapesTest {
	private static final BlockPosition POS = new BlockPosition(-7, 64, 15);

	@Test
	void tripwireAndEndPortalsUseTheirOutlineForEntityContactSinceOneTwentyOneTwo() {
		for (int protocol : new int[]{VER_1_21, VER_1_21_2}) {
			BlockShapeWorld world = new BlockShapeWorld(protocol);
			MockSimulationEnvironment environment = new MockSimulationEnvironment(world.user);
			BlockState wire = world.state(Material.TRIPWIRE);
			for (BlockState state : new BlockState[]{wire, wire.withProperty(ATTACHED, true), world.state(Material.END_PORTAL)}) {
				BlockShape inside = state.block().entityInsideCollisionShape(state, world, POS, environment);
				if (protocol < VER_1_21_2) {
					assertTrue(inside.isCubic());
				} else {
					assertSame(state.outlineShape(world.user, world, POS), inside);
				}
			}
		}
	}

	@Test
	void filledCauldronsIncludeTheirWallsAndContentsSinceOneTwentyOneSix() {
		for (int protocol : new int[]{VER_1_21_5, VER_1_21_6}) {
			BlockShapeWorld world = new BlockShapeWorld(protocol);
			MockSimulationEnvironment environment = new MockSimulationEnvironment(world.user);
			for (Material type : new Material[]{Material.CAULDRON, Material.LAVA_CAULDRON, Material.POWDER_SNOW_CAULDRON, Material.WATER_CAULDRON}) {
				BlockState base = world.state(type);
				for (int level = base.property(LEVEL_CAULDRON) == null ? 3 : 1; level <= 3; level++) {
					BlockState state = base.property(LEVEL_CAULDRON) == null ? base : base.withProperty(LEVEL_CAULDRON, level);
					BlockShape inside = state.block().entityInsideCollisionShape(state, world, POS, environment);
					if (protocol < VER_1_21_6 || type == Material.CAULDRON) {
						assertTrue(inside.isCubic());
						continue;
					}
					double surface = (6 + 3 * level) / 16.0;
					assertTrue(inside.elementaryBoxes().stream().anyMatch(box -> box.strictlyInside(0.05, 0.97, 0.5)));
					assertTrue(inside.elementaryBoxes().stream().anyMatch(box -> box.strictlyInside(0.5, surface - 0.01, 0.5)));
					assertFalse(inside.elementaryBoxes().stream().anyMatch(box -> box.strictlyInside(0.5, surface + 0.01, 0.5)));
				}
			}
		}
	}

	@Test
	void tripwireUsesTheSuspendedBitUntilOneNine() {
		for (int protocol : new int[]{5, 47}) {
			BlockShapeWorld world = new BlockShapeWorld(protocol);
			for (int metadata = 0; metadata < 16; metadata++) {
				BlockState state = world.state(132 << 4 | metadata);
				BlockShape shape = state.outlineShape(world.user, world, POS);
				switch (metadata & 6) {
					case 2:
						assertEquals(0.5, shape.max(Y_AXIS));
						break;
					case 6:
						assertEquals(1.0 / 16, shape.min(Y_AXIS));
						assertEquals(2.5 / 16, shape.max(Y_AXIS));
						break;
					default:
						assertEquals(1.5 / 16, shape.max(Y_AXIS));
				}
			}
		}
		BlockShapeWorld later = new BlockShapeWorld(107);
		assertEquals(0.5, later.state(2112).outlineShape(later.user, later, POS).max(Y_AXIS));
	}

	@Test
	void metadataDoorReadsFacingAndOpenFromBelowAndHingeFromAbove() {
		BlockShapeWorld world = new BlockShapeWorld(335);
		BlockState lower = world.state(1028);
		BlockState upper = world.state(1033);
		world.set(POS, lower);
		world.set(POS.up(), upper);
		BlockShape right = lower.outlineShape(world.user, world, POS);
		assertEquals(13.0 / 16, right.min(Z_AXIS));
		assertSame(right, upper.collisionShape(world.user, world, POS.up()));
		world.set(POS.up(), world.state(1032));
		assertEquals(3.0 / 16, lower.outlineShape(world.user, world, POS).max(Z_AXIS));
	}

	@Test
	void metadataStairsResolveCornersOnlyForTheMatchingHalf() {
		BlockShapeWorld world = new BlockShapeWorld(335);
		BlockState east = world.state(848);
		world.set(POS, east);
		assertTrue(east.outlineShape(world.user, world, POS).isCubic());
		assertTrue(east.collisionShape(world.user, world, POS).strictlyInside(0.75, 0.75, 0.75));
		world.set(POS.east(), world.state(851));
		assertTrue(east.collisionShape(world.user, world, POS).strictlyInside(0.75, 0.75, 0.25));
		assertFalse(east.collisionShape(world.user, world, POS).strictlyInside(0.75, 0.75, 0.75));
		world.set(POS.east(), world.state(855));
		assertTrue(east.collisionShape(world.user, world, POS).strictlyInside(0.75, 0.75, 0.75));
	}

	@Test
	void metadataPanesFencesGatesAndChestsFollowTheirNeighbors() {
		BlockShapeWorld old = new BlockShapeWorld(47);
		BlockState pane = old.state(Material.GLASS_PANE);
		assertTrue(pane.outlineShape(old.user, old, POS).isCubic());
		BlockShape cross = pane.collisionShape(old.user, old, POS);
		assertTrue(cross.strictlyInside(0.5, 0.5, 0.1));
		assertFalse(cross.strictlyInside(0.1, 0.5, 0.1));
		old.set(POS.north(), old.state(Material.STONE));
		assertEquals(0.5, pane.collisionShape(old.user, old, POS).max(Z_AXIS));

		BlockShapeWorld world = new BlockShapeWorld(335);
		BlockState fence = world.state(Material.OAK_FENCE);
		world.set(POS.north(), world.state(Material.SPRUCE_FENCE));
		world.set(POS.east(), world.state(Material.NETHER_BRICK_FENCE));
		assertEquals(0.0, fence.collisionShape(world.user, world, POS).min(Z_AXIS));
		assertEquals(10.0 / 16, fence.collisionShape(world.user, world, POS).max(X_AXIS));
		world.set(POS.east(), world.state(Material.COBBLESTONE_WALL));
		assertEquals(13.0 / 16, world.state(1712).outlineShape(world.user, world, POS).max(Y_AXIS));
		world.set(POS.east(), world.state(Material.CHEST));
		assertEquals(1.0, world.state(Material.CHEST).outlineShape(world.user, world, POS).max(X_AXIS));
	}

	@Test
	void connectedLegacyOutlinesTranslateToTheQueriedCell() {
		BlockShapeWorld world = new BlockShapeWorld(335);
		for (Material material : new Material[]{Material.OAK_FENCE, Material.GLASS_PANE, Material.CHORUS_PLANT}) {
			BlockState center = world.state(material);
			world.set(POS.north(), center);
			world.set(POS.east(), center);
			BlockShape outline = center.outlineShape(world.user, world, POS);
			assertSame(outline, center.outlineShape(world.user, world, POS));
			assertEquals(POS.getZ(), outline.toWorldSpace(POS).min(Z_AXIS));
			assertEquals(POS.getX() + 1, outline.toWorldSpace(POS).max(X_AXIS));
			assertTrue(outline.strictlyInside(0.9, 0.5, 0.1));
			assertFalse(center.collisionShape(world.user, world, POS).strictlyInside(0.9, 0.5, 0.1));
		}
	}

	@Test
	void legacyAirAndUnattachedEarlyVinesHaveNoSelectableVolume() {
		for (int protocol : new int[]{5, 47, 107, 210, 315, 335}) {
			BlockShapeWorld world = new BlockShapeWorld(protocol);
			BlockState air = world.state(Material.AIR);
			assertTrue(air.outlineShape(world.user, world, POS).isEmpty());
			assertTrue(air.collisionShape(world.user, world, POS).isEmpty());
		}
		BlockShapeWorld world = new BlockShapeWorld(5);
		BlockState vine = world.state(1696);
		assertTrue(vine.outlineShape(world.user, world, POS).isEmpty());
		world.set(POS.up(), world.state(Material.STONE));
		assertEquals(15.0 / 16, vine.outlineShape(world.user, world, POS).min(Y_AXIS));
	}

	@Test
	void earlyVinesOnlyAttachToTheCeilingWithoutASide() {
		BlockShapeWorld old = new BlockShapeWorld(47);
		old.set(POS.up(), old.state(Material.STONE));
		assertEquals(15.0 / 16, old.state(1696).outlineShape(old.user, old, POS).min(Y_AXIS));
		assertEquals(15.0 / 16, old.state(1697).outlineShape(old.user, old, POS).min(Z_AXIS));
		BlockShapeWorld newer = new BlockShapeWorld(107);
		newer.set(POS.up(), newer.state(Material.STONE));
		assertTrue(newer.state(1697).outlineShape(newer.user, newer, POS).isCubic());
	}

	@Test
	void panesAndFencesUseTheSupportRulesOfTheirOwnVersion() {
		BlockShapeWorld old = new BlockShapeWorld(315);
		BlockShapeWorld later = new BlockShapeWorld(335);
		old.set(POS.east(), old.state(Material.OAK_LEAVES));
		later.set(POS.east(), later.state(Material.OAK_LEAVES));
		assertEquals(1.0, old.state(Material.IRON_BARS).outlineShape(old.user, old, POS).max(X_AXIS));
		assertEquals(9.0 / 16, later.state(Material.IRON_BARS).outlineShape(later.user, later, POS).max(X_AXIS));
		assertEquals(10.0 / 16, old.state(Material.OAK_FENCE).outlineShape(old.user, old, POS).max(X_AXIS));
		old.set(POS.east(), old.state(Material.SOUL_SAND));
		assertEquals(1.0, old.state(Material.OAK_FENCE).outlineShape(old.user, old, POS).max(X_AXIS));
		old.set(POS.east(), old.state(Material.GLASS));
		assertEquals(10.0 / 16, old.state(Material.OAK_FENCE).outlineShape(old.user, old, POS).max(X_AXIS));
		assertEquals(1.0, old.state(Material.IRON_BARS).outlineShape(old.user, old, POS).max(X_AXIS));
	}

	@Test
	void wallsUseNeighborsThenBooleanArmsThenWallSides() {
		BlockShapeWorld old = new BlockShapeWorld(47);
		old.set(POS.north(), old.state(Material.STONE));
		old.set(POS.south(), old.state(Material.STONE));
		BlockState straight = old.state(Material.COBBLESTONE_WALL);
		assertEquals(13.0 / 16, straight.outlineShape(old.user, old, POS).max(Y_AXIS));
		assertEquals(1.5, straight.collisionShape(old.user, old, POS).max(Y_AXIS));

		BlockShapeWorld flattened = new BlockShapeWorld(573);
		BlockState low = flattened.state(Material.COBBLESTONE_WALL).withProperty(NORTH, true).withProperty(UP, false);
		assertEquals(14.0 / 16, low.outlineShape(flattened.user, flattened, POS).max(Y_AXIS));
		assertEquals(1.5, low.collisionShape(flattened.user, flattened, POS).max(Y_AXIS));

		BlockShapeWorld modern = new BlockShapeWorld(735);
		BlockState tall = modern.state(Material.COBBLESTONE_WALL)
			.withProperty(NORTH_WALL, WallSide.TALL).withProperty(UP, false);
		assertEquals(1.0, tall.outlineShape(modern.user, modern, POS).max(Y_AXIS));
		assertEquals(1.5, tall.collisionShape(modern.user, modern, POS).max(Y_AXIS));
	}

	@Test
	void metadataWireCanClimbTopSlabsAndPassDownBesideGlass() {
		BlockShapeWorld world = new BlockShapeWorld(335);
		BlockState wire = world.state(Material.REDSTONE_WIRE);
		BlockState slab = world.state(Material.OAK_SLAB);
		BlockState stone = world.state(Material.STONE);
		BlockState glass = world.state(Material.GLASS);
		BlockPosition east = POS.east();
		world.set(east.up(), wire);
		world.set(east, slab.withProperty(SLAB_TYPE, SlabType.BOTTOM));
		assertEquals(13.0 / 16, wire.outlineShape(world.user, world, POS).max(X_AXIS));
		world.set(east, slab.withProperty(SLAB_TYPE, SlabType.TOP));
		assertEquals(1.0, wire.outlineShape(world.user, world, POS).max(X_AXIS));
		world.set(POS.up(), stone);
		assertEquals(13.0 / 16, wire.outlineShape(world.user, world, POS).max(X_AXIS));
		world.set(POS.up(), glass);
		assertEquals(1.0, wire.outlineShape(world.user, world, POS).max(X_AXIS));

		world.set(east.up(), world.state(Material.AIR));
		world.set(east.down(), wire);
		world.set(east, glass);
		assertEquals(1.0, wire.outlineShape(world.user, world, POS).max(X_AXIS));
		world.set(east, stone);
		assertEquals(13.0 / 16, wire.outlineShape(world.user, world, POS).max(X_AXIS));
	}

	@Test
	void snowSupportForClimbingWireChangedInOneEleven() {
		for (int protocol : new int[]{107, 210, 315, 335}) {
			BlockShapeWorld world = new BlockShapeWorld(protocol);
			BlockState wire = world.state(Material.REDSTONE_WIRE);
			world.set(POS.east().up(), wire);
			for (int layers : new int[]{7, 8}) {
				world.set(POS.east(), world.state(Material.SNOW).withProperty(LAYERS, layers));
				boolean connects = layers == (protocol < 315 ? 7 : 8);
				assertEquals(connects ? 1.0 : 13.0 / 16, wire.outlineShape(world.user, world, POS).max(X_AXIS));
			}
		}
	}

	@Test
	void oneWireStateChangesShapeWhenTheProtocolChanges() {
		BlockShapeWorld old = new BlockShapeWorld(573);
		BlockShapeWorld modern = new BlockShapeWorld(735);
		BlockState wire = old.state(Material.REDSTONE_WIRE).withProperty(NORTH_REDSTONE, RedstoneSide.UP);
		assertSame(wire, modern.state(Material.REDSTONE_WIRE).withProperty(NORTH_REDSTONE, RedstoneSide.UP));
		assertEquals(1.0 / 16, wire.outlineShape(old.user, old, POS).max(Y_AXIS));
		assertEquals(1.0, wire.outlineShape(old.user, old, POS).max(Z_AXIS));
		assertEquals(1.0, wire.outlineShape(modern.user, modern, POS).max(Y_AXIS));
		assertEquals(13.0 / 16, wire.outlineShape(modern.user, modern, POS).max(Z_AXIS));
	}

	@Test
	void inheritedLegacyAndFlattenedShapesChangeAtTheRightBoundaries() {
		BlockShapeWorld earliest = new BlockShapeWorld(5);
		BlockShapeWorld old = new BlockShapeWorld(47);
		BlockShapeWorld aquatic = new BlockShapeWorld(393);
		BlockShapeWorld village = new BlockShapeWorld(477);
		assertEquals(7.0 / 16, earliest.state(Material.CAKE).collisionShape(earliest.user, earliest, POS).max(Y_AXIS));
		assertEquals(0.5, old.state(Material.CAKE).collisionShape(old.user, old, POS).max(Y_AXIS));
		assertEquals(0.25 / 16, old.state(Material.LILY_PAD).collisionShape(old.user, old, POS).max(Y_AXIS));
		assertEquals(1.5 / 16, old.state(2112).outlineShape(old.user, old, POS).max(Y_AXIS));
		assertEquals(0.5, old.state(2114).outlineShape(old.user, old, POS).max(Y_AXIS));
		assertEquals(8.0 / 9, aquatic.state(Material.WATER).outlineShape(aquatic.user, aquatic, POS).max(Y_AXIS), 1.0E-6);
		assertTrue(village.state(Material.WATER).outlineShape(village.user, village, POS).isEmpty());
		assertTrue(aquatic.state(Material.CAULDRON).collisionShape(aquatic.user, aquatic, POS).strictlyInside(0.5, 0.1, 0.5));
		assertFalse(village.state(Material.CAULDRON).collisionShape(village.user, village, POS).strictlyInside(0.5, 0.1, 0.5));
	}

	@Test
	void aquaticLiquidOutlinesReachTheMatchingFluidAbove() {
		BlockShapeWorld world = new BlockShapeWorld(393);
		BlockState water = world.state(Material.WATER).withProperty(LEVEL, 6);
		BlockState lava = world.state(Material.LAVA);
		assertEquals(2.0 / 9, water.outlineShape(world.user, world, POS).max(Y_AXIS), 1.0E-6);
		for (Material material : new Material[]{Material.WATER, Material.KELP, Material.BUBBLE_COLUMN,
			Material.SEAGRASS, Material.TUBE_CORAL, Material.CONDUIT}) {
			world.set(POS.up(), world.state(material));
			assertTrue(water.outlineShape(world.user, world, POS).isCubic(), material::name);
			assertFalse(lava.outlineShape(world.user, world, POS).isCubic(), material::name);
		}
		world.set(POS.up(), lava);
		assertTrue(lava.outlineShape(world.user, world, POS).isCubic());
		assertFalse(water.outlineShape(world.user, world, POS).isCubic());

		BlockShapeWorld later = new BlockShapeWorld(401);
		for (Material material : new Material[]{Material.OAK_SLAB, Material.CONDUIT, Material.TUBE_CORAL}) {
			later.set(POS.up(), later.state(material).withProperty(WATERLOGGED, true));
			assertTrue(water.outlineShape(later.user, later, POS).isCubic());
			later.set(POS.up(), later.state(material).withProperty(WATERLOGGED, false));
			assertFalse(water.outlineShape(later.user, later, POS).isCubic());
		}
	}

	@Test
	void ascendingRailsKeepTheirVersionSpecificSelectionHeight() {
		int[] protocols = {47, 107, 210, 315, 393, 778};
		double[] heights = {10, 2.5, 16, 8, 8, 8};
		for (int i = 0; i < protocols.length; i++) {
			BlockShapeWorld world = new BlockShapeWorld(protocols[i]);
			BlockState rail = world.state(Material.RAIL).withProperty(RAIL_SHAPE, RailShape.ASCENDING_EAST);
			assertEquals(heights[i] / 16, rail.outlineShape(world.user, world, POS).max(Y_AXIS));
			assertTrue(rail.collisionShape(world.user, world, POS).isEmpty());
		}
	}
}

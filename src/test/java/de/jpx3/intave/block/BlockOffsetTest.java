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

import de.jpx3.intave.block.shape.BlockClip;
import de.jpx3.intave.block.shape.BlockRaytrace;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.shape.ShiftedBlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.Axis;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.world.World;
import it.unimi.dsi.fastutil.doubles.DoubleOpenHashSet;
import it.unimi.dsi.fastutil.doubles.DoubleSet;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.share.Axis.*;
import static de.jpx3.intave.share.BoundingBox.originFromX16;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_16_4;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_17;
import static org.junit.jupiter.api.Assertions.*;

final class BlockOffsetTest {
	private static final User USER = BlockShapeWorld.user(Blocks.LATEST_PROTOCOL);
	private static final World WORLD = (x, y, z) -> fail("Offsets do not need neighboring blocks");
	private static final BlockPosition ORIGIN = new BlockPosition(0, 0, 0);

	@Test
	void blocksChooseWhenToApplyTheirOffset() {
		BlockProperties.Builder builder = BlockProperties.builder();
		BlockProperties plain = builder.build();
		BlockProperties shifted = builder.offsetType(OffsetType.XZ).build();
		assertSame(OffsetType.NONE, plain.offsetType());
		assertSame(RawVector3d.ZERO, plain.offsetAt(ORIGIN));
		BlockShape unshifted = new ShiftedBlockShape(BlockShapes.originCube(), plain);
		assertEquals(BlockShapes.cubeAt(7, 64, -3).outline(), unshifted.toWorldSpace(7, 64, -3).outline());
		assertTrue(new ShiftedBlockShape(BlockShapes.emptyShape(), shifted).toWorldSpace(ORIGIN).isEmpty());

		BlockState state = new UnregisteredBlock(Material.STONE, shifted).defaultBlockState();
		assertSame(BlockShapes.originCube(), state.outlineShape(USER, WORLD, ORIGIN));
		assertSame(BlockShapes.originCube(), state.collisionShape(USER, WORLD, ORIGIN));
		assertEquals(-0.25D, state.getOffset(USER, ORIGIN).x());
	}

	@Test
	void flowersUseTheViewingUsersProtocolForBothOffsetAndOutline() {
		BlockState flower = Blocks.get(Material.DANDELION).defaultBlockState();
		User beforeOffsets = BlockShapeWorld.user(210);
		User withOffsets = BlockShapeWorld.user(315);
		assertSame(RawVector3d.ZERO, flower.getOffset(beforeOffsets, ORIGIN));
		assertEquals(-0.25, flower.getOffset(withOffsets, ORIGIN).x());
		BlockShape fixed = flower.outlineShape(beforeOffsets, WORLD, ORIGIN).toWorldSpace(ORIGIN);
		BlockShape shifted = flower.outlineShape(withOffsets, WORLD, ORIGIN).toWorldSpace(ORIGIN);
		assertEquals(fixed.min(X_AXIS) - 0.25, shifted.min(X_AXIS));
	}

	@Test
	void horizontalOffsetsAreClampedAndReusedAcrossHeights() {
		BlockProperties properties = BlockProperties.builder()
			.offsetType(OffsetType.XZ)
			.maxHorizontalOffset(0.125F)
			.build();
		BlockState state = new UnregisteredBlock(Material.POINTED_DRIPSTONE, properties).defaultBlockState();
		BlockPosition position = new BlockPosition(7, 64, -3);
		RawVector3d offset = state.getOffset(USER, position);
		assertEquals(5 / 15.0F * 0.5D - 0.25D, offset.x());
		assertEquals(0.0D, offset.y());
		assertEquals(-0.125D, offset.z());
		assertSame(offset, state.getOffset(USER, new BlockPosition(7, -22, -3)));
	}

	@Test
	void plantVerticalOffsetsMatchTheBlockAndProtocolPrecision() {
		BlockShapeWorld legacy = new BlockShapeWorld(VER_1_16_4);
		BlockShapeWorld modern = new BlockShapeWorld(VER_1_17);
		for (Material plant : new Material[]{Material.SHORT_GRASS, Material.FERN}) {
			assertEquals(-0.2D, legacy.state(plant).getOffset(legacy.user, ORIGIN).y());
			assertEquals(-(double) 0.2F, modern.state(plant).getOffset(modern.user, ORIGIN).y());
		}
		assertEquals(-(double) 0.1F, modern.state(Material.SMALL_DRIPLEAF).getOffset(modern.user, ORIGIN).y());
	}

	@Test
	void verticalOffsetsUseTheirOwnCacheKeyAndIgnoreBlockHeight() {
		BlockProperties properties = BlockProperties.builder().offsetType(OffsetType.XYZ).build();
		BlockState state = new UnregisteredBlock(Material.SHORT_GRASS, properties).defaultBlockState();
		RawVector3d lowered = state.getOffset(USER, ORIGIN);
		assertEquals(-0.25D, lowered.x());
		assertEquals(-(double) 0.2F, lowered.y());
		assertEquals(-0.25D, lowered.z());
		assertSame(lowered, state.getOffset(USER, new BlockPosition(0, 80, 0)));

		// These coordinates have the same horizontal keys as the origin but the opposite vertical extreme.
		RawVector3d level = state.getOffset(USER, new BlockPosition(-70, 0, 77));
		assertEquals(lowered.x(), level.x());
		assertEquals(0.0D, level.y());
		assertEquals(lowered.z(), level.z());
		assertSame(lowered, state.getOffset(USER, ORIGIN));

		BlockShape shape = new ShiftedBlockShape(BlockShapes.originCube(), properties);
		assertEquals(lowered.y(), shape.toWorldSpace(ORIGIN).min(Y_AXIS));
		assertEquals(level.y(), shape.toWorldSpace(-70, 0, 77).min(Y_AXIS));
		assertEquals(80 + lowered.y(), shape.toWorldSpace(0, 80, 0).min(Y_AXIS));

		RawVector3d middle = state.getOffset(USER, new BlockPosition(1, 0, 1));
		assertEquals((11 / 15.0F - 1.0D) * 0.2F, middle.y());
	}

	@Test
	void shiftedShapesReuseTheOffsetIndexAndRespectItsHorizontalLimit() {
		BlockProperties wide = BlockProperties.builder().offsetType(OffsetType.XZ).build();
		BlockProperties narrow = BlockProperties.builder().offsetType(OffsetType.XZ).maxHorizontalOffset(0.125F).build();
		BlockShape shape = originFromX16(0, 0, 0, 8, 8, 8);
		BlockShape wideShape = new ShiftedBlockShape(shape, wide);
		BlockShape narrowShape = new ShiftedBlockShape(shape, narrow);
		assertSame(wide.offsetAt(ORIGIN), wide.offsetAt(-70, 77));
		assertEquals(-0.25D, wideShape.toWorldSpace(ORIGIN).min(X_AXIS));
		assertEquals(-70.25D, wideShape.toWorldSpace(-70, 32, 77).min(X_AXIS));
		assertEquals(-0.125D, narrowShape.toWorldSpace(ORIGIN).min(X_AXIS));
	}

	@Test
	void toWorldSpaceAppliesOffsetsOnceAndToLocalSpaceRestoresTheBase() {
		BlockProperties properties = BlockProperties.builder().offsetType(OffsetType.XZ).build();
		BlockShape base = originFromX16(5, 0, 5, 11, 16, 11);
		BlockShape local = new ShiftedBlockShape(base, properties);
		BlockPosition position = new BlockPosition(7, 64, -3);
		assertSame(local, local.toLocalSpace(position));
		assertEquals(base.outline(), local.outline());
		RawVector3d offset = properties.offsetAt(position);
		BlockShape world = local.toWorldSpace(position);
		assertSame(world, world.toWorldSpace(position));
		assertEquals(7 + base.min(X_AXIS) + offset.x(), world.min(X_AXIS));
		assertEquals(64 + base.min(Y_AXIS), world.min(Y_AXIS));
		assertEquals(-3 + base.max(Z_AXIS) + offset.z(), world.max(Z_AXIS));
		BlockShape restored = world.toLocalSpace(position);
		assertEquals(base.outline(), restored.outline());
		assertEquals(world.outline(), restored.toWorldSpace(position).outline());
		assertEquals(base.min(X_AXIS) - 0.25D, restored.toWorldSpace(ORIGIN).min(X_AXIS));
	}

	@Test
	void collisionsAndRayHitsUseTheShiftedGeometry() {
		MinecraftVersion.setCurrent(new MinecraftVersion("1.21.11"));
		BlockProperties properties = BlockProperties.builder().offsetType(OffsetType.XZ).build();
		BlockShape shape = new ShiftedBlockShape(originFromX16(5, 0, 5, 11, 16, 11), properties);
		BlockPosition position = new BlockPosition(0, 64, 0);
		BlockShape worldShape = shape.toWorldSpace(position);
		BoundingBox entity = BoundingBox.fromBounds(0.1, 66, 0.1, 0.2, 67, 0.2);
		assertEquals(-1.0D, worldShape.allowedOffset(Y_AXIS, entity, -3.0D));
		assertTrue(worldShape.strictlyInside(0.125, 64.5, 0.125));
		assertFalse(worldShape.strictlyInside(0.5, 64.5, 0.5));

		Position from = new Position(0.125, 66, 0.125);
		Position to = new Position(0.125, 63, 0.125);
		Position hit = new Position(0.125, 65, 0.125);
		assertEquals(hit, worldShape.clip(from, to, position, false).hitVec.toPosition());
		assertNull(worldShape.clip(new Position(0.5, 66, 0.5), new Position(0.5, 63, 0.5), position, false));
	}

	@Test
	void worldBoxesAreCreatedInTheResolvedCoordinateSpace() {
		BlockProperties properties = BlockProperties.builder().offsetType(OffsetType.XZ).build();
		BlockShape shape = new ShiftedBlockShape(BlockShapes.originCube(), properties);
		BlockShape shifted = shape.toWorldSpace(ORIGIN);
		assertFalse(shifted.isCubic());
		assertFalse(shifted.hasFullDownFace());
		assertFalse(shifted.outline().isLocalSpace());
		assertSame(shifted.elementaryBoxes(), shifted.elementaryBoxes());
		assertEquals(-0.25D, shifted.min(X_AXIS));
		assertEquals(0.75D, shifted.max(Z_AXIS));
		assertEquals(shifted.outline(), shifted.elementaryBoxes().get(0));
	}

	@Test
	void fixedOffsetsApplyToQueriesOnEveryAxis() {
		BlockShape shape = new ShiftedBlockShape(originFromX16(0, 0, 0, 8, 8, 8), 0.25, -0.125, 0.375);
		BoundingBox expected = BoundingBox.fromLocalBounds(0.25, -0.125, 0.375, 0.75, 0.375, 0.875);
		assertEquals(expected, shape.outline());
		assertTrue(shape.intersectsWith(BoundingBox.fromBounds(0.5, 0, 0.6, 1, 1, 1)));
		assertFalse(shape.intersectsWith(BoundingBox.fromBounds(0, 0, 0, 0.25, 0.25, 0.25)));
		assertFalse(shape.strictlyInside(0.25, 0, 0.5));
		assertTrue(shape.strictlyInside(0.5, 0, 0.5));
		for (Axis axis : Axis.values()) {
			assertEquals(expected.min(axis), shape.min(axis));
			assertEquals(expected.max(axis), shape.max(axis));
			DoubleSet coords = new DoubleOpenHashSet();
			shape.appendUnsortedCoordsTo(axis, coords);
			assertEquals(2, coords.size());
			assertTrue(coords.contains(expected.min(axis)));
			assertTrue(coords.contains(expected.max(axis)));
		}
	}

	@Test
	void rayQueriesPreserveHitDistanceAndRestoreTheSharedRay() {
		BlockShape shifted = new ShiftedBlockShape(BlockShapes.originCube(), 0.75, 0.25, -0.5);
		Position from = new Position(-1, 1.125, -0.25);
		Position to = new Position(3, 1.125, -0.25);
		assertEquals(BlockRaytrace.from(Direction.WEST, 1.75), shifted.raytrace(from, to));
		BlockClip ray = new BlockClip(from, to);
		assertFalse(shifted.clip(ray));
		assertEquals(new Position(0.75, 1.125, -0.25), ray.entryPosition());
		BoundingBox nearer = BoundingBox.fromBounds(0, 1, -0.5, 0.5, 1.5, 0);
		assertFalse(nearer.clip(ray));
		assertEquals(new Position(0, 1.125, -0.25), ray.entryPosition());
	}

	@Test
	void compoundShapesRetainTheirGapsAndBlockLocalCoordinates() {
		BlockProperties properties = BlockProperties.builder().offsetType(OffsetType.XZ).build();
		BlockShape shape = BlockShapes.merge(
			originFromX16(0, 0, 0, 4, 16, 16),
			originFromX16(12, 0, 0, 16, 16, 16)
		);
		BlockShape movable = new ShiftedBlockShape(shape, properties);
		BlockShape shifted = movable.toWorldSpace(ORIGIN);
		assertFalse(shifted.strictlyInside(0.25, 0.5, 0.25));
		assertFalse(shifted.intersectsWith(BoundingBox.fromBounds(0.125, 0, 0, 0.375, 1, 0.5)));
		DoubleSet coords = new DoubleOpenHashSet();
		coords.add(2.0);
		shifted.appendUnsortedCoordsTo(X_AXIS, coords);
		assertEquals(new DoubleOpenHashSet(new double[]{-0.25, 0, 0.5, 0.75, 2}), coords);
		assertEquals(2, shifted.elementaryBoxes().size());
		assertEquals(0.0D, shifted.elementaryBoxes().get(0).maxX);
		assertEquals(0.5D, shifted.elementaryBoxes().get(1).minX);
		assertEquals(10 + properties.offsetAt(10, 10).x(), movable.toWorldSpace(10, 64, 10).min(X_AXIS));
		assertEquals(0.0D, shape.min(X_AXIS));
	}
}

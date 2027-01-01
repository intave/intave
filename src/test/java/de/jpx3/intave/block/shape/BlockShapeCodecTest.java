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

package de.jpx3.intave.block.shape;

import de.jpx3.intave.block.BlockProperties;
import de.jpx3.intave.block.OffsetType;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

final class BlockShapeCodecTest {
	@Test
	void emptyShapeRoundTrips() {
		BlockShape decoded = roundTrip(BlockShapes.emptyShape());
		assertEquals(BlockShapes.emptyShape(), decoded);
		assertTrue(decoded.isEmpty());
		assertTrue(decoded.elementaryBoxes().isEmpty());
	}

	@Test
	void singleBoxRoundTrips() {
		BoundingBox box = BoundingBox.fromBounds(0.0, 0.0, 0.0, 0.5, 1.0, 0.5);
		BlockShape decoded = roundTrip(box);

		assertInstanceOf(BoundingBox.class, decoded);
		assertSameBoxes(box, decoded);
	}

	@Test
	void cubeShapeRoundTripsAsCubeShape() {
		BlockShape cube = BlockShapes.cubeAt(3, 4, 5);
		BlockShape decoded = roundTrip(cube);

		assertInstanceOf(CubeShape.class, decoded);
		assertSameBoxes(cube, decoded);
	}

	@Test
	void voxelShapeRoundTripsAsVoxelShape() {
		BlockShape voxelShape = VoxelShape.fromOriginBox(0.0, 0.0, 0.0, 0.5, 1.0, 0.5);
		BlockShape decoded = roundTrip(voxelShape);

		assertInstanceOf(VoxelShape.class, decoded);
		assertSameBoxes(voxelShape, decoded);
	}

	@Test
	void arrayShapeRoundTripsAsArrayShape() {
		BlockShape arrayShape = new ArrayBlockShape(
			BlockShapes.cubeAt(3, 4, 5),
			BoundingBox.fromBounds(0.0, 0.0, 0.0, 0.5, 1.0, 0.5)
		);
		BlockShape decoded = roundTrip(arrayShape);

		assertInstanceOf(ArrayBlockShape.class, decoded);
		assertSameBoxes(arrayShape, decoded);
	}

	@Test
	void mergedShapeRoundTripsAsMergeShape() {
		BlockShape merged = BlockShapes.optimizedMerge(
			BoundingBox.fromBounds(0.0, 0.0, 0.0, 0.5, 1.0, 0.5),
			BoundingBox.fromBounds(0.5, 0.0, 0.5, 1.0, 1.0, 1.0)
		);
		BlockShape decoded = roundTrip(merged);
		assertSameBoxes(merged, decoded);
	}

	@Test
	void shiftedCompoundShapeKeepsItsGaps() {
		BlockShape base = BlockShapes.merge(
			BoundingBox.originFromX16(0, 0, 0, 4, 16, 16),
			BoundingBox.originFromX16(12, 0, 0, 16, 16, 16)
		);
		BlockShape shape = new ShiftedBlockShape(base, -0.25, 0, 0.125);
		BlockShape decoded = roundTrip(shape);
		assertSameBoxes(shape, decoded);
		assertTrue(decoded.strictlyInside(-0.125, 0.5, 0.5));
		assertFalse(decoded.strictlyInside(0.25, 0.5, 0.5));
	}

	@Test
	void positionDependentOffsetsSurviveSerializationAndPlacementAtAnotherBlock() {
		BlockProperties properties = BlockProperties.builder()
			.offsetType(OffsetType.XYZ)
			.maxHorizontalOffset(0.125F)
			.build();
		BlockShape shape = new ShiftedBlockShape(BlockShapes.originCube(), properties);
		BlockShape decoded = roundTrip(shape);
		assertSameBoxes(shape.toWorldSpace(BlockPosition.ORIGIN), decoded.toWorldSpace(BlockPosition.ORIGIN));
		BlockPosition position = new BlockPosition(7, 64, -3);
		BlockShape world = roundTrip(decoded.toWorldSpace(position));
		assertSameBoxes(shape.toWorldSpace(position), world);
		assertSameBoxes(shape.toWorldSpace(BlockPosition.ORIGIN), world.toLocalSpace(position).toWorldSpace(BlockPosition.ORIGIN));
	}

	@Test
	void positionDependentOffsetsKeepTheirCustomVerticalRange() {
		BlockProperties properties = BlockProperties.builder().offsetType(OffsetType.XYZ).maxVerticalOffset(0.1F).build();
		BlockShape shape = new ShiftedBlockShape(BlockShapes.originCube(), properties);
		assertSameBoxes(shape.toWorldSpace(BlockPosition.ORIGIN), roundTrip(shape).toWorldSpace(BlockPosition.ORIGIN));
	}

	@Test
	void fixedOffsetsRoundTripInLocalAndWorldCoordinates() {
		BlockShape local = new ShiftedBlockShape(BlockShapes.originCube(), 0.125, -0.25, 0.375);
		BlockPosition position = new BlockPosition(-3, 64, 7);
		BlockShape decoded = roundTrip(local);
		assertInstanceOf(ShiftedBlockShape.class, decoded);
		assertTrue(decoded.outline().isLocalSpace());
		assertSameBoxes(local, decoded);

		BlockShape world = roundTrip(decoded.toWorldSpace(position));
		assertFalse(world.outline().isLocalSpace());
		assertSame(world, world.toWorldSpace(position));
		assertSameBoxes(local.toWorldSpace(position), world);
		assertSameBoxes(local, world.toLocalSpace(position));
	}

	@Test
	void jumboShapeRoundTripsAsJumboShape() {
		BlockShape shape = new MergeBlockShape(
			new ArrayBlockShape(
				IntStream.range(0, 10).mapToObj(_ -> BoundingBox.random()).toArray(BoundingBox[]::new)
			),
			new MergeBlockShape(
				BlockShapes.cubeAt(0, 1, 1),
				BlockShapes.cubeAt(0, 1, 2)
			)
		);
		BlockShape decoded = roundTrip(shape);
		assertInstanceOf(MergeBlockShape.class, decoded);
		assertSameBoxes(shape, decoded);
	}

	private static BlockShape roundTrip(
		BlockShape shape
	) {
		ByteBuf buffer = Unpooled.buffer();
		try {
			BlockShape.STREAM_CODEC.encode(buffer, shape);
			return BlockShape.STREAM_CODEC.decode(buffer);
		} finally {
			buffer.release();
		}
	}

	private static void assertSameBoxes(
		BlockShape expected, BlockShape actual
	) {
		assertEquals(expected.elementaryBoxes(), actual.elementaryBoxes());
	}
}

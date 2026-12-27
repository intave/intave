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
import de.jpx3.intave.check.movement.environment.MockSimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction.Axis;
import de.jpx3.intave.share.RawVector3d;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

final class BlockShapeCoverageTest {
	private static final BlockPosition POS = new BlockPosition(9, 43, -17);

	@TestFactory
	Stream<DynamicTest> everyRegisteredStateHasReusableLocalShapes() {
		return Blocks.supportedProtocolVersions().stream().map(protocol ->
			DynamicTest.dynamicTest("Protocol " + protocol, () -> checkProtocol(protocol))
		);
	}

	private void checkProtocol(int protocol) {
		BlockShapeWorld world = new BlockShapeWorld(protocol);
		BlockRegistry registry = Blocks.forProtocol(protocol);
		MockSimulationEnvironment simulation = new MockSimulationEnvironment();
		simulation.setPositionY(POS.getY() + 1);
		Set<BlockShape> checked = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Material material : Material.values()) {
			Block block = registry.get(material);
			if (block == null) {
				continue;
			}
			for (BlockState state : block.states()) {
				BlockShape outline = state.outlineShape(world.user, world, POS);
				BlockShape collision = state.collisionShape(world.user, world, POS);
				assertSame(outline, state.outlineShape(world.user, world, POS), material::name);
				assertSame(collision, state.collisionShape(world.user, world, POS), material::name);
				assertSame(outline, state.outlineShape(world.user, world, POS, simulation), material::name);
				assertSame(collision, state.collisionShape(world.user, world, POS, simulation), material::name);
				if (!block.properties(protocol).hasCollision() && !collision.isEmpty()) {
					// These blocks override the default collision shape even though the vanilla flag is off.
					assertTrue(block instanceof ScaffoldingBlock || block instanceof PitcherCropBlock
						|| block instanceof WallHangingSignBlock, material::name);
				}
				if (checked.add(outline)) {
					checkGeometry(state, world, outline);
				}
				if (checked.add(collision)) {
					checkGeometry(state, world, collision);
				}
			}
		}
	}

	private void checkGeometry(BlockState state, BlockShapeWorld world, BlockShape local) {
		if (local.isEmpty()) {
			return;
		}
		BlockShape placed = local.contextualized(POS);
		// Only some blocks apply their model offset to their shapes.
		Block block = state.block();
		boolean shifted = block instanceof FlowerBlock || block instanceof BambooBlock || block instanceof BambooSaplingBlock
			|| block instanceof MangrovePropaguleBlock || block instanceof PointedBlock;
		RawVector3d offset = shifted ? state.getOffset(world.user, POS) : RawVector3d.ZERO;
		for (Axis axis : Axis.values()) {
			double translation = axis.select(POS.getX(), POS.getY(), POS.getZ()) + axis.select(offset.x(), offset.y(), offset.z());
			assertTrue(local.min(axis) < local.max(axis), state.material()::name);
			assertEquals(local.min(axis) + translation, placed.min(axis), 1.0E-9, state.material()::name);
			assertEquals(local.max(axis) + translation, placed.max(axis), 1.0E-9, state.material()::name);
		}
		assertFalse(placed.elementaryBoxes().isEmpty(), state.material()::name);
		for (BoundingBox box : placed.elementaryBoxes()) {
			assertFalse(box.isEmpty(), state.material()::name);
			assertTrue(placed.strictlyInside(
				(box.minX + box.maxX) / 2, (box.minY + box.maxY) / 2, (box.minZ + box.maxZ) / 2
			), state.material()::name);
		}
	}
}

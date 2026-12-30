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

package de.jpx3.intave.check.movement.environment;

import de.jpx3.intave.block.tick.ShulkerBox;
import de.jpx3.intave.block.tick.piston.PistonSlimeMovement;
import de.jpx3.intave.check.movement.simulator.BoatStatus;
import de.jpx3.intave.share.*;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

final class ImmutableSimulationEnvironmentCopyTest {
	@Test
	void shulkerBoxesAreFrozenAndCopiedToTarget() {
		MockSimulationEnvironment source = new MockSimulationEnvironment();
		BlockPosition position = new BlockPosition(1, 2, 3);
		source.setShulkerBoxes(Collections.singletonMap(
			position, ShulkerBox.opening(Direction.SOUTH)
		));

		SimulationEnvironment copy = source.immutableCopy();
		source.setShulkerBoxes(Collections.emptyMap());

		assertEquals(Direction.SOUTH, copy.shulkerBoxAt(1, 2, 3).direction());
		assertThrows(UnsupportedOperationException.class, () -> copy.shulkerBoxes().clear());

		MockSimulationEnvironment target = new MockSimulationEnvironment();
		copy.commitTo(target);
		assertEquals(copy.shulkerBoxes(), target.shulkerBoxes());
	}

	@Test
	void pistonSlimeMovementsAreFrozenAndCopiedToTarget() {
		MockSimulationEnvironment source = new MockSimulationEnvironment();
		source.setPistonSlimeMovements(Collections.singletonList(
			new PistonSlimeMovement(
				Direction.SOUTH,
				Collections.singletonList(new BlockPosition(1, 2, 3)),
				4
			)
		));

		SimulationEnvironment copy = source.immutableCopy();
		source.setPistonSlimeMovements(Collections.emptyList());

		assertEquals(1, copy.pistonSlimeMovements().size());
		assertThrows(
			UnsupportedOperationException.class,
			() -> copy.pistonSlimeMovements().clear()
		);

		MockSimulationEnvironment target = new MockSimulationEnvironment();
		copy.commitTo(target);

		assertEquals(copy.pistonSlimeMovements(), target.pistonSlimeMovements());
	}

	@Test
	void postTickCandidatesAreFrozenAndCopiedToTarget() {
		MockSimulationEnvironment source = new MockSimulationEnvironment();
		Motion sharedMotion = new Motion(0.1, 0.2, 0.3);
		source.setPostTickMotionCandidates(Arrays.asList(
			new PostTickSimulation(sharedMotion, false),
			new PostTickSimulation(sharedMotion, true)
		));

		SimulationEnvironment copy = source.immutableCopy();
		sharedMotion.motionX = 9.0;
		source.clearPostTickMotionCandidates();
		Motion returnedMotion = copy.postTickMotionCandidates().get(0).motion();
		returnedMotion.motionX = 8.0;

		assertEquals(2, copy.postTickMotionCandidates().size());
		assertEquals(0.1, copy.postTickMotionCandidates().get(0).motion().motionX(), 0.0);
		assertFalse(copy.postTickMotionCandidates().get(0).priorSprinting());
		assertTrue(copy.postTickMotionCandidates().get(1).priorSprinting());
		assertThrows(
			UnsupportedOperationException.class,
			() -> copy.postTickMotionCandidates().clear()
		);

		MockSimulationEnvironment target = new MockSimulationEnvironment();
		copy.commitTo(target);

		assertEquals(2, target.postTickMotionCandidates().size());
		assertTrue(target.postTickMotionCandidates().get(1).priorSprinting());
	}

  @Test
  void swimmingStateIsFrozenAndCopiedToTarget() {
    MockSimulationEnvironment source = new MockSimulationEnvironment();
    source.setSwimming(true);

    SimulationEnvironment copy = source.immutableCopy();
    source.setSwimming(false);

    assertTrue(copy.isSwimming());
    assertThrows(UnsupportedOperationException.class, () -> copy.setSwimming(false));

    MockSimulationEnvironment target = new MockSimulationEnvironment();
    copy.commitTo(target);

    assertTrue(target.isSwimming());
  }

  @Test
  void flightTransitionStateIsFrozenAndCopiedToTarget() {
    MockSimulationEnvironment source = new MockSimulationEnvironment();
    source.setFlying(true);
    source.setFlyingDisablePending(true);

    SimulationEnvironment copy = source.immutableCopy();
    source.setFlying(false);
    source.setFlyingDisablePending(false);

    assertTrue(copy.flying());
    assertTrue(copy.flyingDisablePending());
    assertThrows(UnsupportedOperationException.class, () -> copy.setFlying(false));

    MockSimulationEnvironment target = new MockSimulationEnvironment();
    copy.commitTo(target);

    assertTrue(target.flying());
    assertTrue(target.flyingDisablePending());
  }

  @Test
  void boatStateIsFrozenAndCopiedToTarget() {
    MockSimulationEnvironment source = new MockSimulationEnvironment();
    source.setPreviousBoatStatus(BoatStatus.IN_AIR);
    source.setBoatStatus(BoatStatus.IN_WATER);
    source.setBoatGlide(0.6F);
    source.setBoatWaterLevel(12.5);

    SimulationEnvironment copy = source.immutableCopy();
    source.setBoatStatus(BoatStatus.ON_LAND);
    source.setBoatGlide(0.0F);

    assertEquals(BoatStatus.IN_AIR, copy.previousBoatStatus());
    assertEquals(BoatStatus.IN_WATER, copy.boatStatus());
    assertEquals(0.6F, copy.boatGlide(), 0.0F);
    assertEquals(12.5, copy.boatWaterLevel(), 0.0);
    assertThrows(UnsupportedOperationException.class, () -> copy.setBoatStatus(BoatStatus.IN_AIR));

    MockSimulationEnvironment target = new MockSimulationEnvironment();
    copy.commitTo(target);

    assertEquals(BoatStatus.IN_AIR, target.previousBoatStatus());
    assertEquals(BoatStatus.IN_WATER, target.boatStatus());
    assertEquals(0.6F, target.boatGlide(), 0.0F);
    assertEquals(12.5, target.boatWaterLevel(), 0.0);
  }

  @Test
  void copyDoesNotFollowSourceChanges() {
    MockSimulationEnvironment source = new MockSimulationEnvironment();
    source.setPositionX(1.0);
    source.setPositionY(2.0);
    source.setPositionZ(3.0);
    source.setBaseMotion(0.1, 0.2, 0.3);
    source.setRotation(45.0F, 20.0F);

    SimulationEnvironment copy = source.immutableCopy();

    source.setPositionX(7.0);
    source.setBaseMotion(1.0, 2.0, 3.0);
    source.setRotation(90.0F, 40.0F);

    assertEquals(1.0, copy.positionX(), 0.0);
    assertEquals(0.2, copy.baseMotionY(), 0.0);
    assertEquals(45.0F, copy.rotationYaw(), 0.0F);
    assertEquals(20.0F, copy.rotationPitch(), 0.0F);
  }

  @Test
  void copyRejectsMutations() {
    SimulationEnvironment copy = new MockSimulationEnvironment().immutableCopy();

    assertThrows(UnsupportedOperationException.class, () -> copy.setBaseMotion(1.0, 2.0, 3.0));
    assertThrows(UnsupportedOperationException.class, () -> copy.activeTick(MoveMetric.ALIVE));
    assertThrows(UnsupportedOperationException.class, () -> copy.updateMovement(1.0, 2.0, 3.0, 0.0F, 0.0F, true, false));
    assertThrows(UnsupportedOperationException.class, () -> copy.setInLava(true));
    assertThrows(UnsupportedOperationException.class, () -> copy.setLavaDepth(0.35));
  }

  @Test
  void mutableObjectsAreReturnedDefensively() {
    MockSimulationEnvironment source = new MockSimulationEnvironment();
    source.setRotation(45.0F, 20.0F);
    BoundingBox box = BoundingBox.fromBounds(1.0, 2.0, 3.0, 4.0, 5.0, 6.0);
    source.setBoundingBox(box);

    SimulationEnvironment copy = source.immutableCopy();

    RawVector3d lookVector = copy.lookVector();
    source.setRotation(-90.0F, 0.0F);
    BoundingBox returnedBox = copy.boundingBox();
    returnedBox.markAsLocalSpace();

    assertSame(lookVector, copy.lookVector());
    assertNotEquals(source.lookVector().x(), copy.lookVector().x());
    assertNotSame(box, copy.boundingBox());
    assertFalse(copy.boundingBox().isLocalSpace());
  }

  @Test
  void copiedBoundingBoxPreservesOriginFlag() {
    MockSimulationEnvironment source = new MockSimulationEnvironment();
    BoundingBox box = BoundingBox.fromBounds(1.0, 2.0, 3.0, 4.0, 5.0, 6.0);
    box.markAsLocalSpace();
    source.setBoundingBox(box);

    SimulationEnvironment copy = source.immutableCopy();

    assertTrue(copy.boundingBox().isLocalSpace());
  }

  @Test
  void copiedMetricDerivedFlyingPacketStateIsFrozen() {
    SimulationEnvironment source = new MockSimulationEnvironment().mutableView();
    source.activeTick(MoveMetric.FLYING_PACKET_ACCURATE);

    SimulationEnvironment copy = source.immutableCopy();

    source.inactiveTick(MoveMetric.FLYING_PACKET_ACCURATE);
    source.inactiveTick(MoveMetric.FLYING_PACKET_ACCURATE);

    assertTrue(copy.receivedFlyingPacketIn(0));
    assertEquals(1, copy.ticks(MoveMetric.FLYING_PACKET_ACCURATE));
    assertEquals(0, copy.ticksPast(MoveMetric.FLYING_PACKET_ACCURATE));
  }

  @Test
  void immutableCopyOfImmutableCopyReturnsSameInstance() {
    SimulationEnvironment copy = new MockSimulationEnvironment().immutableCopy();

    assertSame(copy, copy.immutableCopy());
    assertSame(copy, copy.immutableView());
  }

  @Test
  void commitToCopiesFrozenSnapshotToTarget() {
    MockSimulationEnvironment source = new MockSimulationEnvironment();
    source.setPositionX(1.0);
    source.setPositionY(2.0);
    source.setPositionZ(3.0);
    source.setVerifiedLastPosition(new Position(0.5, 1.5, 2.5), "source");
    source.setLastPosition(0.0, 1.0, 2.0);
    source.setRotation(45.0F, 20.0F);
    source.setLastRotation(30.0F, 10.0F);
    source.setMotionX(0.5);
    source.setMotionY(0.5);
    source.setMotionZ(0.5);
    source.setBaseMotion(0.1, 0.2, 0.3);
    RawVector3d multiplier = new RawVector3d(0.8, 0.75, 0.8);
    source.setMotionMultiplier(multiplier);
    source.setBoundingBox(BoundingBox.fromBounds(1.0, 2.0, 3.0, 4.0, 5.0, 6.0));
    source.setInWater(true);
    source.setLavaDepth(0.35);
    source.setInWeb(true);
    source.setOnGround(true);
    source.addFallDistance(4.0);
    source.activeTick(MoveMetric.ALIVE);

    SimulationEnvironment copy = source.immutableCopy();

    source.setPositionX(9.0);
    source.setBaseMotion(9.0, 9.0, 9.0);
    source.inactiveTick(MoveMetric.ALIVE);

    MockSimulationEnvironment target = new MockSimulationEnvironment();
    copy.commitTo(target);

    assertEquals(1.0, target.positionX(), 0.0);
    assertEquals(2.0, target.positionY(), 0.0);
    assertEquals(3.0, target.positionZ(), 0.0);
    assertEquals(0.5, target.verifiedLastPositionX(), 0.0);
    assertEquals(0.0, target.lastPositionX(), 0.0);
    assertEquals(45.0F, target.rotationYaw(), 0.0F);
    assertEquals(30.0F, target.lastRotationYaw(), 0.0F);
    assertEquals(0.2, target.baseMotionY(), 0.0);
    assertSame(multiplier, target.motionMultiplier());
    assertTrue(target.inWater());
    assertTrue(target.inLava());
    assertTrue(target.inWeb());
    assertEquals(0.35, target.lavaDepth(), 0.0);
    assertEquals(4.0, target.fallDistance(), 0.0);
    assertEquals(1, target.ticks(MoveMetric.ALIVE));
    assertEquals(0, target.ticksPast(MoveMetric.ALIVE));
  }
}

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

package de.jpx3.intave.module.tracker.entity;

import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.player.attribute.Attribute;
import de.jpx3.intave.share.HitboxSize;
import org.junit.jupiter.api.Test;

import java.util.List;

import static de.jpx3.intave.version.ProtocolVersions.*;
import static org.junit.jupiter.api.Assertions.*;

final class HorseEntityTest {
  private Entity create(String name, int protocol) {
    var type = new EntityTypeData(name, HitboxSize.of(1.4F, 1.6F), 1, true, 0);
    return Entity.create(42, type, false, protocol);
  }

  private HorseEntity horse(int protocol) {
    return assertInstanceOf(HorseEntity.class, create("Horse", protocol));
  }

  @Test
  void horseFamilyEntitiesAreTheirOwnMount() {
    for (String name : List.of("Horse", "skeleton_horse", "ZombieHorse", "donkey", "Mule")) {
      Entity entity = create(name, VER_26_3);
      assertInstanceOf(HorseEntity.class, entity);
      assertInstanceOf(Mountable.class, entity);
      assertEquals(42, entity.entityId());
      assertEquals(name, entity.entityName());
    }
  }

  @Test
  void unsupportedVehiclesStayOnTheirExistingPaths() {
    assertFalse(create("Horse", VER_1_8) instanceof Mountable);
    for (String name : new String[]{"oak_boat", "llama", "minecart"}) {
      assertFalse(create(name, VER_26_3) instanceof Mountable);
    }
  }

  @Test
  void jumpReleaseIsConsumedByOneGroundedMoveAcrossAllBranches() {
    HorseEntity horse = horse(VER_26_3);
    horse.onRiderJump(45, false);
    assertEquals(0.0F, horse.jumpCharge(true));
    horse.finishMove(true, true);
    assertEquals(0.6F, horse.jumpCharge(true), 1.0E-6F);
    assertEquals(0.6F, horse.jumpCharge(true), 1.0E-6F);
    horse.finishMove(true, false);
    assertEquals(0.0F, horse.jumpCharge(true));
    horse.onRiderJump(100, false);
    horse.finishMove(false, false);
    assertEquals(0.0F, horse.jumpCharge(false));
    horse.finishMove(false, true);
    assertEquals(1.0F, horse.jumpCharge(true));
    horse.resetControl();
    assertEquals(0.0F, horse.jumpCharge(true));
  }

  @Test
  void cancelledJumpDoesNotChargeTheHorse() {
    HorseEntity horse = horse(VER_26_3);
    horse.onRiderJump(90, true);
    horse.finishMove(true, true);
    assertEquals(0.0F, horse.jumpCharge(true));
  }

  @Test
  void serverRearingAndRearingForAJumpHaveDifferentSteeringRules() {
    HorseEntity horse = horse(VER_26_3);
    horse.setRearing(true);
    assertTrue(horse.refusesSteering());
    horse.onRiderJump(90, false);
    horse.finishMove(true, true);
    assertFalse(horse.refusesSteering());
    horse.setRearing(false);
    horse.setRearing(true);
    assertTrue(horse.refusesSteering());
  }

  @Test
  void overlappingTeleportsRequireBothConfirmationsAndThreeDrivingMoves() {
    HorseEntity horse = horse(VER_26_3);
    horse.setSaddled(true);
    horse.beginTeleport();
    horse.beginTeleport();
    horse.confirmTeleport();
    for (int tick = 0; tick < 3; tick++) {
      horse.finishMove(true, true);
    }
    assertFalse(horse.hasStableControl());
    horse.confirmTeleport();
    for (int tick = 0; tick < 3; tick++) {
      assertFalse(horse.hasStableControl());
      horse.finishMove(true, true);
    }
    assertTrue(horse.hasStableControl());
    horse.setSaddled(false);
    assertFalse(horse.hasStableControl());
  }

  @Test
  void legacyJumpAttributeNamesAndOldRecordingsAreSupported() {
    for (int protocol : List.of(VER_1_12_2, VER_1_16_4)) {
      HorseEntity horse = horse(protocol);
      String key = protocol == VER_1_12_2 ? "horse.jumpStrength" : "minecraft:horse.jump_strength";
      horse.attributes().updateWireAttributes(List.of(Attribute.newBuilder().withAttributeKey(key)
        .withDefaultBaseValue(0.7D).withBaseValue(0.85D).build()));
      assertEquals(0.85D, horse.attributes().jumpStrength());
      horse.onRiderJump(90, false);
      horse.finishMove(true, true);
      HorseEntity copy = horse(protocol);
      copy.restoreRecordedState(horse.recordedState().subList(0, 9), horse.refusesSteering());
      assertEquals(1.0F, copy.jumpCharge(true));
    }
  }
}

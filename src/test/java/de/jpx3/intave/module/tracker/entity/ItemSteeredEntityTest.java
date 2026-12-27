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
import de.jpx3.intave.share.HitboxSize;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.version.ProtocolVersions.*;
import static org.junit.jupiter.api.Assertions.*;

final class ItemSteeredEntityTest {
  private Entity create(String name, int protocol) {
    var type = new EntityTypeData(name, HitboxSize.of(0.9F, 1.7F), 1, true, 0);
    return Entity.create(42, type, false, protocol);
  }

  @Test
  void onlySupportedClientsGetSimulatedAnimals() {
    assertFalse(create("Pig", VER_1_8) instanceof Mountable);
    assertInstanceOf(PigEntity.class, create("pig", VER_1_9));
    assertFalse(create("Strider", VER_1_15) instanceof Mountable);
    assertInstanceOf(StriderEntity.class, create("STRIDER", VER_1_16));
    assertFalse(create("Piglin", VER_26_3) instanceof Mountable);
    assertFalse(create("ZombiePigman", VER_26_3) instanceof Mountable);
  }

  @Test
  void boostAdvancesOncePerAcceptedMoveAndSurvivesRecording() {
    var pig = assertInstanceOf(PigEntity.class, create("Pig", VER_26_3));
    pig.beginBoost();
    pig.confirmBoost(4);
    float first = pig.boostFactor();
    assertEquals(1.0F + 1.15F * (float) Math.sqrt(0.5D), first, 1.0E-4F);
    assertEquals(first, pig.boostFactor());
    pig.finishMove(true, true);
    assertEquals(2.15F, pig.boostFactor(), 1.0E-5F);
    var copy = assertInstanceOf(PigEntity.class, create("pig", VER_26_3));
    copy.restoreRecordedState(pig.recordedState(), false);
    assertEquals(pig.boostFactor(), copy.boostFactor());
    for (int i = 0; i < 3; i++) {
      copy.finishMove(true, true);
    }
    assertTrue(copy.boostFactor() < 1.0F);
    copy.finishMove(true, true);
    assertEquals(1.0F, copy.boostFactor());
    assertEquals(2.15F, pig.boostFactor(), 1.0E-5F);
    copy.beginBoost();
    copy.confirmBoost(0);
    assertEquals(1.0F, copy.boostFactor());
  }

  @Test
  void striderWaitsForFiveMovesAndRejectsUncertainControl() {
    var strider = assertInstanceOf(StriderEntity.class, create("Strider", VER_26_3));
    strider.setSaddled(true);
    for (int tick = 0; tick < 5; tick++) {
      assertFalse(strider.hasStableControl());
      strider.finishMove(true, true);
    }
    assertTrue(strider.hasStableControl());
    strider.mountToEntity(create("Strider", VER_26_3));
    assertFalse(strider.hasStableControl());
    strider.unmountFromEntity();
    strider.setNoAi(true);
    for (int tick = 0; tick < 5; tick++) {
      strider.finishMove(true, true);
    }
    assertFalse(strider.hasStableControl());
    strider.setNoAi(false);
    assertFalse(strider.hasStableControl());
  }
}

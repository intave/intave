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

package de.jpx3.intave.check.movement.evaluation;

import de.jpx3.intave.block.cache.PlaybackBlockCacheView;
import de.jpx3.intave.check.movement.environment.MoveMetric;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.module.test.record.MaterialVariantStore;
import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.player.effect.Effect;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.bukkit.Location;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static de.jpx3.intave.check.movement.evaluation.LegacyWebContact.Deviation.NONE;
import static de.jpx3.intave.version.ProtocolVersions.*;
import static org.junit.jupiter.api.Assertions.*;

final class LegacyWebContactTest {
  private static final double FALL_STEP = 0.08 * 0.98F * 0.05F;
  private static final double SPRINT_STEP = 0.98F * 0.026F * 0.25;

  @Test
  void tracksContactOnlyWhilePositionReportsHaveLegacyUncertainty() {
    for (int protocol : new int[]{VER_1_7_10, VER_1_8, VER_1_9, VER_1_12_2, VER_1_14, VER_1_17_1, VER_1_18}) {
      var movement = inWeb(protocol);
      assertNotNull(movement.reportedWebContact, "protocol " + protocol);
      movement.setInWeb(false);
      movement.recordTickMovement(false, true);
      assertNull(movement.reportedWebContact);
    }
    for (int protocol : new int[]{VER_1_18_2, VER_1_21, VER_26_3}) {
      assertNull(inWeb(protocol).reportedWebContact, "protocol " + protocol);
    }
  }

  @Test
  void silentTicksCanAccumulateBetweenConsecutivePositionReports() {
    for (int protocol : new int[]{VER_1_9, VER_1_13, VER_1_18}) {
      var movement = inWeb(protocol);
      var contact = movement.reportedWebContact;
      movement.setPosition(0.5, 64 - 8 * FALL_STEP, 0.5);
      assertSame(NONE, contact.evaluate(movement, Motion.of(0, -FALL_STEP, 0)));

      movement.setPosition(0.5, 64 - 5 * FALL_STEP, 0.5 + 5 * SPRINT_STEP);
      assertSame(NONE, contact.evaluate(movement, Motion.of(0, -FALL_STEP, SPRINT_STEP)));
      movement.setPosition(0.5, 63.95, 0.55);
      var deviation = contact.evaluate(movement, Motion.of(0, -FALL_STEP, SPRINT_STEP));
      assertTrue(deviation.horizontal > 0);
      assertTrue(deviation.vertical > 0);
    }
  }

  @Test
  void lookPacketsOnlyProveElapsedTimeWhenEveryTickIsSent() {
    for (int protocol : new int[]{VER_1_7_10, VER_1_8, VER_1_9, VER_1_18}) {
      var movement = inWeb(protocol);
      var contact = movement.reportedWebContact;
      movement.setPosition(0.5, 64 - FALL_STEP, 0.5 + SPRINT_STEP);
      movement.recordTickMovement(false, true);
      movement.completeClientTick();
      assertSame(contact, movement.reportedWebContact);
      assertEquals(Position.of(0.5, 64, 0.5), movement.lastReportedPosition());

      movement.setPosition(0.5, 64 - 5 * FALL_STEP, 0.5 + 5 * SPRINT_STEP);
      var deviation = contact.evaluate(movement, Motion.of(0, -FALL_STEP, SPRINT_STEP));
      if (protocol <= VER_1_8) {
        assertTrue(deviation.horizontal > 0);
        assertEquals(2, deviation.ticks);
      } else {
        assertSame(NONE, deviation);
      }
    }
  }

  @Test
  void observedTicksStillEstablishAMinimumFallUnlessMovementWasInterrupted() {
    var movement = inWeb(VER_1_18);
    for (int i = 0; i < 7; i++) {
      movement.recordTickMovement(false, true);
      movement.completeClientTick();
    }

    var contact = movement.reportedWebContact;
    var prediction = Motion.of(0, -FALL_STEP, 0);
    assertEquals(8 * FALL_STEP, contact.evaluate(movement, prediction).vertical, 1e-10);
    var effects = movement.user().meta().abilities().potions();
    effects.put(Effect.LEVITATION, new Effect(0, 100, false, movement.currentTick()));
    assertSame(NONE, contact.evaluate(movement, prediction));
    effects.remove(Effect.LEVITATION);

    movement.activeTick(MoveMetric.EXTERNAL_VELOCITY);
    assertSame(NONE, contact.evaluate(movement, prediction));
  }

  private MovementMetadata inWeb(int protocol) {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
    var blocks = new PlaybackBlockCacheView(MovementRecording.create());
    blocks.updateBlocks(Map.of(BlockPosition.of(0, 64, 0), MaterialVariantStore.of(Material.COBWEB, 0)));
    var world = FakeWorldFactory.createWorld((name, args) -> name.equals("isChunkLoaded") ? true : null);
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0.5, 64, 0.5);
      default -> null;
    });
    var user = UserFactory.createTestUserFor(player, (ignored, key) -> switch (key) {
      case "blockCache" -> blocks;
      case "protocolVersion" -> protocol;
      default -> null;
    });
    var movement = user.meta().movement();
    movement.setSimulator(Simulators.PLAYER);
    movement.updateMovement(movement.position(), null);
    movement.setInWeb(true);
    movement.setBaseMotion(0, -0.08 * 0.98F, 0);
    movement.recordTickMovement(true, false);
    movement.completeClientTick();
    movement.recordTickMovement(true, false);
    movement.completeClientTick();
    return movement;
  }
}

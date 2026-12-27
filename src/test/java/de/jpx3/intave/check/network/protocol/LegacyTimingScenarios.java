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

package de.jpx3.intave.check.network.protocol;

import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.check.network.timer.PlayerTime;
import de.jpx3.intave.check.network.timer.TimerTestSupport;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerLookPacket;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.share.Position;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.function.ThrowingConsumer;

import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static org.junit.jupiter.api.Assertions.*;

final class LegacyTimingScenarios extends LegacyPacketScenarios {
  private static final long TICK = TimeUnit.MILLISECONDS.toNanos(50);
  private long now = TimeUnit.SECONDS.toNanos(10);
  private Timer timer;

  static DynamicTest timing(String setting, ThrowingConsumer<LegacyTimingScenarios> test) {
    return scenario(setting, LegacyTimingScenarios::new, session -> {
      session.startClock();
      test.accept(session);
    });
  }

  private void startClock() throws ReflectiveOperationException {
    var support = new TimerTestSupport(() -> now);
    timer = support.timer;
    linker.linkSubscriptionsIn(support.playerTime);
    linker.linkSubscriptionsIn(support.microBlink);
    var meta = (PlayerTime.PlayerTimeMeta) client.checkMetadata(PlayerTime.PlayerTimeMeta.class);
    meta.gameJoinReceived = true;
    meta.time = now;
    meta.queuedLimit = now;
    meta.limitToBeApplied = now;
  }

  private boolean advance(Client layout, Position position) {
    return advance(move(layout, position, true));
  }

  private boolean advance(PacketReceiveEvent event) {
    if (event.isCancelled()) {
      return true;
    }
    var packet = assertInstanceOf(PlayerMovement.class, event.packet());
    assertTrue(packet.countsAsClientTick(client.protocolVersion()));
    // The timer is a dispatch target of MovementDispatcher after the position update.
    var movement = client.meta().movement();
    movement.setVerifiedLastPosition(movement.position(), "previous step");
    var position = packet.hasPosition() ? packet.position() : movement.position();
    var rotation = packet.hasRotation() ? packet.rotation() : movement.rotation();
    movement.updateMovement(position.getX(), position.getY(), position.getZ(),
      rotation.yaw(), rotation.pitch(), packet.hasPosition(), packet.hasRotation());
    timer.receiveMovement(client);
    return movement.invalidMovement;
  }

  private void normalAndDelayedTicks(Client layout) {
    var position = client.meta().movement().position();
    for (int tick = 0; tick < 5; tick++) {
      now += TICK;
      assertFalse(advance(layout, position));
    }
    // A real delivery pause pays for the ticks in a batch.
    now += 4 * TICK;
    for (int tick = 0; tick < 4; tick++) {
      assertFalse(advance(layout, position), "ordinary catch-up");
    }
    assertClean();
  }

  void extraTick(Client layout) {
    normalAndDelayedTicks(layout);
    assertDetected(advance(layout, client.meta().movement().position()), "one extra " + layout + " tick without elapsed time");
  }

  void extraDownwardLook() {
    normalAndDelayedTicks(LOOK);
    now += TICK;
    assertFalse(advance(lookDown()), "looking straight down on an ordinary tick");
    assertClean();
    assertDetected(advance(lookDown()), "an extra downward look before item use");
  }

  private PacketReceiveEvent lookDown() {
    MutablePlayerLookPacket look = packet(client, LOOK);
    look.setPitch(90);
    look.setOnGround(true);
    return receive(client, LOOK, look);
  }

  void acceleratedClock(int percent) {
    normalAndDelayedTicks(FLYING);
    long start = now;
    var position = client.meta().movement().position();
    // At 101% the lead grows by more than one whole tick over this window.
    for (int tick = 1; tick <= 120; tick++) {
      now = start + tick * TICK * 100 / percent;
      if (advance(FLYING, position) || reports > 0) {
        return;
      }
    }
    fail("No response to sustained movement at " + percent + "% of normal speed");
  }

  void delayedLanding(Client layout, int delayMillis) {
    // Five falling positions build up the delay. The landing and following ticks
    // can arrive together but cannot overtake the last airborne position.
    double height = 65.25;
    double velocity = 0;
    client.meta().movement().setPosition(0.5, height, 0.5);
    long start = now;
    for (int tick = 1; tick <= 12; tick++) {
      velocity = (velocity - 0.08) * 0.98F;
      height = Math.max(64, height + velocity);
      boolean grounded = height == 64;
      long delay = grounded ? 0 : TimeUnit.MILLISECONDS.toNanos(tick * delayMillis / 5);
      now = Math.max(now, start + tick * TICK + delay);
      assertFalse(advance(move(tick <= 6 ? layout : FLYING, new Position(0.5, height, 0.5), grounded)));
    }
    assertEquals(start + 12 * TICK, now);
    assertClean();
    assertDetected(advance(FLYING, client.meta().movement().position()), "extra tick after the landing batch");
  }

  private void walk(int ticks) {
    for (int tick = 0; tick < ticks; tick++) {
      now += TICK;
      step();
    }
  }

  void delayedApproaches(int heldTicks) {
    walk(300);
    // The same batch away from a target is ordinary catch-up.
    approachBatch(heldTicks);
    assertClean();

    var target = trackedPlayer(42);
    for (int round = 0; round < 10; round++) {
      positionEntity(target, 0.5, 64, client.meta().movement().positionZ + 3.5);
      approachBatch(heldTicks);
      assertFalse(receive(client, ARM_ANIMATION).isCancelled());
      assertFalse(attack(target.entityId()).isCancelled());
      walk(20);
    }
    assertTrue(reports > 0, "repeated delayed approaches immediately before attacks");
  }

  private void approachBatch(int heldTicks) {
    now += heldTicks * TICK;
    // Keep even a long batch on the approaching side of the target.
    double stride = Math.min(0.22, 3.0 / heldTicks);
    for (int tick = 0; tick < heldTicks; tick++) {
      step(stride);
    }
    var meta = (PlayerTime.PlayerTimeMeta) client.checkMetadata(PlayerTime.PlayerTimeMeta.class);
    assertEquals(now, meta.time, "delayed steps must not create a timer lead");
  }

  void combatPauses(int pauseTicks) {
    walk(300);
    var target = trackedPlayer(42);
    combatRounds(target, 20);
    assertClean();
    combatRounds(target, pauseTicks * 50);
    assertTrue(reports > 0, "Intave allowed repeated " + pauseTicks + "-tick combat pauses without a report");
  }

  private void combatRounds(Entity target, int pauseMillis) {
    for (int round = 0; round < 10; round++) {
      positionEntity(target, 0.5, 64, client.meta().movement().positionZ + 3.0);
      receive(client, ARM_ANIMATION);
      assertFalse(attack(target.entityId()).isCancelled());
      int delay = 0;
      // Always drain this batch before starting the next approach.
      for (int tick = 0; tick < 20 + pauseMillis / 50; tick++) {
        int nextDelay = tick == 0 ? pauseMillis : Math.max(0, delay - 50);
        now += TimeUnit.MILLISECONDS.toNanos(50 + nextDelay - delay);
        step();
        delay = nextDelay;
      }
      assertEquals(0, delay);
    }
  }

  private void step() {
    step(0.22);
  }

  private void step(double stride) {
    var movement = client.meta().movement();
    assertFalse(advance(POSITION, new Position(0.5, 64, movement.positionZ + stride)),
      "a combat pause followed by catch-up must not create extra ticks");
  }
}

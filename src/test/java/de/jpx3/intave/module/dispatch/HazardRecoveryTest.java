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

package de.jpx3.intave.module.dispatch;

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.PositionMoveRotation;
import de.jpx3.intave.share.Teleport;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.*;

class HazardRecoveryTest {
  private final TeleportController controller = new TeleportController();
  private User user;
  private MovementMetadata movement;

  @BeforeEach
  void setup() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
    user = UserFactory.createFallback();
    movement = user.meta().movement();
  }

  @Test
  void ordinaryTeleportOnlyWithholdsServerDelivery() {
    movement.pendingTeleports.get().add(teleport(0));
    assertTrue(controller.processMovementPackets(user));
    assertFalse(controller.forwardMovementPackets(user));
  }

  @Test
  void correctionBlocksBeforeItsPacketIsSentAndRejectsDuplicateRecovery() {
    long recovery = movement.beginRecovery();
    assertTrue(recovery > 0);
    assertFalse(controller.processMovementPackets(user));
    assertFalse(controller.forwardMovementPackets(user));
    assertTrue(movement.dropPostTickMotionProcessing);
    assertFalse(controller.setbackTeleportsAllowed(user));
    assertEquals(-1, movement.beginRecovery());
    assertTrue(movement.isCorrectionQueued(recovery));
  }

  @Test
  void onlyConfirmedFinalCorrectionCanReleaseMovement() {
    long recovery = movement.beginRecovery();
    Teleport intermediate = teleport(0);
    intermediate.accept();
    assertFalse(movement.completeRecovery(intermediate));

    Teleport last = teleport(1);
    movement.trackTeleport(last);
    movement.finishScheduledCorrection(recovery);
    assertFalse(movement.isCorrectionQueued(recovery));
    assertFalse(movement.completeRecovery(intermediate));

    last.accept();
    assertFalse(movement.completeRecovery(last));
    assertFalse(controller.processMovementPackets(user));
    assertSame(last, movement.pendingTeleports.get().removeFirst());
    assertFalse(movement.completeRecovery(teleport(1)), "An unaccepted teleport cannot release recovery");
    assertTrue(movement.completeRecovery(last));
    assertTrue(controller.processMovementPackets(user));
    assertTrue(controller.forwardMovementPackets(user));
    assertTrue(controller.setbackTeleportsAllowed(user));
  }

  @Test
  void retryCanCompleteRecoveryButAnEarlierAcknowledgementCannot() {
    long recovery = movement.beginRecovery();
    movement.trackTeleport(teleport(5));
    movement.finishScheduledCorrection(recovery);
    Teleport retry = teleport(5);
    movement.replacePendingTeleports(retry);
    assertSame(retry, movement.pendingTeleports.get().removeFirst());
    Teleport old = teleport(4);
    old.accept();
    assertFalse(movement.completeRecovery(old));
    Teleport unrelated = teleport(6);
    unrelated.accept();
    assertFalse(movement.completeRecovery(unrelated));
    retry.accept();
    assertTrue(movement.completeRecovery(retry));
  }

  @Test
  void staleScheduledWorkCannotFinishANewerRecovery() {
    long oldRecovery = movement.beginRecovery();
    movement.replaceRecoveryWithExternalTeleport();
    assertFalse(movement.isCorrectionQueued(oldRecovery));
    Teleport external = teleport(0);
    external.accept();
    assertTrue(movement.completeRecovery(external));
    long newRecovery = movement.beginRecovery();
    movement.finishScheduledCorrection(oldRecovery);
    assertFalse(movement.isCorrectionQueued(oldRecovery));
    assertTrue(movement.isCorrectionQueued(newRecovery));
    assertFalse(movement.completeRecovery(external));
  }

  private Teleport teleport(long sequence) {
    return new Teleport(sequence, OptionalInt.of((int) sequence),
      PositionMoveRotation.noMotionRelativePosition(new Position(0, 84, 0)), Collections.emptySet());
  }
}

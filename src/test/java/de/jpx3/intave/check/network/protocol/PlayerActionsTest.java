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

import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.PlayerPositionLookPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.PlayerAction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata.IgnoredMovement;
import org.junit.jupiter.api.Test;

import java.util.List;

import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.LOGIN;
import static de.jpx3.intave.packet.contract.PacketType.Server.RESPAWN;
import static de.jpx3.intave.share.PlayerAction.*;
import static de.jpx3.intave.version.ProtocolVersions.*;
import static org.junit.jupiter.api.Assertions.*;

final class PlayerActionsTest extends ProtocolPacketTestBase {
  private User monitor(int protocol) {
    var user = user(protocol);
    user.meta().abilities().setGameMode(GameMode.SURVIVAL);
    user.meta().abilities().unsynchronizedHealth = 20;
    linker.linkSubscriptionsIn(new Constraints(user, check));
    return user;
  }

  @Test
  void sprintAndSneakCanChangeIndependentlyOnEveryMovementLayout() throws ReflectiveOperationException {
    linkPlayerActions();
    var user = monitor(VER_1_8);
    for (var layout : List.of(FLYING, LOOK, POSITION, POSITION_LOOK)) {
      allow(user, START_SPRINTING, PRESS_SHIFT_KEY);
      assertTrue(user.meta().movement().sprinting);
      assertTrue(user.meta().movement().sneaking);
      receive(user, layout);
      allow(user, STOP_SPRINTING, RELEASE_SHIFT_KEY);
      assertFalse(user.meta().movement().sprinting);
      assertFalse(user.meta().movement().sneaking);
      receive(user, layout);
    }
  }

  @Test
  void rejectedChangesNeverReachMovementAndTheNextTickCanReleaseBothControls() throws ReflectiveOperationException {
    linkPlayerActions();
    var user = monitor(VER_1_8);
    allow(user, START_SPRINTING, PRESS_SHIFT_KEY);
    reject(user, STOP_SPRINTING);
    reject(user, RELEASE_SHIFT_KEY);
    assertTrue(user.meta().movement().sprinting);
    assertTrue(user.meta().movement().sneaking);
    receive(user, FLYING);
    allow(user, STOP_SPRINTING, RELEASE_SHIFT_KEY);
    assertFalse(user.meta().movement().sprinting);
    assertFalse(user.meta().movement().sneaking);
  }

  @Test
  void firstCommandCanBeAReleaseButRepeatedCommandsRemainInvalidAcrossTicks() {
    var user = monitor(VER_1_8);
    allow(user, STOP_SPRINTING, RELEASE_SHIFT_KEY);
    receive(user, POSITION);
    receive(user, LOOK);
    reject(user, STOP_SPRINTING);
    reject(user, RELEASE_SHIFT_KEY);
    allow(user, START_SPRINTING, PRESS_SHIFT_KEY);
    receive(user, FLYING);
    reject(user, START_SPRINTING);
    reject(user, PRESS_SHIFT_KEY);
  }

  @Test
  void duplicateSprintCannotOverrideTheAttackStateReportedByTheServer() throws ReflectiveOperationException {
    linkPlayerActions();
    var user = monitor(VER_1_8);
    var movement = user.meta().movement();
    allow(user, START_SPRINTING);
    receive(user, FLYING);
    movement.observeSelfSprintFlag(false);
    assertFalse(movement.sprintingAtAttack());
    reject(user, START_SPRINTING);
    assertFalse(movement.sprintingAtAttack());
    allow(user, STOP_SPRINTING);
  }

  @Test
  void olderActionLayoutUsesTheSameMovementBoundary() {
    var user = monitor(VER_1_7_10);
    allow(user, START_SPRINTING, START_SNEAKING);
    reject(user, STOP_SPRINTING);
    reject(user, STOP_SNEAKING);
    receive(user, FLYING);
    allow(user, STOP_SPRINTING, STOP_SNEAKING);
  }

  @Test
  void unrelatedCommandsAndIgnoredTeleportRepliesDoNotStartAnotherTick() {
    var user = monitor(VER_1_8);
    allow(user, START_SPRINTING, STOP_SLEEPING, START_RIDING_JUMP);
    PlayerPositionLookPacket reply = packet(user, POSITION_LOOK);
    user.meta().movement().ignoreMovement(reply, IgnoredMovement.FORWARD);
    PacketEventBus.dispatch(new PacketReceiveEvent(user, reply));
    reject(user, STOP_SPRINTING);
    receive(user, LOOK);
    allow(user, STOP_SPRINTING);
  }

  @Test
  void aRequestOrCancelledRespawnCannotResetSprintOrSneakHistory() {
    var user = monitor(VER_1_8);
    allow(user, START_SPRINTING, PRESS_SHIFT_KEY);
    requestRespawn(user);
    sendRespawn(user, true);
    reject(user, STOP_SPRINTING);
    reject(user, RELEASE_SHIFT_KEY);
    receive(user, FLYING);
    reject(user, START_SPRINTING);
    reject(user, PRESS_SHIFT_KEY);
    sendRespawn(user, false);
    allow(user, START_SPRINTING, PRESS_SHIFT_KEY);
    reject(user, STOP_SPRINTING);
    reject(user, RELEASE_SHIFT_KEY);
  }

  @Test
  void loginAndRespawnDiscardBothLastCommandsAndPendingChanges() {
    var user = monitor(VER_1_8);
    allow(user, START_SPRINTING, PRESS_SHIFT_KEY);
    for (var type : List.of(RESPAWN, LOGIN)) {
      PacketEventBus.dispatch(new PacketSendEvent(user, WirePackets.createPlayPacket(type, VER_1_8)));
      allow(user, START_SPRINTING, PRESS_SHIFT_KEY);
      reject(user, STOP_SPRINTING);
    }
  }

  @Test
  void lostMovementTrackingDiscardsStaleCommands() {
    var user = monitor(VER_1_8);
    allow(user, START_SPRINTING, PRESS_SHIFT_KEY);
    user.meta().abilities().hasViewEntity = true;
    receive(user, LOOK);
    user.meta().abilities().hasViewEntity = false;
    allow(user, START_SPRINTING, PRESS_SHIFT_KEY);
    user.meta().movement().restoreRecordedVehicle(new Entity(91, null, false));
    allow(user, PRESS_SHIFT_KEY);
    user.meta().movement().restoreRecordedVehicle(null);
    allow(user, START_SPRINTING, PRESS_SHIFT_KEY);
    user.meta().movement().inRecovery = true;
    receive(user, POSITION_LOOK);
    user.meta().movement().inRecovery = false;
    allow(user, START_SPRINTING, PRESS_SHIFT_KEY);
    reject(user, RELEASE_SHIFT_KEY);
  }

  @Test
  void clientsThatOmitIdleMovementCanChangeBackBeforeTheNextMovementPacket() {
    for (int protocol : new int[]{VER_1_9, VER_1_18_2, VER_1_21}) {
      var user = user(protocol);
      var constraints = new Constraints(user, check);
      linker.linkSubscriptionsIn(constraints);
      allow(user, START_SPRINTING, STOP_SPRINTING, PRESS_SHIFT_KEY, RELEASE_SHIFT_KEY);
      reject(user, STOP_SPRINTING);
      reject(user, RELEASE_SHIFT_KEY);
      linker.removeSubscriptionsOf(constraints);
    }
  }

  @Test
  void explicitTickEndClientsStillReportOnlyThroughTickOrder() {
    var user = monitor(VER_1_21_2);
    receive(user, CLIENT_TICK_END);
    allow(user, START_SPRINTING, STOP_SPRINTING);
    receive(user, CLIENT_TICK_END);
    assertEquals(1, reports);
    assertTrue(diagnostics.getFirst().contains("unexpected=SPRINT"));
  }

  private void allow(User user, PlayerAction... actions) {
    int before = reports;
    for (PlayerAction action : actions) {
      assertFalse(playerAction(user, action).isCancelled(), action.name());
    }
    assertEquals(before, reports);
  }

  private void reject(User user, PlayerAction action) {
    int before = reports;
    assertTrue(playerAction(user, action).isCancelled(), action.name());
    assertEquals(before + 1, reports, action.name());
  }
}

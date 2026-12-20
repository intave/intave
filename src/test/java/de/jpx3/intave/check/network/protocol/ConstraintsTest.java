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

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.mutable.MutableAbilityInPacket;
import de.jpx3.intave.packet.contract.mutable.MutableArmAnimationPacket;
import de.jpx3.intave.packet.contract.mutable.MutableAttackEntityPacket;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityUsePacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerActionPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInputPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerLookPacket;
import de.jpx3.intave.packet.contract.mutable.MutableTeleportAcceptPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemOnPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import org.bukkit.configuration.MemoryConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static de.jpx3.intave.adapter.MinecraftVersions.VER1_8_0;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class ConstraintsTest extends ProtocolPacketTestBase {
  @Test
  void constraintsReportOnlyTheFirstConflictOfACompleteTickOnEachClientLayout() {
    MinecraftVersion.setCurrent(VER1_8_0);
    for (int protocol = 774; protocol <= 779; protocol++) {
      var user = user(protocol);
      var constraints = new Constraints(user, check);
      linker.linkSubscriptionsIn(constraints);
      receive(user, PLAYER_INPUT);
      attack(user);
      receive(user, CLIENT_TICK_END); // Discard the partial interval.
      receive(user, CLIENT_TICK_END);
      attack(user);
      receive(user, protocol >= 777 ? PUNCH : ARM_ANIMATION);
      receive(user, USE_ITEM);
      receive(user, PLAYER_INPUT);
      receive(user, CLIENT_TICK_END);
      input(user, true);
      receive(user, CHUNK_BATCH_RECEIVED);
      var event = attack(user);
      assertFalse(event.isCancelled());
      assertFalse(event.dirty());
      receive(user, USE_ITEM);
      assertTrue(diagnostics.isEmpty());
      var end = receive(user, CLIENT_TICK_END);
      assertFalse(end.isCancelled());
      assertFalse(end.dirty());
      assertEquals(1, diagnostics.size());
      assertTrue(diagnostics.get(0).contains("protocol=" + protocol + " tick=3 after=INPUT unexpected=ATTACK"));
      diagnostics.clear();
      attack(user);
      animate(user);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty());
      linker.removeSubscriptionsOf(constraints);
    }
    assertEquals(6, reports);
  }

  @Test
  void constraintsKeepCorrectionAlternativesOnlyBeforeGameplay() {
    for (int protocol = 774; protocol <= 779; protocol++) {
      var user = user(protocol);
      var constraints = new Constraints(user, check);
      linker.linkSubscriptionsIn(constraints);
      receive(user, CLIENT_TICK_END);
      MutableTeleportAcceptPacket accept = packet(user, TELEPORT_ACCEPT);
      if (protocol >= 777) accept.setPositionAndRotation(new PositionAndRotation(0, 64, 0, 0, 0));
      receive(user, TELEPORT_ACCEPT, accept);
      if (protocol < 777) receive(user, POSITION_LOOK);
      receive(user, LOOK);
      receive(user, VEHICLE_MOVE);
      attack(user);
      animate(user);
      receive(user, PLAYER_INPUT);
      receive(user, POSITION);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty());

      receive(user, POSITION_LOOK);
      attack(user);
      animate(user);
      receive(user, CLIENT_TICK_END);
      assertEquals(protocol >= 777 ? 1 : 0, diagnostics.size());
      diagnostics.clear();

      MutablePlayerLookPacket grounded = packet(user, LOOK);
      grounded.setOnGround(true);
      receive(user, LOOK, grounded);
      attack(user);
      receive(user, CLIENT_TICK_END);
      receive(user, PLAYER_LOADED);
      receive(user, LOOK);
      attack(user);
      receive(user, CLIENT_TICK_END);
      assertEquals(2, diagnostics.size());
      diagnostics.clear();
      linker.removeSubscriptionsOf(constraints);
    }
  }

  @Test
  void constraintsAllowBothMovementBranchesAndRejectMixedSprintOrder() {
    var user = user(778);
    linker.linkSubscriptionsIn(new Constraints(user, check));
    receive(user, CLIENT_TICK_END);
    flight(user, true);
    flight(user, false);
    receive(user, PLAYER_INPUT);
    command(user, PlayerAction.START_SPRINTING);
    receive(user, LOOK);
    receive(user, CLIENT_TICK_END);
    input(user, true);
    receive(user, LOOK);
    receive(user, VEHICLE_MOVE);
    command(user, PlayerAction.STOP_SPRINTING);
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty());

    receive(user, PLAYER_INPUT);
    command(user, PlayerAction.START_SPRINTING);
    receive(user, LOOK);
    receive(user, VEHICLE_MOVE);
    receive(user, CLIENT_TICK_END);
    receive(user, PLAYER_INPUT);
    receive(user, PLAYER_INPUT);
    receive(user, CLIENT_TICK_END);
    assertEquals(2, diagnostics.size());
    assertTrue(diagnostics.get(0).contains("unexpected=VEHICLE"));
    assertTrue(diagnostics.get(1).contains("unexpected=INPUT"));
  }

  @Test
  void constraintsDistinguishQueuedClicksFromTheSingleMiningContinuation() {
    var user = user(778);
    linker.linkSubscriptionsIn(new Constraints(user, check));
    receive(user, CLIENT_TICK_END);
    command(user, PlayerAction.OPEN_INVENTORY);
    dig(user, PlayerDigAction.SWAP_HELD_ITEMS);
    dig(user, PlayerDigAction.DROP_ITEM);
    dig(user, PlayerDigAction.DROP_ALL_ITEMS);
    dig(user, PlayerDigAction.START_DESTROY_BLOCK);
    animate(user);
    use(user, USE_ITEM_ON, 1);
    use(user, USE_ITEM, 2);
    mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 3);
    animate(user);
    receive(user, CLIENT_TICK_END);
    dig(user, PlayerDigAction.RELEASE_USE_ITEM);
    mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 4);
    animate(user);
    receive(user, PLAYER_INPUT);
    dig(user, PlayerDigAction.ABORT_DESTROY_BLOCK);
    dig(user, PlayerDigAction.CANCEL_USE_ITEM);
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty());

    use(user, USE_ITEM_ON, 5);
    mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 6);
    animate(user);
    use(user, USE_ITEM, 7);
    receive(user, CLIENT_TICK_END);
    mine(user, PlayerDigAction.STOP_DESTROY_BLOCK, Direction.DOWN, 8);
    animate(user);
    dig(user, PlayerDigAction.CHANGE_DESTROY_DIRECTION);
    receive(user, CLIENT_TICK_END);
    dig(user, PlayerDigAction.DROP_ITEM);
    dig(user, PlayerDigAction.SWAP_HELD_ITEMS);
    receive(user, CLIENT_TICK_END);
    dig(user, PlayerDigAction.RELEASE_USE_ITEM);
    dig(user, PlayerDigAction.STAB);
    receive(user, CLIENT_TICK_END);
    assertEquals(4, diagnostics.size());
    assertTrue(diagnostics.get(0).contains("unexpected=USE_ITEM"));
    assertTrue(diagnostics.get(1).contains("unexpected=CHANGE_DIRECTION"));
    assertTrue(diagnostics.get(2).contains("unexpected=SWAP"));
    assertTrue(diagnostics.get(3).contains("unexpected=STAB"));
  }

  @Test
  void constraintsResetAcrossConfigurationAndForwardedLoadsButSeeCancelledInput() {
    var user = user(777);
    linker.linkSubscriptionsIn(new Constraints(user, check));
    receive(user, CLIENT_TICK_END);
    receive(user, PLAYER_INPUT);
    attack(user);
    receive(user, CONFIGURATION_ACK);
    receive(user, CLIENT_TICK_END);
    for (var type : List.of(PacketType.Server.LOGIN, PacketType.Server.RESPAWN)) {
      receive(user, PLAYER_INPUT);
      attack(user);
      PacketEventBus.dispatch(new PacketSendEvent(user, WirePackets.createPlayPacket(type, 777)));
      receive(user, CLIENT_TICK_END);
      receive(user, PLAYER_INPUT);
      attack(user);
      receive(user, CLIENT_TICK_END);
      receive(user, PLAYER_LOADED);
      receive(user, CLIENT_TICK_END);
    }
    assertTrue(diagnostics.isEmpty());
    PacketEventBus.dispatch(new PacketReceiveEvent(user, packet(user, PLAYER_INPUT), true));
    attack(user);
    PacketEventBus.dispatch(new PacketSendEvent(user, WirePackets.createPlayPacket(PacketType.Server.RESPAWN, 777), true));
    PacketEventBus.dispatch(new PacketReceiveEvent(user, packet(user, CLIENT_TICK_END), true));
    assertEquals(1, diagnostics.size());
    assertEquals(1, reports);
  }

  @Test
  void constraintsSkipUnverifiedProtocolsAndDoNotCarryConflictsAcrossSessions() {
    var legacy = user(773);
    linker.linkSubscriptionsIn(new Constraints(legacy, check));
    receive(legacy, CLIENT_TICK_END);
    receive(legacy, PLAYER_INPUT);
    receive(legacy, USE_ITEM);
    receive(legacy, CLIENT_TICK_END);
    var first = user(776);
    receive(first, CLIENT_TICK_END);
    receive(first, PLAYER_INPUT);
    attack(first);
    var second = user(776);
    receive(second, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty());
    receive(second, USE_ITEM);
    attack(second);
    receive(second, CLIENT_TICK_END);
    assertEquals(1, diagnostics.size());
  }

  @Test
  void constraintsAddTenPointsToTheDefaultThreshold() {
    var user = user(778);
    var constraints = new Constraints(user, check);
    linker.linkSubscriptionsIn(constraints);
    receive(user, CLIENT_TICK_END);
    receive(user, PLAYER_INPUT);
    receive(user, PUNCH);
    var commands = new MemoryConfiguration();
    commands.set("10", "kick test");
    check.configuration().setSettings(Map.of("thresholds", commands));
    var violation = constraints.buildViolation(user);
    assertEquals("thresholds", violation.threshold());
    assertEquals("sent unexpected packet", violation.message());
    assertEquals("PUNCH after INPUT on 778, out of order or repeated", violation.details());
    assertEquals(10, violation.addedViolationPoints());
    assertEquals(List.of("kick test"), check.configuration().settings().thresholdsBy(violation.threshold()).get(10));

    var experimental = new MemoryConfiguration();
    experimental.set("10", "warn test");
    check.configuration().setSettings(Map.of("thresholds", commands, "experimental", experimental));
    var configured = constraints.buildViolation(user);
    assertEquals(10, configured.addedViolationPoints());
    assertEquals("thresholds", configured.threshold());
    assertEquals(List.of("kick test"), check.configuration().settings().thresholdsBy(configured.threshold()).get(10));
    endWithConflict(user, "unexpected=PUNCH");
  }

  @Test
  void constraintsEnforcePerTickFlightAndJumpLimitsOnEveryProfile() {
    for (int protocol = 774; protocol <= 779; protocol++) {
      var user = user(protocol);
      var constraints = new Constraints(user, check);
      linker.linkSubscriptionsIn(constraints);
      receive(user, CLIENT_TICK_END);
      flight(user, true);
      flight(user, false);
      receive(user, CLIENT_TICK_END);
      command(user, PlayerAction.START_RIDING_JUMP);
      receive(user, CLIENT_TICK_END);
      command(user, PlayerAction.START_FALL_FLYING);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty());

      flight(user, true);
      flight(user, false);
      flight(user, true);
      endWithConflict(user, "unexpected=FLIGHT_ON");
      flight(user, false);
      flight(user, false);
      endWithConflict(user, "unexpected=FLIGHT_OFF");
      command(user, PlayerAction.START_FALL_FLYING);
      command(user, PlayerAction.START_FALL_FLYING);
      endWithConflict(user, "unexpected=FALL_FLYING");
      command(user, PlayerAction.START_RIDING_JUMP);
      command(user, PlayerAction.START_RIDING_JUMP);
      endWithConflict(user, "unexpected=RIDING_JUMP");
      command(user, PlayerAction.START_FALL_FLYING);
      command(user, PlayerAction.START_RIDING_JUMP);
      endWithConflict(user, "unexpected=RIDING_JUMP");
      linker.removeSubscriptionsOf(constraints);
    }
  }

  @Test
  void constraintsRememberInputAndSprintUntilThePlayerChanges() {
    var user = monitor(778);
    input(user, true);
    command(user, PlayerAction.START_SPRINTING);
    receive(user, CLIENT_TICK_END);
    receive(user, CLIENT_TICK_END);
    input(user, true);
    endWithConflict(user, "repeated input");
    command(user, PlayerAction.START_SPRINTING);
    endWithConflict(user, "repeated START_SPRINTING");
    PacketEventBus.dispatch(new PacketSendEvent(user, WirePackets.createPlayPacket(PacketType.Server.RESPAWN, 778)));
    receive(user, PLAYER_LOADED);
    receive(user, CLIENT_TICK_END);
    input(user, true);
    command(user, PlayerAction.START_SPRINTING);
    receive(user, CLIENT_TICK_END);
    input(user, false);
    command(user, PlayerAction.STOP_SPRINTING);
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty());
  }

  @Test
  void constraintsCheckPredictionsAcrossHandsKindsTicksAndSignedWraparound() {
    var user = monitor(778);
    mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, Integer.MAX_VALUE);
    animate(user);
    receive(user, CLIENT_TICK_END);
    use(user, USE_ITEM_ON, Integer.MIN_VALUE);
    MutableUseItemPacket offHand = packet(user, USE_ITEM);
    offHand.setHand(PlayerHand.OFF_HAND);
    offHand.setSequenceNumber(Integer.MIN_VALUE + 1);
    receive(user, USE_ITEM, offHand);
    receive(user, CLIENT_TICK_END);
    dig(user, PlayerDigAction.DROP_ITEM);
    mine(user, PlayerDigAction.STOP_DESTROY_BLOCK, Direction.DOWN, Integer.MIN_VALUE + 2);
    animate(user);
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty());

    use(user, USE_ITEM, 42);
    endWithConflict(user, "expected sequence");
    use(user, USE_ITEM_ON, 42);
    endWithConflict(user, "expected sequence 43 received 42");
    mine(user, PlayerDigAction.ABORT_DESTROY_BLOCK, Direction.DOWN, 3);
    endWithConflict(user, "nonzero sequence");
    use(user, USE_ITEM, 43);
    receive(user, CLIENT_TICK_END);
    receive(user, CONFIGURATION_ACK);
    receive(user, CLIENT_TICK_END);
    use(user, USE_ITEM, 1);
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty());
  }

  @Test
  void constraintsRequirePerAttackAnimationsAndAllowQueuedClicks() {
    for (int protocol = 774; protocol <= 779; protocol++) {
      var user = user(protocol);
      var constraints = new Constraints(user, check);
      linker.linkSubscriptionsIn(constraints);
      receive(user, CLIENT_TICK_END);
      for (int i = 0; i < 4; i++) {
        attack(user);
        receive(user, CHUNK_BATCH_RECEIVED);
        animate(user);
      }
      use(user, USE_ITEM, 1);
      use(user, USE_ITEM, 2);
      receive(user, CLIENT_TICK_END);
      dig(user, PlayerDigAction.STAB);
      if (protocol <= 776) animate(user);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty());

      animate(user);
      attack(user);
      if (protocol == 774) {
        receive(user, CLIENT_TICK_END); // Spectator attack may be silent.
        assertTrue(diagnostics.isEmpty());
      } else {
        attack(user);
        animate(user);
        endWithConflict(user, protocol >= 777 ? "missing PUNCH" : "missing SWING");
        attack(user);
        endWithConflict(user, "unexpected=TICK_END");
      }
      if (protocol <= 776) {
        dig(user, PlayerDigAction.STAB);
        MutableArmAnimationPacket offhand = packet(user, ARM_ANIMATION);
        offhand.setHand(PlayerHand.OFF_HAND);
        receive(user, ARM_ANIMATION, offhand);
        endWithConflict(user, "expected main hand");
      }
      linker.removeSubscriptionsOf(constraints);
    }
  }

  @Test
  void constraintsValidateTargetsAndReplacementFaces() {
    var user = monitor(778);
    mine(user, PlayerDigAction.ABORT_DESTROY_BLOCK, Direction.NORTH, 0);
    receive(user, CHUNK_BATCH_RECEIVED);
    mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 56);
    animate(user);
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty());

    mine(user, PlayerDigAction.ABORT_DESTROY_BLOCK, Direction.WEST, 0);
    mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 57);
    endWithConflict(user, "replacement face");
    mine(user, PlayerDigAction.ABORT_DESTROY_BLOCK, Direction.WEST, 0);
    endWithConflict(user, "missing START_DESTROY");
    attack(user);
    animate(user);
    MutableAttackEntityPacket other = packet(user, ATTACK_ENTITY);
    other.setEntityId(9);
    receive(user, ATTACK_ENTITY, other);
    endWithConflict(user, "entity target changed");
    attack(user);
    animate(user);
    use(user, USE_ITEM_ON, 58);
    endWithConflict(user, "block target changed");
    use(user, USE_ITEM_ON, 59);
    mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.UP, 60);
    endWithConflict(user, "block target changed");
    use(user, USE_ITEM_ON, 61);
    MutableUseItemOnPacket different = packet(user, USE_ITEM_ON);
    different.setBlockPosition(new BlockPosition(0, 1, 0));
    different.setSequenceNumber(62);
    receive(user, USE_ITEM_ON, different);
    endWithConflict(user, "block target changed");
  }

  @Test
  void constraintsKeepServerRepliesSeparateFromRegularMovementAndSlots() {
    var user = monitor(776);
    acknowledge(user, 31);
    receive(user, CHUNK_BATCH_RECEIVED);
    receive(user, POSITION_LOOK);
    receive(user, HELD_ITEM_SLOT_IN);
    receive(user, PLAYER_LOADED);
    receive(user, PLAYER_INPUT);
    receive(user, LOOK);
    receive(user, VEHICLE_MOVE);
    command(user, PlayerAction.START_SPRINTING);
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty());
    acknowledge(user, 32);
    endWithConflict(user, "missing POSITION_LOOK_OR_REPLY");
    receive(user, POSITION);
    receive(user, HELD_ITEM_SLOT_IN);
    endWithConflict(user, "unexpected=SLOT");
    input(user, true);
    receive(user, VEHICLE_MOVE);
    endWithConflict(user, "unexpected=VEHICLE");
    input(user, false);
    receive(user, LOOK);
    command(user, PlayerAction.STOP_SPRINTING);
    endWithConflict(user, "unexpected=SPRINT");
  }

  @Test
  void constraintsCheckQuickCraftWithinOneReleaseCallback() {
    var user = monitor(778);
    drag(user, -999, 4);
    drag(user, 4, 5);
    receive(user, CHUNK_BATCH_RECEIVED);
    drag(user, 7, 5);
    drag(user, -999, 6);
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty());
    drag(user, -999, 2);
    endWithConflict(user, "missing matching quick craft start");
    drag(user, -999, 0);
    drag(user, 3, 5);
    endWithConflict(user, "missing matching quick craft start");
    drag(user, -999, 0);
    drag(user, 3, 1);
    endWithConflict(user, "unfinished quick craft");
  }

  @Test
  void constraintsLimitSingleSendActionsButAllowRepeatingKeyLoops() {
    var user = monitor(778);
    for (int i = 0; i < 3; i++) command(user, PlayerAction.OPEN_INVENTORY);
    for (int i = 0; i < 3; i++) dig(user, PlayerDigAction.SWAP_HELD_ITEMS);
    for (int i = 0; i < 3; i++) dig(user, PlayerDigAction.DROP_ITEM);
    dig(user, PlayerDigAction.RELEASE_USE_ITEM);
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty());

    dig(user, PlayerDigAction.RELEASE_USE_ITEM);
    dig(user, PlayerDigAction.RELEASE_USE_ITEM);
    endWithConflict(user, "unexpected=RELEASE");
    receive(user, PLAYER_LOADED);
    receive(user, PLAYER_LOADED);
    endWithConflict(user, "unexpected=PLAYER_LOADED");
    command(user, PlayerAction.START_SPRINTING);
    command(user, PlayerAction.STOP_SPRINTING);
    endWithConflict(user, "unexpected=SPRINT");
    receive(user, POSITION);
    receive(user, FLYING);
    endWithConflict(user, "unexpected=MOVE");
    input(user, true);
    receive(user, LOOK);
    receive(user, VEHICLE_MOVE);
    receive(user, VEHICLE_MOVE);
    endWithConflict(user, "unexpected=VEHICLE");
    command(user, PlayerAction.STOP_RIDING_JUMP);
    endWithConflict(user, "unexpected=STOP_RIDING_JUMP");
  }

  @Test
  void constraintsMatchLegacyInteractionFallbackByEntityAndHand() {
    var user = monitor(774);
    MutableEntityUsePacket at = packet(user, USE_ENTITY);
    at.setAction(EntityUseAction.INTERACT_AT);
    at.setHitPosition(new RawVector3d(0, 0, 0));
    receive(user, USE_ENTITY, at);
    receive(user, USE_ENTITY);
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty());
    receive(user, USE_ENTITY);
    endWithConflict(user, "missing matching interact-at");
    at.setHand(PlayerHand.OFF_HAND);
    receive(user, USE_ENTITY, at);
    receive(user, USE_ENTITY);
    endWithConflict(user, "missing matching interact-at");
  }

  private User monitor(int protocol) {
    var user = user(protocol);
    linker.linkSubscriptionsIn(new Constraints(user, check));
    receive(user, CLIENT_TICK_END);
    return user;
  }

  private void endWithConflict(User user, String message) {
    int before = reports;
    assertFalse(receive(user, CLIENT_TICK_END).isCancelled());
    assertEquals(before + 1, reports, message);
    assertEquals(1, diagnostics.size(), diagnostics::toString);
    assertTrue(diagnostics.get(0).contains(message), diagnostics::toString);
    diagnostics.clear();
  }

  private void drag(User user, int slot, int button) {
    Packet click = roundTrip(SERVERBOUND, WINDOW_CLICK, user.protocolVersion(), out -> {
      VARINT.encode(out, 1);
      VARINT.encode(out, 0);
      out.writeShort(slot).writeByte(button);
      VARINT.encode(out, WindowClickType.QUICK_CRAFT.ordinal());
      VARINT.encode(out, 0);
      out.writeBoolean(false);
    });
    receive(user, WINDOW_CLICK, click);
  }

  private void animate(User user) {
    receive(user, user.protocolVersion() >= 777 ? PUNCH : ARM_ANIMATION);
  }

  private void flight(User user, boolean flying) {
    MutableAbilityInPacket packet = packet(user, ABILITIES_IN);
    packet.setRequestedFlying(flying);
    receive(user, ABILITIES_IN, packet);
  }

  private void input(User user, boolean jumping) {
    MutablePlayerInputPacket packet = packet(user, PLAYER_INPUT);
    packet.setJumping(jumping);
    receive(user, PLAYER_INPUT, packet);
  }

  private void use(User user, Client type, int sequence) {
    if (type == USE_ITEM_ON) {
      MutableUseItemOnPacket packet = packet(user, type);
      packet.setSequenceNumber(sequence);
      receive(user, type, packet);
    } else {
      MutableUseItemPacket packet = packet(user, type);
      packet.setSequenceNumber(sequence);
      receive(user, type, packet);
    }
  }

  private void mine(User user, PlayerDigAction action, Direction face, int sequence) {
    MutableBlockDigPacket dig = roundTrip(SERVERBOUND, BLOCK_DIG, user.protocolVersion(), out -> {
      VARINT.encode(out, 0);
      BlockPosition.WIRE_STREAM_CODEC.encode(out, BlockPosition.ORIGIN);
      out.writeByte(face.getIndex());
      VARINT.encode(out, sequence);
    });
    dig.setAction(action);
    receive(user, BLOCK_DIG, dig);
  }

  private PacketReceiveEvent attack(User user) {
    if (user.protocolVersion() >= 775) return receive(user, ATTACK_ENTITY);
    MutableEntityUsePacket attack = packet(user, USE_ENTITY);
    attack.setAction(EntityUseAction.ATTACK);
    return receive(user, USE_ENTITY, attack);
  }

  private void dig(User user, PlayerDigAction action) {
    MutableBlockDigPacket dig = packet(user, BLOCK_DIG);
    dig.setAction(action);
    receive(user, BLOCK_DIG, dig);
  }

  private void command(User user, PlayerAction action) {
    MutablePlayerActionPacket command = packet(user, ENTITY_ACTION_IN);
    command.setPlayerAction(action);
    receive(user, ENTITY_ACTION_IN, command);
  }
}

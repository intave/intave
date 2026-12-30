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

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.config.ConfigSection;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.item.ItemComponentPatch;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemRegistry;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.feedback.key.KeyGenerators;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.EntityTracker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.PickItemFromBlockPacket;
import de.jpx3.intave.packet.contract.immutable.PickItemFromEntityPacket;
import de.jpx3.intave.packet.contract.immutable.SpectatorActionPacket;
import de.jpx3.intave.packet.contract.mutable.MutableAbilityInPacket;
import de.jpx3.intave.packet.contract.mutable.MutableArmAnimationPacket;
import de.jpx3.intave.packet.contract.mutable.MutableAttackEntityPacket;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityDestroyPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityTeleportPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityUsePacket;
import de.jpx3.intave.packet.contract.mutable.MutableMountEntityPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerActionPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInputPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerLookPacket;
import de.jpx3.intave.packet.contract.mutable.MutableSingleBlockChangePacket;
import de.jpx3.intave.packet.contract.mutable.MutableTeleportAcceptPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUnloadChunkPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemOnPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.player.effect.Effect;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.IgnoredMovement;
import de.jpx3.intave.version.MinecraftVersion;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.share.PlayerHand.MAIN_HAND;
import static de.jpx3.intave.share.PlayerHand.OFF_HAND;
import static de.jpx3.intave.version.MinecraftVersions.VER1_8_0;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_3;
import static org.junit.jupiter.api.Assertions.*;

final class ConstraintsTest extends ProtocolPacketTestBase {
  private static final int FIRST_PROTOCOL = 768;
  private static final int LAST_PROTOCOL = 779;

  @Test
  void constraintsReportOnlyTheFirstConflictOfACompleteTickOnEachClientLayout() {
    MinecraftVersion.setCurrent(VER1_8_0);
    for (int protocol = FIRST_PROTOCOL; protocol <= LAST_PROTOCOL; protocol++) {
      var user = user(protocol);
      var constraints = new Constraints(user, check);
      linker.linkSubscriptionsIn(constraints);
      receive(user, PLAYER_INPUT);
      attack(user);
      receive(user, CLIENT_TICK_END); // Discard the partial interval.
      receive(user, CLIENT_TICK_END);
      attack(user);
      receive(user, protocol >= 777 ? PUNCH : ARM_ANIMATION);
      interact(user, MAIN_HAND);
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
    assertEquals(LAST_PROTOCOL - FIRST_PROTOCOL + 1, reports);
  }

  @Test
  void constraintsKeepCorrectionAlternativesOnlyBeforeGameplay() {
    for (int protocol = FIRST_PROTOCOL; protocol <= LAST_PROTOCOL; protocol++) {
      var user = user(protocol);
      var constraints = new Constraints(user, check);
      linker.linkSubscriptionsIn(constraints);
      receive(user, CLIENT_TICK_END);
      MutableTeleportAcceptPacket accept = packet(user, TELEPORT_ACCEPT);
      if (protocol >= 777) accept.setPositionAndRotation(new PositionAndRotation(0, 64, 0, 0, 0));
      if (protocol == 768) receive(user, POSITION_LOOK);
      receive(user, TELEPORT_ACCEPT, accept);
      if (protocol >= 769 && protocol < 777) receive(user, POSITION_LOOK);
      MutablePlayerLookPacket turn = packet(user, LOOK);
      user.meta().movement().ignoreMovement(turn, IgnoredMovement.SERVER_ROTATION);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, turn));
      PacketEventBus.dispatch(new PacketSendEvent(user, WirePackets.createPlayPacket(PacketType.Server.VEHICLE_MOVE, protocol)));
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
      assertEquals(1, diagnostics.size());
      assertTrue(diagnostics.remove(0).contains("unexpected=ATTACK"));

      MutablePlayerLookPacket grounded = packet(user, LOOK);
      grounded.setOnGround(true);
      receive(user, LOOK, grounded);
      attack(user);
      animate(user);
      endWithConflict(user, "after=LOOK unexpected=ATTACK");
      receive(user, protocol == 768 ? HELD_ITEM_SLOT_IN : PLAYER_LOADED);
      receive(user, LOOK);
      attack(user);
      animate(user);
      endWithConflict(user, "after=LOOK unexpected=ATTACK");

      if (protocol < 777) {
        acknowledge(user, 31);
        endWithConflict(user, "missing POSITION_LOOK_OR_REPLY");
      }
      linker.removeSubscriptionsOf(constraints);
    }
  }

  @Test
  void aTurnSentBeforeTheFirstBoundaryCanStillBeAwaitingItsReply() {
    for (int protocol = FIRST_PROTOCOL; protocol <= LAST_PROTOCOL; protocol++) {
      var user = user(protocol);
      var constraints = new Constraints(user, check);
      linker.linkSubscriptionsIn(constraints);
      PacketEventBus.dispatch(new PacketSendEvent(user, WirePackets.createPlayPacket(PacketType.Server.PLAYER_ROTATION, protocol)));
      receive(user, CLIENT_TICK_END);
      MutablePlayerLookPacket turn = packet(user, LOOK);
      user.meta().movement().ignoreMovement(turn, IgnoredMovement.CANCEL);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, turn));
      attack(user);
      animate(user);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      linker.removeSubscriptionsOf(constraints);
    }
  }

  @Test
  void aMatchingAirborneRiderLookMayPrecedeTheServerTurn() throws Exception {
    forEachFeedbackProfile(user -> {
      PacketEventBus.dispatch(new PacketSendEvent(user,
        WirePackets.createPlayPacket(PacketType.Server.PLAYER_ROTATION, user.protocolVersion())));
      receive(user, LOOK);
      receive(user, VEHICLE_MOVE);
      receive(user, CLIENT_TICK_END);
      MutablePlayerLookPacket turn = packet(user, LOOK);
      user.meta().movement().ignoreMovement(turn, IgnoredMovement.FORWARD);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, turn));
      attack(user);
      animate(user);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);

      sendPing(user, 43);
      pong(user, 43);
      receive(user, LOOK);
      attack(user);
      endWithConflict(user, "after=LOOK unexpected=ATTACK");
    });
  }

  @Test
  void aTurnReplyCanArriveWhileMovementIsIgnored() {
    forEachProfile(user -> {
      for (var reason : List.of(IgnoredMovement.CANCEL, IgnoredMovement.FORWARD)) {
        PacketEventBus.dispatch(new PacketSendEvent(user,
          WirePackets.createPlayPacket(PacketType.Server.PLAYER_ROTATION, user.protocolVersion())));
        MutablePlayerLookPacket turn = packet(user, LOOK);
        user.meta().movement().ignoreMovement(turn, reason);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, turn));
        attack(user);
        animate(user);
        receive(user, POSITION);
        receive(user, CLIENT_TICK_END);
        assertTrue(diagnostics.isEmpty(), diagnostics::toString);

        MutablePlayerLookPacket regular = packet(user, LOOK);
        user.meta().movement().ignoreMovement(regular, reason);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, regular));
        attack(user);
        endWithConflict(user, "after=LOOK unexpected=ATTACK");
      }
    });
  }

  @Test
  void constraintsRequireEachPositionFirstTeleportToHaveItsOwnReply() {
    var user = monitor(768);
    receive(user, POSITION_LOOK);
    acknowledge(user, 31);
    receive(user, POSITION_LOOK);
    acknowledge(user, 32);
    receive(user, POSITION);
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty(), diagnostics::toString);

    receive(user, POSITION_LOOK);
    acknowledge(user, 33);
    acknowledge(user, 34);
    endWithConflict(user, "after=TELEPORT_ACCEPT unexpected=TELEPORT_ACCEPT");
    acknowledge(user, 35);
    receive(user, POSITION_LOOK);
    endWithConflict(user, "after=TICK_START unexpected=TELEPORT_ACCEPT");
  }

  @Test
  void eachVehicleCorrectionAllowsOneEarlyReply() {
    forEachProfile(user -> {
      for (int i = 0; i < 2; i++) {
        PacketEventBus.dispatch(new PacketSendEvent(user, WirePackets.createPlayPacket(PacketType.Server.VEHICLE_MOVE, user.protocolVersion())));
      }
      receive(user, LOOK); // Ordinary riding movement can precede both responses.
      receive(user, VEHICLE_MOVE);
      receive(user, CLIENT_TICK_END);
      receive(user, VEHICLE_MOVE);
      receive(user, VEHICLE_MOVE);
      attack(user);
      animate(user);
      receive(user, CLIENT_TICK_END);
      receive(user, VEHICLE_MOVE);
      endWithConflict(user, "unexpected=VEHICLE");

      mount(user, 42);
      teleportEntity(user, 42);
      receive(user, VEHICLE_MOVE);
      receive(user, CLIENT_TICK_END);
      teleportEntity(user, 51);
      receive(user, VEHICLE_MOVE);
      endWithConflict(user, "unexpected=VEHICLE");
    });
  }

  @Test
  void analogSteeringRequiresTheLocalPassengerAndExpiresWithTheMountReply() throws ReflectiveOperationException {
    var user = user(767);
    user.meta().abilities().setGameMode(GameMode.SURVIVAL);
    user.meta().abilities().unsynchronizedHealth = 20;
    linker.linkSubscriptionsIn(new Constraints(user, check));
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new EntityTracker());
      MutableMountEntityPacket mount = WirePackets.createPlayPacket(PacketType.Server.MOUNT, user.protocolVersion());
      mount.setEntityId(42);
      mount.setPassengerIds(new int[]{user.entityId() + 1});
      var other = PacketEventBus.dispatch(new PacketSendEvent(user, mount));
      assertTrue(receive(user, PLAYER_INPUT).isCancelled());
      PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, other.getLast()));
      mount.setPassengerIds(new int[]{user.entityId()});
      var local = PacketEventBus.dispatch(new PacketSendEvent(user, mount));
      assertFalse(receive(user, PLAYER_INPUT).isCancelled());
      PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, local.getLast()));
      // The client also ignores a mount for an unknown vehicle.
      assertFalse(user.meta().movement().isInVehicle());
      assertTrue(receive(user, PLAYER_INPUT).isCancelled());
      assertEquals(2, reports);
    }
  }

  @Test
  void digitalInputIsValidOnFoot() {
    var user = user(768);
    linker.linkSubscriptionsIn(new Constraints(user, check));
    assertFalse(receive(user, PLAYER_INPUT).isCancelled());
    assertEquals(0, reports);
  }

  @Test
  void removedVehiclePositionRepliesFollowTheClientProtocol() {
    forEachProfile(user -> {
      mount(user, 42);
      MutableEntityDestroyPacket remove = WirePackets.createPlayPacket(PacketType.Server.ENTITY_DESTROY, user.protocolVersion());
      remove.setEntityIds(new int[]{42});
      PacketEventBus.dispatch(new PacketSendEvent(user, remove));
      teleportEntity(user, 42);
      if (user.protocolVersion() < 777) {
        // A regular player teleport can be pending alongside the former-vehicle correction.
        if (user.protocolVersion() == 768) receive(user, POSITION_LOOK);
        acknowledge(user, 11);
        if (user.protocolVersion() > 768) receive(user, POSITION_LOOK);
      }
      receive(user, POSITION_LOOK);
      attack(user);
      animate(user);
      if (user.protocolVersion() < 777) receive(user, CLIENT_TICK_END);
      else endWithConflict(user, "unexpected=ATTACK");
      mount(user, 55);
      teleportEntity(user, 42);
      receive(user, POSITION_LOOK);
      attack(user);
      animate(user);
      endWithConflict(user, "unexpected=ATTACK");
    });
  }

  private void mount(User user, int entityId) {
    MutableMountEntityPacket mount = WirePackets.createPlayPacket(PacketType.Server.MOUNT, user.protocolVersion());
    mount.setEntityId(entityId);
    mount.setPassengerIds(new int[]{user.entityId()});
    PacketEventBus.dispatch(new PacketSendEvent(user, mount));
  }

  private void teleportEntity(User user, int entityId) {
    MutableEntityTeleportPacket teleport = WirePackets.createPlayPacket(PacketType.Server.ENTITY_TELEPORT, user.protocolVersion());
    teleport.setEntityId(entityId);
    PacketEventBus.dispatch(new PacketSendEvent(user, teleport));
  }

  @Test
  void keybindLoopsComposeWithFootAndPassengerMovementOnEveryLayout() {
    forEachProfile(user -> {
      int sequence = 0;
      boolean jumping = false;
      boolean sprinting = false;
      // Vary the six key loops independently. Carry input, sprint and prediction
      // history through every tick, including transitions between movement paths.
      for (int keys = 0; keys < 64; keys++) {
        for (int movement = 0; movement < 3; movement++) {
          if ((keys & 1) != 0) {
            receive(user, HELD_ITEM_SLOT_IN);
          }
          if ((keys & 2) != 0) {
            dig(user, PlayerDigAction.SWAP_HELD_ITEMS);
          }
          if ((keys & 4) != 0) {
            dig(user, PlayerDigAction.DROP_ITEM);
            if (user.protocolVersion() < VER_26_3) {
              animate(user);
            }
          }
          if ((keys & 8) != 0) {
            attack(user);
            animate(user);
          }
          if ((keys & 16) != 0) {
            interact(user, MAIN_HAND);
            use(user, USE_ITEM, ++sequence);
            interact(user, OFF_HAND);
            use(user, USE_ITEM, ++sequence, OFF_HAND);
          }
          if ((keys & 32) != 0 && user.protocolVersion() >= 769) {
            receive(user, PICK_ITEM_FROM_ENTITY);
          }

          jumping = !jumping;
          input(user, jumping);
          if (movement != 0) {
            receive(user, LOOK);
            if (movement == 2) {
              receive(user, VEHICLE_MOVE);
            }
          }
          if (movement != 1) {
            sprinting = !sprinting;
            command(user, sprinting ? PlayerAction.START_SPRINTING : PlayerAction.STOP_SPRINTING);
          }
          if (movement == 0) {
            receive(user, POSITION_LOOK);
          }
          receive(user, CLIENT_TICK_END);
          assertTrue(diagnostics.isEmpty(), "client " + user.protocolVersion() + " keys " + keys
            + " movement " + movement + " " + diagnostics);
        }
      }
    });
  }

  @Test
  void constraintsAllowBothMovementBranchesAndRejectMixedSprintOrder() {
    var user = user(778);
    user.meta().abilities().setAllowFlying(true);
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
    receive(user, CLIENT_TICK_END);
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
  void constraintsResumeAfterLoginAndRespawnWithOrWithoutPlayerLoaded() {
    for (int protocol = 768; protocol <= 773; protocol++) {
      var user = user(protocol);
      var constraints = new Constraints(user, check);
      linker.linkSubscriptionsIn(constraints);
      for (var type : List.of(PacketType.Server.LOGIN, PacketType.Server.RESPAWN)) {
        PacketEventBus.dispatch(new PacketSendEvent(user, WirePackets.createPlayPacket(type, protocol)));
        if (protocol >= 769) {
          receive(user, CLIENT_TICK_END);
          receive(user, PLAYER_INPUT);
          attack(user);
          receive(user, CLIENT_TICK_END);
          receive(user, PLAYER_LOADED);
        }
        receive(user, PLAYER_INPUT);
        attack(user);
        receive(user, CLIENT_TICK_END);
        assertTrue(diagnostics.isEmpty(), diagnostics::toString);
        receive(user, PLAYER_INPUT);
        attack(user);
        endWithConflict(user, "tick=1 after=INPUT unexpected=ATTACK");
      }
      linker.removeSubscriptionsOf(constraints);
    }
  }

  @Test
  void constraintsRespectTheLegacyPlayerLoadTimeout() {
    for (int protocol = 769; protocol <= 774; protocol++) {
      var user = user(protocol);
      var constraints = new Constraints(user, check);
      linker.linkSubscriptionsIn(constraints);
      PacketEventBus.dispatch(new PacketSendEvent(user, WirePackets.createPlayPacket(PacketType.Server.RESPAWN, protocol)));
      for (int tick = 1; tick < 60; tick++) receive(user, CLIENT_TICK_END);
      receive(user, PLAYER_INPUT);
      attack(user);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);

      receive(user, PLAYER_INPUT);
      attack(user);
      if (protocol == 774) {
        receive(user, CLIENT_TICK_END);
        assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      } else {
        endWithConflict(user, "tick=1 after=INPUT unexpected=ATTACK");
      }
      linker.removeSubscriptionsOf(constraints);
    }
  }

  @Test
  void constraintsPlaceLegacySneakChangesBeforeInput() {
    for (int protocol = 768; protocol <= 770; protocol++) {
      var user = user(protocol);
      user.meta().abilities().setAllowFlying(true);
      var constraints = new Constraints(user, check);
      linker.linkSubscriptionsIn(constraints);
      receive(user, CLIENT_TICK_END);
      flight(user, true);
      command(user, PlayerAction.PRESS_SHIFT_KEY);
      MutablePlayerInputPacket input = packet(user, PLAYER_INPUT);
      input.setInput(Input.none().withKeysSetTo(0, 0, false, true, false));
      receive(user, PLAYER_INPUT, input);
      receive(user, POSITION);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      receive(user, PLAYER_INPUT);
      command(user, PlayerAction.RELEASE_SHIFT_KEY);
      endWithConflict(user, "unexpected=SNEAK");
      linker.removeSubscriptionsOf(constraints);
    }
  }

  @Test
  void everyBundledTickEndReleaseHasAnAuditedClient() {
    var audited = List.of(
      Set.of("1.21.2", "1.21.3"), Set.of("1.21.4"), Set.of("1.21.5"), Set.of("1.21.6"),
      Set.of("1.21.7", "1.21.8"), Set.of("1.21.9", "1.21.10"), Set.of("1.21.11"),
      Set.of("26.1", "26.1.1", "26.1.2"), Set.of("26.2"), Set.of("26.3"), Set.of("26.4"), Set.of("26.4.1")
    );
    assertEquals(ClientTickEndPacket.FIRST_PROTOCOL, FIRST_PROTOCOL);
    assertEquals(LAST_PROTOCOL - FIRST_PROTOCOL + 1, audited.size());
    int next = FIRST_PROTOCOL;
    for (String line : Resources.resourceFromJarOrBuild("protocolversions").readLines()) {
      if (!line.startsWith("release ")) {
        continue;
      }
      String[] parts = line.substring("release ".length()).split(" is ", 2);
      int protocol = Integer.parseInt(parts[0]);
      if (protocol >= FIRST_PROTOCOL) {
        assertTrue(protocol <= LAST_PROTOCOL, "Review the new vanilla packet order for " + line);
        assertEquals(next++, protocol);
        assertEquals(audited.get(protocol - FIRST_PROTOCOL), Set.of(parts[1].split(",")),
          "Check the vanilla send sites for every patch release on " + protocol);
      }
    }
    assertEquals(LAST_PROTOCOL + 1, next);
  }

  @Test
  void constraintsSkipUnverifiedProtocolsEvenIfGivenATickMarker() {
    var supported = user(FIRST_PROTOCOL);
    for (int protocol : new int[]{FIRST_PROTOCOL - 1, LAST_PROTOCOL + 1}) {
      var user = user(protocol);
      var constraints = new Constraints(user, check);
      // Inject decoded packets without relying on a wire layout for the unsupported protocol.
      constraints.receiveTickEnd(user, packet(supported, CLIENT_TICK_END));
      constraints.receiveInput(packet(supported, PLAYER_INPUT));
      constraints.receiveUse(packet(supported, USE_ITEM));
      constraints.receiveTickEnd(user, packet(supported, CLIENT_TICK_END));
    }
    assertTrue(diagnostics.isEmpty());
  }

  @Test
  void constraintsDoNotCarryConflictsAcrossSessions() {
    var first = user(776);
    linker.linkSubscriptionsIn(new Constraints(first, check));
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
    var commands = new ConfigSection();
    commands.set("10", "kick test");
    check.configuration().setSettings(Map.of("thresholds", commands));
    var violation = constraints.buildViolation(user);
    assertEquals("thresholds", violation.threshold());
    assertEquals("sent unexpected packet", violation.message());
    assertEquals("PUNCH after INPUT on 26.4/778, out of order or repeated", violation.details());
    assertEquals(10, violation.addedViolationPoints());
    assertEquals(List.of("kick test"), check.configuration().settings().thresholdsBy(violation.threshold()).get(10));

    var experimental = new ConfigSection();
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
    for (int protocol = FIRST_PROTOCOL; protocol <= LAST_PROTOCOL; protocol++) {
      var user = user(protocol);
      user.meta().abilities().setAllowFlying(true);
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
  void inFlightInputAndPredictionsBelongToTheOldPlayerUntilRespawnIsProcessed() throws Exception {
    forEachFeedbackProfile(user -> {
      int protocol = user.protocolVersion();
      var respawn = WirePackets.createPlayPacket(PacketType.Server.RESPAWN, protocol);
      PacketEventBus.dispatch(new PacketSendEvent(user, respawn));
      if (protocol >= 769) {
        PacketEventBus.dispatch(new PacketSendEvent(user, respawn));
        receive(user, PLAYER_LOADED);
      }
      receive(user, CLIENT_TICK_END);
      use(user, USE_ITEM, 55);
      input(user, true);
      command(user, PlayerAction.START_SPRINTING);
      receive(user, CLIENT_TICK_END);
      sendPing(user, 17);
      pong(user, 17);
      if (protocol >= 769) {
        receive(user, PLAYER_LOADED);
      }
      use(user, USE_ITEM, 1);
      input(user, true);
      command(user, PlayerAction.START_SPRINTING);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      input(user, true);
      endWithConflict(user, "repeated input");
    });
  }

  @Test
  void constraintsCheckPredictionsAcrossHandsKindsTicksAndSignedWraparound() {
    var user = monitor(778);
    mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, Integer.MAX_VALUE);
    animate(user);
    receive(user, CLIENT_TICK_END);
    use(user, USE_ITEM_ON, Integer.MIN_VALUE);
    use(user, USE_ITEM_ON, Integer.MIN_VALUE + 1, OFF_HAND);
    use(user, USE_ITEM, Integer.MIN_VALUE + 2, OFF_HAND);
    receive(user, CLIENT_TICK_END);
    dig(user, PlayerDigAction.DROP_ITEM);
    mine(user, PlayerDigAction.STOP_DESTROY_BLOCK, Direction.DOWN, Integer.MIN_VALUE + 3);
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
    for (int protocol = FIRST_PROTOCOL; protocol <= LAST_PROTOCOL; protocol++) {
      var user = user(protocol);
      var constraints = new Constraints(user, check);
      linker.linkSubscriptionsIn(constraints);
      receive(user, CLIENT_TICK_END);
      for (int i = 0; i < 4; i++) {
        attack(user);
        receive(user, CHUNK_BATCH_RECEIVED);
        animate(user);
      }
      interact(user, MAIN_HAND);
      use(user, USE_ITEM, 1);
      interact(user, MAIN_HAND);
      use(user, USE_ITEM, 2);
      receive(user, CLIENT_TICK_END);
      dig(user, PlayerDigAction.STAB);
      if (protocol <= 776) animate(user);
      if (protocol < 774) endWithConflict(user, "unexpected=STAB");
      else receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty());

      animate(user);
      attack(user);
      attack(user);
      animate(user);
      endWithConflict(user, protocol >= 777 ? "missing PUNCH" : "missing SWING");
      attack(user);
      endWithConflict(user, "unexpected=TICK_END");
      if (protocol <= 776) {
        if (protocol < 774) attack(user);
        else dig(user, PlayerDigAction.STAB);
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
  void synchronousPacketsCannotSplitARequiredPairOrFollowRegularMovement() {
    forEachProfile(user -> {
      for (Client type : List.of(WINDOW_CLICK, CLOSE_WINDOW, ENCHANT_ITEM, SET_CREATIVE_SLOT,
        CLIENT_COMMAND, PONG, COOKIE_RESPONSE, UPDATE_SIGN, TAB_COMPLETE_IN)) {
        receive(user, type);
        attack(user);
        receive(user, type);
        animate(user);
        endWithConflict(user, user.protocolVersion() >= 777 ? "missing PUNCH" : "missing SWING");

        receive(user, POSITION);
        receive(user, type);
        endWithConflict(user, "after=MOVE unexpected=");
      }

      attack(user);
      receive(user, KEEP_ALIVE_IN);
      receive(user, CHUNK_BATCH_RECEIVED);
      animate(user);
      receive(user, POSITION);
      receive(user, KEEP_ALIVE_IN);
      receive(user, CHUNK_BATCH_RECEIVED);
      receive(user, CLIENT_TICK_END);
      receive(user, LOOK);
      receive(user, VEHICLE_MOVE);
      command(user, PlayerAction.START_SPRINTING);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);

      receive(user, LOOK);
      receive(user, WINDOW_CLICK);
      endWithConflict(user, "unexpected=WINDOW_CLICK");
      receive(user, LOOK);
      receive(user, VEHICLE_MOVE);
      receive(user, CLOSE_WINDOW);
      endWithConflict(user, "unexpected=MENU");
      receive(user, VEHICLE_MOVE);
      endWithConflict(user, "unexpected=VEHICLE");
    });
  }

  @Test
  void clientSettingsMayFollowMovementBeforeTickEnd() {
    forEachProfile(user -> {
      receive(user, POSITION);
      receive(user, SETTINGS);
      receive(user, CLIENT_TICK_END);

      receive(user, LOOK);
      receive(user, SETTINGS);
      receive(user, CLIENT_TICK_END);

      receive(user, LOOK);
      receive(user, VEHICLE_MOVE);
      receive(user, SETTINGS);
      receive(user, CLIENT_TICK_END);

      receive(user, LOOK);
      receive(user, VEHICLE_MOVE);
      command(user, PlayerAction.START_SPRINTING);
      receive(user, SETTINGS);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);

      attack(user);
      receive(user, SETTINGS);
      animate(user);
      endWithConflict(user, user.protocolVersion() >= 777 ? "missing PUNCH" : "missing SWING");

      receive(user, POSITION);
      receive(user, SETTINGS);
      attack(user);
      endWithConflict(user, "after=SETTINGS unexpected=ATTACK");

      receive(user, POSITION);
      receive(user, SETTINGS);
      receive(user, POSITION);
      endWithConflict(user, "after=SETTINGS unexpected=MOVE");

      receive(user, LOOK);
      receive(user, SETTINGS);
      receive(user, VEHICLE_MOVE);
      endWithConflict(user, "after=SETTINGS unexpected=VEHICLE");
    });
  }

  @Test
  void firstMatchedReplyAfterTickEndConfirmsEarlySlotChanges() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(Modules.feedback());
      forEachProfile(user -> {
        sendPing(user, 7);
        receive(user, POSITION);
        receive(user, CLIENT_TICK_END);
        receive(user, HELD_ITEM_SLOT_IN);
        receive(user, CHUNK_BATCH_RECEIVED);
        pong(user, 7);
        assertTrue(diagnostics.isEmpty());
        assertEquals(0, user.meta().connection().feedbackQueue().size());
        endWithConflict(user, "after=TICK_END unexpected=SLOT");

        receive(user, LOOK);
        receive(user, CLIENT_TICK_END);
        sendPing(user, 8);
        pong(user, 7); // A duplicate cannot close the interval.
        receive(user, HELD_ITEM_SLOT_IN);
        pong(user, 8);
        endWithConflict(user, "slot change before first matched PONG");

        // An idle client also establishes a boundary with CLIENT_TICK_END.
        receive(user, CLIENT_TICK_END);
        Packet cookie = KeyGenerators.COOKIE.packetFor(user, 9);
        PacketEventBus.dispatch(new PacketSendEvent(user, cookie));
        receive(user, HELD_ITEM_SLOT_IN);
        PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, cookie));
        endWithConflict(user, "slot change before first matched COOKIE");

        sendPing(user, 10);
        receive(user, HELD_ITEM_SLOT_IN);
        receive(user, PLAYER_INPUT);
        attack(user);
        pong(user, 10);
        endWithConflict(user, "after=INPUT unexpected=ATTACK");
      });
    }
  }

  @Test
  void firstMatchedReplyChecksGameplayAcrossTickEnd() throws Exception {
    forEachFeedbackProfile(user -> {
      int protocol = user.protocolVersion();
      user.meta().abilities().setAllowFlying(true);
      expectBeforeFeedback(user, "FLIGHT_ON", () -> flight(user, true));
      expectBeforeFeedback(user, "FLIGHT_OFF", () -> flight(user, false));
      expectBeforeFeedback(user, "INTERACT_AT", () -> interact(user, MAIN_HAND));
      expectBeforeFeedback(user, "ATTACK", () -> {
        attack(user);
        animate(user);
      });
      if (protocol >= 775) {
        user.meta().abilities().recordGameMode(GameMode.SPECTATOR).run();
        Client type = protocol == 775 ? SPECTATE_ENTITY : SPECTATOR_ACTION;
        Packet spectate = roundTrip(SERVERBOUND, type, protocol, out -> VARINT.encode(out, protocol == 775 ? 0 : 1));
        expectBeforeFeedback(user, "SPECTATE", () -> receive(user, type, spectate));
      }
      if (protocol >= 776) {
        expectBeforeFeedback(user, "SPECTATE", () -> receive(user, SPECTATOR_ACTION));
      }
      if (protocol >= 777) {
        expectBeforeFeedback(user, "PUNCH", () -> receive(user, PUNCH));
      }
      expectBeforeFeedback(user, "USE_ITEM_ON", () -> use(user, USE_ITEM_ON, 1));
      expectBeforeFeedback(user, "USE_ITEM", () -> use(user, USE_ITEM, 2));
      expectBeforeFeedback(user, "SPRINT", () -> command(user, PlayerAction.START_SPRINTING));
      expectBeforeFeedback(user, "FALL_FLYING", () -> command(user, PlayerAction.START_FALL_FLYING));
      if (protocol < 771) {
        expectBeforeFeedback(user, "SNEAK", () -> command(user, PlayerAction.PRESS_SHIFT_KEY));
      }
    });
  }

  @Test
  void firstMatchedReplyChecksDigActionsAndTheirRequiredAnimations() throws Exception {
    forEachFeedbackProfile(user -> {
      expectBeforeFeedback(user, "SWAP", () -> dig(user, PlayerDigAction.SWAP_HELD_ITEMS));
      expectBeforeFeedback(user, "DROP", () -> dig(user, PlayerDigAction.DROP_ITEM));
      expectBeforeFeedback(user, "DROP", () -> dig(user, PlayerDigAction.DROP_ALL_ITEMS));
      expectBeforeFeedback(user, "RELEASE", () -> dig(user, PlayerDigAction.RELEASE_USE_ITEM));
      expectBeforeFeedback(user, "START_DESTROY", () -> {
        mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.UP, 1);
        animate(user);
      });
      expectBeforeFeedback(user, "STOP_DESTROY", () -> {
        mine(user, PlayerDigAction.STOP_DESTROY_BLOCK, Direction.UP, 2);
        animate(user);
      });
      if (user.protocolVersion() >= 774) {
        expectBeforeFeedback(user, "STAB", () -> {
          dig(user, PlayerDigAction.STAB);
          if (user.protocolVersion() < 777) {
            animate(user);
          }
        });
      }
      if (user.protocolVersion() >= 777) {
        expectBeforeFeedback(user, "CHANGE_DIRECTION", () -> {
          mine(user, PlayerDigAction.CHANGE_DESTROY_DIRECTION, Direction.UP, 0);
          animate(user);
        });
      } else {
        expectBeforeFeedback(user, "ABORT", () -> mine(user, PlayerDigAction.ABORT_DESTROY_BLOCK, Direction.DOWN, 0));
      }
      expectBeforeFeedback(user, "ABORT", () -> {
        mine(user, PlayerDigAction.ABORT_DESTROY_BLOCK, Direction.NORTH, 0);
        mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 3);
        animate(user);
      });
    });
  }

  @Test
  void feedbackAllowsScreenActionsAndServerCorrections() throws Exception {
    forEachFeedbackProfile(user -> {
      sendPing(user, 1);
      command(user, PlayerAction.STOP_SLEEPING);
      receive(user, WINDOW_CLICK);
      if (user.protocolVersion() < 777) {
        receive(user, ARM_ANIMATION);
      }
      pong(user, 1);
      receive(user, CLIENT_TICK_END);

      if (user.protocolVersion() >= 777) {
        sendPing(user, 2);
        MutableTeleportAcceptPacket accept = packet(user, TELEPORT_ACCEPT);
        accept.setTeleportId(42);
        accept.setPositionAndRotation(new PositionAndRotation(0, 64, 0, 0, 0));
        receive(user, TELEPORT_ACCEPT, accept);
        mine(user, PlayerDigAction.ABORT_DESTROY_BLOCK, Direction.DOWN, 0);
        pong(user, 2);
        receive(user, CLIENT_TICK_END);

        sendPing(user, 3);
        mine(user, PlayerDigAction.ABORT_DESTROY_BLOCK, Direction.DOWN, 0);
        if (user.protocolVersion() >= 778) {
          dig(user, PlayerDigAction.CANCEL_USE_ITEM);
        }
        pong(user, 3);
        receive(user, CLIENT_TICK_END);
      }
    });
  }

  @Test
  void gameplayBetweenRepliesOnlyCountsBeforeTheFirstMatchInTheSameTick() throws Exception {
    forEachFeedbackProfile(user -> {
      sendPing(user, 1);
      attack(user);
      animate(user);
      pong(user, 123); // Unmatched.
      receive(user, POSITION);
      receive(user, CLIENT_TICK_END);

      pong(user, 1);
      sendPing(user, 2);
      use(user, USE_ITEM, 1);
      pong(user, 2);
      receive(user, CLIENT_TICK_END);

      user.meta().abilities().hasViewEntity = true;
      sendPing(user, 3);
      interact(user, MAIN_HAND);
      pong(user, 3);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      user.meta().abilities().hasViewEntity = false;
      expectBeforeFeedback(user, "INTERACT_AT", () -> interact(user, MAIN_HAND));
    });
  }

  @Test
  void feedbackExemptsOnlyMountedCommandsAndReportsTheFirstGameplayAction() throws Exception {
    forEachFeedbackProfile(user -> {
      mount(user, 42);
      sendPing(user, 1);
      command(user, PlayerAction.OPEN_INVENTORY);
      command(user, PlayerAction.START_RIDING_JUMP);
      command(user, PlayerAction.START_SPRINTING);
      pong(user, 1);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);

      Packet cookie = KeyGenerators.COOKIE.packetFor(user, 2);
      PacketEventBus.dispatch(new PacketSendEvent(user, cookie));
      command(user, PlayerAction.OPEN_INVENTORY);
      attack(user);
      animate(user);
      interact(user, MAIN_HAND);
      PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, cookie));
      endWithConflict(user, "after=OPEN_INVENTORY unexpected=ATTACK");

      var movement = user.meta().movement();
      var horse = new Entity(42, new EntityTypeData("Horse", HitboxSize.of(1.4F, 1.6F), 1, true, 0), false);
      horse.setPosition(0, 64, 0);
      movement.setLastPosition(new Position(0, 64, 0));
      movement.setVehicle(horse);
      MutableMountEntityPacket dismount = WirePackets.createPlayPacket(PacketType.Server.MOUNT, user.protocolVersion());
      dismount.setEntityId(42);
      dismount.setPassengerIds(new int[0]);
      PacketEventBus.dispatch(new PacketSendEvent(user, dismount));
      sendPing(user, 3);
      command(user, PlayerAction.STOP_SPRINTING);
      pong(user, 3);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);

      movement.dismountRidingEntity("Dismount", false);
      expectBeforeFeedback(user, "SPRINT", () -> command(user, PlayerAction.START_SPRINTING));
    });
  }

  private void forEachFeedbackProfile(Consumer<User> scenario) throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(Modules.feedback());
      forEachProfile(scenario);
    }
  }

  private void expectBeforeFeedback(User user, String action, Runnable sendAction) {
    sendPing(user, 7);
    receive(user, POSITION);
    receive(user, CLIENT_TICK_END);
    sendAction.run();
    pong(user, 7);
    endWithConflict(user, "after=TICK_END unexpected=" + action + " ");
  }

  @Test
  void slotChangesRequireConfirmationBeforeTheNextTickBoundary() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(Modules.feedback());
      forEachProfile(user -> {
        receive(user, POSITION);
        receive(user, CLIENT_TICK_END);
        sendPing(user, 7);
        receive(user, HELD_ITEM_SLOT_IN);
        pong(user, 123); // Unmatched.
        keepAliveReply(user, 81L);
        receive(user, CLIENT_TICK_END);
        pong(user, 7); // Too late to confirm the previous slot.
        receive(user, HELD_ITEM_SLOT_IN);
        sendPing(user, 8);
        pong(user, 8); // The first valid reply already preceded the slot.
        receive(user, CLIENT_TICK_END);

        user.meta().abilities().hasViewEntity = true;
        sendPing(user, 9);
        receive(user, HELD_ITEM_SLOT_IN);
        pong(user, 9);
        receive(user, CLIENT_TICK_END);
        user.meta().abilities().hasViewEntity = false;

        sendPing(user, 10);
        receive(user, HELD_ITEM_SLOT_IN);
        receive(user, CONFIGURATION_ACK);
        pong(user, 10);
        receive(user, CLIENT_TICK_END);
        assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      });
    }
  }

  @Test
  void keepAliveWaitsForLaterClientThreadFeedbackAndACompleteTick() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(Modules.feedback());
      forEachProfile(user -> {
        sendPing(user, 7);
        sendKeepAlive(user, 81L);
        pong(user, 7); // The client may have received this ping before the keepalive.
        pong(user, 123); // No matching server request.
        receive(user, CLIENT_TICK_END);
        receive(user, CLIENT_TICK_END);
        sendPing(user, 8);
        pong(user, 8);
        receive(user, CLIENT_TICK_END);
        keepAliveReply(user, 81L); // May have been deferred while polling window events.
        receive(user, CLIENT_TICK_END);
        assertTrue(diagnostics.isEmpty(), diagnostics::toString);

        sendKeepAlive(user, 82L);
        sendPing(user, 9);
        pong(user, 9);
        keepAliveReply(user, 81L);
        receive(user, CLIENT_TICK_END);
        endWithConflict(user, "unexpected=KEEP_ALIVE");
        receive(user, CLIENT_TICK_END);

        sendKeepAlive(user, 83L);
        sendPing(user, 10);
        pong(user, 10);
        sendKeepAlive(user, 83L); // The earlier pong cannot establish receipt of the duplicate.
        receive(user, CLIENT_TICK_END);
        keepAliveReply(user, 83L);
        receive(user, CLIENT_TICK_END);
        keepAliveReply(user, 83L);
        sendKeepAlive(user, 84L);
        sendPing(user, 11);
        pong(user, 11);
        receive(user, CONFIGURATION_ACK);
        receive(user, CLIENT_TICK_END);
        receive(user, CLIENT_TICK_END);
      });
    }
  }

  @Test
  void keepAlivesHaveIndependentDeadlinesEvenWhenIdsAreReused() throws Exception {
    forEachFeedbackProfile(user -> {
      sendKeepAlive(user, 91L);
      sendKeepAlive(user, 92L);
      sendPing(user, 7);
      keepAliveReply(user, 92L);
      pong(user, 7);
      receive(user, CLIENT_TICK_END);
      sendPing(user, 8);
      pong(user, 8);
      endWithConflict(user, "missing reply to 91 ");

      sendKeepAlive(user, 93L);
      sendPing(user, 9);
      sendKeepAlive(user, 93L);
      pong(user, 9);
      keepAliveReply(user, 93L);
      receive(user, CLIENT_TICK_END);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      sendPing(user, 10);
      pong(user, 10);
      receive(user, CLIENT_TICK_END);
      endWithConflict(user, "missing reply to 93 ");

      sendKeepAlive(user, 94L);
      sendPing(user, 11);
      keepAliveReply(user, 94L);
      sendKeepAlive(user, 94L);
      pong(user, 11);
      receive(user, CLIENT_TICK_END);
      receive(user, CLIENT_TICK_END);
      keepAliveReply(user, 94L);
    });
  }

  private void sendKeepAlive(User user, long id) {
    Packet packet = roundTrip(CLIENTBOUND, PacketType.Server.KEEP_ALIVE_OUT, user.protocolVersion(), out -> out.writeLong(id));
    PacketEventBus.dispatch(new PacketSendEvent(user, packet));
  }

  private void keepAliveReply(User user, long id) {
    receive(user, KEEP_ALIVE_IN, roundTrip(SERVERBOUND, KEEP_ALIVE_IN, user.protocolVersion(), out -> out.writeLong(id)));
  }

  private void sendPing(User user, int id) {
    Packet packet = roundTrip(CLIENTBOUND, PacketType.Server.PING, user.protocolVersion(), out -> out.writeInt(id));
    PacketEventBus.dispatch(new PacketSendEvent(user, packet));
  }

  private void pong(User user, int id) {
    receive(user, PONG, roundTrip(SERVERBOUND, PONG, user.protocolVersion(), out -> out.writeInt(id)));
  }

  @Test
  void synchronousPacketsCannotSplitTeleportRepliesOrQuickCraft() {
    forEachProfile(user -> {
      if (user.protocolVersion() == 768) {
        receive(user, POSITION_LOOK);
        receive(user, WINDOW_CLICK);
        acknowledge(user, 12);
        endWithConflict(user, "unexpected=WINDOW_CLICK");
      } else if (user.protocolVersion() < 777) {
        acknowledge(user, 12);
        receive(user, PONG);
        receive(user, POSITION_LOOK);
        endWithConflict(user, "missing POSITION_LOOK_OR_REPLY");
      }
      drag(user, -999, 0);
      drag(user, 2, 1);
      receive(user, CLOSE_WINDOW);
      endWithConflict(user, "interrupted quick craft");
      drag(user, -999, 0);
      receive(user, PLAYER_INPUT);
      endWithConflict(user, "interrupted quick craft");
      receive(user, POSITION);
      drag(user, -999, 0);
      endWithConflict(user, "unexpected=WINDOW_CLICK");
    });
  }

  @Test
  void wakeUpAndPauseBelongToScreenInput() {
    forEachProfile(user -> {
      command(user, PlayerAction.STOP_SLEEPING);
      receive(user, HELD_ITEM_SLOT_IN);
      receive(user, PLAYER_INPUT);
      receive(user, CLIENT_TICK_END);
      attack(user);
      animate(user);
      command(user, PlayerAction.STOP_SLEEPING);
      endWithConflict(user, "unexpected=LEAVE_BED");
      if (user.protocolVersion() >= 778) {
        dig(user, PlayerDigAction.ABORT_DESTROY_BLOCK);
        dig(user, PlayerDigAction.CANCEL_USE_ITEM);
        receive(user, CLIENT_TICK_END);
        use(user, USE_ITEM, 1);
        dig(user, PlayerDigAction.CANCEL_USE_ITEM);
        endWithConflict(user, "unexpected=CANCEL_USE");
        receive(user, POSITION);
        dig(user, PlayerDigAction.CANCEL_USE_ITEM);
        endWithConflict(user, "unexpected=CANCEL_USE");
      }
    });
  }

  @Test
  void downAbortIsAReplacementOrTheEndOfMiningUntilScreenChangesCanAbort() {
    forEachProfile(user -> {
      mine(user, PlayerDigAction.ABORT_DESTROY_BLOCK, Direction.DOWN, 0);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 1);
      animate(user);
      receive(user, CLIENT_TICK_END);
      mine(user, PlayerDigAction.ABORT_DESTROY_BLOCK, Direction.DOWN, 0);
      receive(user, PLAYER_INPUT);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);

      mine(user, PlayerDigAction.ABORT_DESTROY_BLOCK, Direction.DOWN, 0);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.EAST, 2);
      animate(user);
      if (user.protocolVersion() < 777) endWithConflict(user, "replacement face");
      else receive(user, CLIENT_TICK_END);
      mine(user, PlayerDigAction.ABORT_DESTROY_BLOCK, Direction.DOWN, 0);
      use(user, USE_ITEM_ON, 3);
      if (user.protocolVersion() < 777) endWithConflict(user, "unexpected=USE_ITEM_ON");
      else receive(user, CLIENT_TICK_END);
      receive(user, POSITION);
      dig(user, PlayerDigAction.ABORT_DESTROY_BLOCK);
      endWithConflict(user, "unexpected=ABORT");
      attack(user);
      animate(user);
      dig(user, PlayerDigAction.ABORT_DESTROY_BLOCK);
      command(user, PlayerAction.START_SPRINTING);
      receive(user, CLIENT_TICK_END);
      input(user, true);
      dig(user, PlayerDigAction.ABORT_DESTROY_BLOCK);
      if (user.protocolVersion() < 778) endWithConflict(user, "unexpected=ABORT");
      else receive(user, CLIENT_TICK_END);
    });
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
    receive(user, USE_ENTITY, at);
    interaction(user, EntityUseAction.INTERACT, OFF_HAND, false);
    endWithConflict(user, "missing matching interact-at");
  }

  @Test
  void releaseDrainsClicksButStillAllowsHeldMining() {
    forEachProfile(user -> {
      dig(user, PlayerDigAction.RELEASE_USE_ITEM);
      use(user, USE_ITEM, 1);
      endWithConflict(user, "after=RELEASE unexpected=USE_ITEM");
      dig(user, PlayerDigAction.RELEASE_USE_ITEM);
      use(user, USE_ITEM_ON, 2);
      endWithConflict(user, "after=RELEASE unexpected=USE_ITEM_ON");
      dig(user, PlayerDigAction.RELEASE_USE_ITEM);
      interact(user, MAIN_HAND);
      endWithConflict(user, "after=RELEASE unexpected=INTERACT_AT");
      dig(user, PlayerDigAction.RELEASE_USE_ITEM);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 3);
      animate(user);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void rightClicksStartWithTheMainHandAndFallBackInTheSameHand() {
    forEachProfile(user -> {
      // The main hand may be empty when aiming at air.
      use(user, USE_ITEM, 1, OFF_HAND);
      receive(user, CLIENT_TICK_END);
      for (int i = 0; i < 2; i++) {
        interact(user, MAIN_HAND);
        use(user, USE_ITEM, 2 + i * 2);
        interact(user, OFF_HAND);
        use(user, USE_ITEM, 3 + i * 2, OFF_HAND);
      }
      receive(user, CLIENT_TICK_END);
      use(user, USE_ITEM_ON, 6);
      use(user, USE_ITEM_ON, 7, OFF_HAND);
      use(user, USE_ITEM, 8, OFF_HAND);
      use(user, USE_ITEM_ON, 9);
      use(user, USE_ITEM, 10);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);

      interact(user, OFF_HAND);
      endWithConflict(user, "missing main hand interaction");
      interact(user, MAIN_HAND);
      interact(user, OFF_HAND);
      interact(user, OFF_HAND);
      endWithConflict(user, "missing main hand interaction");
      use(user, USE_ITEM_ON, 11, OFF_HAND);
      endWithConflict(user, "missing main hand interaction");
      use(user, USE_ITEM_ON, 12);
      use(user, USE_ITEM, 13, OFF_HAND);
      endWithConflict(user, "item hand changed");
      interact(user, MAIN_HAND);
      use(user, USE_ITEM, 14, OFF_HAND);
      endWithConflict(user, "item hand changed");
      interact(user, MAIN_HAND);
      use(user, USE_ITEM, 15);
      use(user, USE_ITEM, 16);
      endWithConflict(user, "missing matching interaction");
      use(user, USE_ITEM, 17);
      interact(user, MAIN_HAND);
      endWithConflict(user, "interaction after untargeted use");
      use(user, USE_ITEM, 18);
      use(user, USE_ITEM_ON, 19);
      endWithConflict(user, "unexpected=USE_ITEM_ON");
    });
  }

  @Test
  void queuedExperienceBottleThrowsCanSwingAfterEachUseInEitherHand() {
    forEachProfile(user -> {
      int protocol = user.protocolVersion();
      int sequence = 1;
      for (PlayerHand hand : List.of(MAIN_HAND, OFF_HAND)) {
        var bottles = new ItemStack(MinecraftKey.withDefaultNamespace("experience_bottle"), 6, protocol);
        Map<Integer, ItemStack> hands = new HashMap<>();
        hands.put(36, hand == MAIN_HAND ? bottles : null);
        hands.put(45, hand == OFF_HAND ? bottles : null);
        user.meta().inventory().playerInventory().update(protocol, 0, false, hands, false, null).run();

        // A miss skips an empty main hand. A block or entity is always tried with it first.
        for (int click = 0; click < 2; click++) {
          throwExperienceBottle(user, hand, sequence++);
        }
        receive(user, CLIENT_TICK_END);
        for (int click = 0; click < 2; click++) {
          use(user, USE_ITEM_ON, sequence++);
          if (hand == OFF_HAND) {
            use(user, USE_ITEM_ON, sequence++, OFF_HAND);
          }
          throwExperienceBottle(user, hand, sequence++);
        }
        receive(user, CLIENT_TICK_END);
        for (int click = 0; click < 2; click++) {
          interact(user, MAIN_HAND);
          if (hand == OFF_HAND) {
            interact(user, OFF_HAND);
          }
          throwExperienceBottle(user, hand, sequence++);
        }
        receive(user, CLIENT_TICK_END);
        assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      }
    });
  }

  private void throwExperienceBottle(User user, PlayerHand hand, int sequence) {
    use(user, USE_ITEM, sequence, hand);
    // ExperienceBottleItem returns SUCCESS. From 26.3 the swing is local.
    if (user.protocolVersion() < VER_26_3) {
      MutableArmAnimationPacket swing = packet(user, ARM_ANIMATION);
      swing.setHand(hand);
      receive(user, ARM_ANIMATION, swing);
    }
  }

  @Test
  void fillingBottlesWithAFullInventoryCanSwingTwicePerClick() {
    var user = monitor(774);
    Map<Integer, ItemStack> contents = new HashMap<>();
    for (int slot = 9; slot <= 44; slot++) {
      contents.put(slot, new ItemStack(MinecraftKey.withDefaultNamespace("stone"), 64, 774));
    }
    contents.put(36, new ItemStack(MinecraftKey.withDefaultNamespace("glass_bottle"), 8, 774));
    user.meta().inventory().playerInventory().update(774, 0, true, contents, true, null).run();

    int sequence = 1;
    for (int click = 0; click < 2; click++) {
      use(user, USE_ITEM_ON, sequence++);
      receive(user, ARM_ANIMATION); // ItemUtils.createFilledResult drops the water bottle during prediction.
      use(user, USE_ITEM, sequence++);
      receive(user, ARM_ANIMATION); // Successful use.
    }
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty(), diagnostics::toString);
  }

  @Test
  void itemFallbackDoesNotDependOnTheLastKnownStack() {
    forEachProfile(user -> {
      int protocol = user.protocolVersion();
      int sequence = 1;
      for (MinecraftKey item : ItemRegistry.forProtocol(protocol).itemIds().keySet()) {
        setHotbarItem(user, 0, item.path().equals("air") ? null : item.path());
        use(user, USE_ITEM_ON, sequence++);
        if (protocol < VER_26_3) {
          receive(user, ARM_ANIMATION);
        }
        use(user, USE_ITEM, sequence++);
        receive(user, CLIENT_TICK_END);
        assertTrue(diagnostics.isEmpty(), () -> "client " + protocol + " item " + item + " " + diagnostics);
      }
    });
  }

  @Test
  void predictedDropsSwingTheMainHandEvenForOffhandUses() {
    forEachProfile(user -> {
      if (user.protocolVersion() >= VER_26_3) {
        return;
      }
      use(user, USE_ITEM_ON, 1);
      use(user, USE_ITEM, 2);
      use(user, USE_ITEM_ON, 3, OFF_HAND);
      receive(user, ARM_ANIMATION);
      use(user, USE_ITEM, 4, OFF_HAND);
      receive(user, CLIENT_TICK_END);

      interact(user, MAIN_HAND);
      use(user, USE_ITEM, 5);
      interact(user, OFF_HAND);
      receive(user, ARM_ANIMATION);
      use(user, USE_ITEM, 6, OFF_HAND);
      receive(user, CLIENT_TICK_END);

      // Binding a stacked offhand compass to a lodestone can drop it inside useItemOn.
      use(user, USE_ITEM_ON, 7);
      use(user, USE_ITEM, 8);
      receive(user, ARM_ANIMATION);
      use(user, USE_ITEM_ON, 9, OFF_HAND);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void aDropSwingCannotReplaceOrReuseAnInteraction() {
    forEachProfile(user -> {
      if (user.protocolVersion() >= VER_26_3) {
        use(user, USE_ITEM_ON, 1);
        receive(user, PUNCH);
        use(user, USE_ITEM, 2);
        endWithConflict(user, "missing matching interaction");
        return;
      }
      use(user, USE_ITEM_ON, 1);
      receive(user, ARM_ANIMATION);
      use(user, USE_ITEM, 2, OFF_HAND);
      endWithConflict(user, "item hand changed");

      use(user, USE_ITEM_ON, 3);
      MutableArmAnimationPacket offhand = packet(user, ARM_ANIMATION);
      offhand.setHand(OFF_HAND);
      receive(user, ARM_ANIMATION, offhand);
      use(user, USE_ITEM, 4);
      endWithConflict(user, "missing matching interaction");

      use(user, USE_ITEM_ON, 5);
      receive(user, ARM_ANIMATION);
      receive(user, ARM_ANIMATION);
      use(user, USE_ITEM, 6);
      endWithConflict(user, "missing matching interaction");

      interact(user, MAIN_HAND);
      receive(user, ARM_ANIMATION);
      use(user, USE_ITEM, 7);
      receive(user, ARM_ANIMATION);
      use(user, USE_ITEM, 8);
      endWithConflict(user, "missing matching interaction");

      use(user, USE_ITEM_ON, 9);
      receive(user, ARM_ANIMATION);
      receive(user, SETTINGS);
      use(user, USE_ITEM, 10);
      endWithConflict(user, "missing matching interaction");

      interact(user, MAIN_HAND);
      receive(user, ARM_ANIMATION);
      interact(user, OFF_HAND);
      endWithConflict(user, "missing main hand interaction");
    });
  }

  @Test
  void attackRequiresInteractionBeforeItemUseUnlessEntityRangeIsUncertain() {
    forEachProfile(user -> {
      setHotbarItem(user, 0, "stone");
      var type = new EntityTypeData("player", HitboxSize.of(0.6f, 1.8f), 0, true, 0);
      user.meta().connection().enterEntity(new Entity(0, type, false));
      attack(user);
      animate(user);
      use(user, USE_ITEM, 1);
      endWithConflict(user, "missing matching interaction");
      attack(user);
      animate(user);
      interact(user, MAIN_HAND);
      use(user, USE_ITEM, 2);
      receive(user, CLIENT_TICK_END);
      receive(user, HELD_ITEM_SLOT_IN);
      attack(user);
      animate(user);
      use(user, USE_ITEM, 3);
      if (user.protocolVersion() >= 774) {
        receive(user, CLIENT_TICK_END); // The earlier pick may have used a different item range.
        var sword = new ItemStack(MinecraftKey.withDefaultNamespace("iron_sword"), 1, user.protocolVersion());
        var range = ItemComponentValue.fields(Map.of("max_reach", ItemComponentValue.of(5.0F)));
        sword.setComponents(ItemComponentPatch.EMPTY.with(MinecraftKey.withDefaultNamespace("attack_range"), range));
        user.meta().inventory().playerInventory().update(user.protocolVersion(), 0, false, Map.of(36, sword), false, null).run();
        attack(user);
        animate(user);
        use(user, USE_ITEM, 4);
        receive(user, CLIENT_TICK_END);
        setHotbarItem(user, 0, "iron_spear");
        dig(user, PlayerDigAction.STAB);
        if (user.protocolVersion() < 777) animate(user);
        use(user, USE_ITEM, 5);
        receive(user, CLIENT_TICK_END);
      } else {
        endWithConflict(user, "missing matching interaction");
      }
    });
  }

  @Test
  void pickingAnInflatedProjectileBoxDoesNotGuaranteeInteractionRange() {
    forEachProfile(user -> {
      setHotbarItem(user, 0, "stone");
      var projectile = new EntityTypeData("fireball", HitboxSize.of(1f, 1f), 0, false, 0);
      var target = new Entity(0, projectile, false);
      for (int click = 1; click <= 4; click++) {
        if (click == 2) {
          user.meta().connection().enterEntity(target);
        } else if (click == 3) {
          target.setTypeData(new EntityTypeData("player", HitboxSize.of(0.6f, 1.8f), 0, true, 0));
          target.clientSynchronized = false;
        } else if (click == 4) {
          target.clientSynchronized = true;
          user.meta().abilities().hasViewEntity = true;
        }
        attack(user);
        animate(user);
        use(user, USE_ITEM, click);
        if (user.protocolVersion() >= 774) {
          receive(user, CLIENT_TICK_END);
        } else {
          endWithConflict(user, "missing matching interaction");
        }
      }
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      interact(user, MAIN_HAND);
      use(user, USE_ITEM, 5);
      use(user, USE_ITEM, 6);
      endWithConflict(user, "missing matching interaction");
    });
  }

  @Test
  void shiftIsConstantAcrossEntityActionsButMayChangeNextTick() {
    forEachProfile(user -> {
      interaction(user, EntityUseAction.INTERACT_AT, MAIN_HAND, true);
      if (user.protocolVersion() < 775) {
        interaction(user, EntityUseAction.INTERACT, MAIN_HAND, false);
        endWithConflict(user, "shift changed");
        interaction(user, EntityUseAction.ATTACK, null, false);
        animate(user);
        interaction(user, EntityUseAction.INTERACT_AT, MAIN_HAND, true);
        endWithConflict(user, "shift changed");
        interaction(user, EntityUseAction.INTERACT_AT, MAIN_HAND, true);
        interaction(user, EntityUseAction.INTERACT, MAIN_HAND, true);
      }
      interaction(user, EntityUseAction.INTERACT_AT, OFF_HAND, false);
      endWithConflict(user, "shift changed");
      attack(user);
      animate(user);
      // The standalone attack packet carries no shift flag.
      if (user.protocolVersion() >= 775) interaction(user, EntityUseAction.INTERACT_AT, MAIN_HAND, true);
      else interact(user, MAIN_HAND);
      receive(user, CLIENT_TICK_END);
      interact(user, MAIN_HAND);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void legacyInteractAtRequiresFallbackOnlyForKnownNonConsumingTargets() {
    for (int protocol = FIRST_PROTOCOL; protocol <= 774; protocol++) {
      var user = user(protocol);
      var constraints = new Constraints(user, check);
      linker.linkSubscriptionsIn(constraints);
      receive(user, CLIENT_TICK_END);
      interaction(user, EntityUseAction.INTERACT_AT, MAIN_HAND, false);
      receive(user, CLIENT_TICK_END); // Unknown target.
      var type = new EntityTypeData("armor_stand", HitboxSize.of(0.5f, 1.975f), 0, true, 0);
      var target = new Entity(0, type, false);
      user.meta().connection().enterEntity(target);
      interaction(user, EntityUseAction.INTERACT_AT, MAIN_HAND, false);
      receive(user, CLIENT_TICK_END); // Armor stand consumed interactAt.
      interact(user, MAIN_HAND); // A name tag can still pass through.
      receive(user, CLIENT_TICK_END);
      target.setTypeData(new EntityTypeData("player", HitboxSize.of(0.6f, 1.8f), 0, true, 0));
      interact(user, MAIN_HAND);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      interaction(user, EntityUseAction.INTERACT_AT, MAIN_HAND, false);
      endWithConflict(user, "missing INTERACT");
      interaction(user, EntityUseAction.INTERACT_AT, MAIN_HAND, false);
      interaction(user, EntityUseAction.INTERACT_AT, MAIN_HAND, false);
      endWithConflict(user, "missing INTERACT");
      linker.removeSubscriptionsOf(constraints);
    }
  }

  @Test
  void onlySpectatorsAndPendingSpectatorsMaySkipThe12111AttackSwing() {
    var user = monitor(774);
    var abilities = user.meta().abilities();
    abilities.setGameMode(GameMode.SURVIVAL);
    abilities.setPendingGameMode(GameMode.SPECTATOR);
    attack(user);
    receive(user, CLIENT_TICK_END);
    abilities.setGameMode(GameMode.SPECTATOR);
    abilities.setPendingGameMode(GameMode.SURVIVAL);
    attack(user);
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty(), diagnostics::toString);
    abilities.setGameMode(GameMode.SURVIVAL);
    attack(user);
    endWithConflict(user, "missing SWING");
  }

  @Test
  void the12111SwingDecisionAlsoUsesTheLocalPlayerListEntry() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(Modules.feedback());
      var user = monitor(774);
      user.meta().abilities().recordGameMode(GameMode.SURVIVAL).run();
      profileMode(user, UUID.randomUUID(), GameMode.SPECTATOR);
      attack(user);
      endWithConflict(user, "missing SWING");

      profileMode(user, user.player().getUniqueId(), GameMode.SPECTATOR);
      attack(user);
      receive(user, CLIENT_TICK_END);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 1);
      receive(user, CLIENT_TICK_END);
      profileMode(user, user.player().getUniqueId(), GameMode.SURVIVAL);
      attack(user);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      sendPing(user, 42);
      pong(user, 42);
      attack(user);
      endWithConflict(user, "missing SWING");
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 2);
      endWithConflict(user, "missing SWING");
    }
  }

  private void profileMode(User user, UUID player, GameMode mode) {
    Packet info = roundTrip(CLIENTBOUND, PacketType.Server.PLAYER_INFO, user.protocolVersion(), out -> {
      out.writeByte(5); // ADD_PLAYER and UPDATE_GAME_MODE
      VARINT.encode(out, 1);
      ByteBufStreamCodecs.UUID.encode(out, player);
      ByteBufStreamCodecs.VARINT_STRING.encode(out, "viewer");
      VARINT.encode(out, 0);
      VARINT.encode(out, mode.id());
    });
    PacketEventBus.dispatch(new PacketSendEvent(user, info));
  }

  @Test
  void aRemovedSpectatorProfileCanStayCachedOnTheLocalPlayer() {
    var user = monitor(774);
    UUID self = user.player().getUniqueId();
    profileMode(user, self, GameMode.SPECTATOR);
    Packet removal = roundTrip(CLIENTBOUND, PacketType.Server.PLAYER_INFO_REMOVE, 774, out -> {
      VARINT.encode(out, 1);
      ByteBufStreamCodecs.UUID.encode(out, self);
    });
    PacketEventBus.dispatch(new PacketSendEvent(user, removal));
    profileMode(user, self, GameMode.SURVIVAL);
    attack(user);
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty(), diagnostics::toString);
    PacketEventBus.dispatch(new PacketSendEvent(user, WirePackets.createPlayPacket(PacketType.Server.RESPAWN, 774)));
    receive(user, PLAYER_LOADED);
    receive(user, CLIENT_TICK_END);
    attack(user);
    endWithConflict(user, "missing SWING");
  }

  @Test
  void aSpectatorGrantCanBeAppliedBeforeTheQueuedReturnToSurvival() {
    var user = monitor(774);
    var abilities = user.meta().abilities();
    abilities.recordGameMode(GameMode.SURVIVAL).run();
    var grant = abilities.recordGameMode(GameMode.SPECTATOR);
    var revoke = abilities.recordGameMode(GameMode.SURVIVAL);
    attack(user);
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty(), diagnostics::toString);
    grant.run();
    revoke.run();
    attack(user);
    endWithConflict(user, "missing SWING");
  }

  @Test
  void aCreativeGrantCanBeAppliedBeforeTheQueuedReturnToSurvival() throws Exception {
    forEachMiningProfile(user -> {
      var grant = user.meta().abilities().recordGameMode(GameMode.CREATIVE);
      var revoke = user.meta().abilities().recordGameMode(GameMode.SURVIVAL);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 1);
      animate(user);
      use(user, USE_ITEM_ON, 2);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      grant.run();
      revoke.run();
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 3);
      animate(user);
      use(user, USE_ITEM_ON, 4);
      endWithConflict(user, "item use while mining");
    });
  }

  @Test
  void miningFatigueMayExpireBeforeTheNextBreak() throws Exception {
    forEachMiningProfile(user -> {
      var fatigue = MinecraftKey.withDefaultNamespace("mining_fatigue");
      user.meta().abilities().potions().put(fatigue, new Effect(0, 1, false, 0));
      user.meta().abilities().modifyBaseValue(AttributeType.BLOCK_BREAK_SPEED, 160);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 1);
      animate(user);
      use(user, USE_ITEM_ON, 2);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void enteringWaterCanIncreaseTheBreakSpeedBeforeMovement() throws Exception {
    forEachMiningProfile(user -> {
      user.meta().movement().setEyesInWater(false);
      user.meta().abilities().modifyBaseValue(AttributeType.BLOCK_BREAK_SPEED, 10);
      user.meta().abilities().modifyBaseValue(AttributeType.SUBMERGED_MINING_SPEED, 16);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 1);
      animate(user);
      use(user, USE_ITEM_ON, 2);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void theClientCanLeaveWaterBeforeStartingAnInstantBreak() throws Exception {
    forEachMiningProfile(user -> {
      user.meta().movement().setEyesInWater(true);
      user.meta().abilities().modifyBaseValue(AttributeType.BLOCK_BREAK_SPEED, 160);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 1);
      animate(user);
      use(user, USE_ITEM_ON, 2);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      user.meta().abilities().modifyBaseValue(AttributeType.BLOCK_BREAK_SPEED, 1);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 3);
      animate(user);
      use(user, USE_ITEM_ON, 4);
      endWithConflict(user, "item use while mining");
    });
  }

  @Test
  void onlySlowSurvivalBreaksPreventItemUse() throws Exception {
    forEachMiningProfile(user -> {
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 1);
      animate(user);
      use(user, USE_ITEM_ON, 2);
      endWithConflict(user, "item use while mining");

      user.meta().abilities().modifyBaseValue(AttributeType.BLOCK_BREAK_SPEED, 160);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 3);
      animate(user);
      use(user, USE_ITEM_ON, 4);
      use(user, USE_ITEM, 5);
      receive(user, CLIENT_TICK_END);

      user.meta().abilities().modifyBaseValue(AttributeType.BLOCK_BREAK_SPEED, 1);
      user.meta().abilities().setGameMode(GameMode.CREATIVE);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 6);
      animate(user);
      use(user, USE_ITEM_ON, 7);
      receive(user, CLIENT_TICK_END);
      user.meta().abilities().setGameMode(GameMode.SURVIVAL);
      var grant = user.meta().abilities().recordAbilities(true, false);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 8);
      animate(user);
      use(user, USE_ITEM_ON, 9);
      if (user.protocolVersion() < 770) endWithConflict(user, "item use while mining");
      else receive(user, CLIENT_TICK_END);
      grant.run();
    });
  }

  @Test
  void miningPersistsUntilAbortedCompletedOrTheBlockDisappears() throws Exception {
    forEachMiningProfile(user -> {
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 1);
      animate(user);
      receive(user, CLIENT_TICK_END);
      use(user, USE_ITEM, 2);
      endWithConflict(user, "item use while mining");
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 3);
      animate(user);
      receive(user, CLIENT_TICK_END);
      interact(user, MAIN_HAND);
      endWithConflict(user, "item use while mining");

      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 4);
      animate(user);
      receive(user, CLIENT_TICK_END);
      mine(user, PlayerDigAction.ABORT_DESTROY_BLOCK, Direction.DOWN, 0);
      receive(user, CLIENT_TICK_END);
      use(user, USE_ITEM, 5);
      receive(user, CLIENT_TICK_END);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 6);
      animate(user);
      receive(user, CLIENT_TICK_END);
      mine(user, PlayerDigAction.STOP_DESTROY_BLOCK, Direction.WEST, 7);
      animate(user);
      receive(user, CLIENT_TICK_END);
      use(user, USE_ITEM, 8);
      receive(user, CLIENT_TICK_END);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 9);
      animate(user);
      receive(user, CLIENT_TICK_END);
      blockType = Material.AIR;
      use(user, USE_ITEM, 10);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void miningEvidenceExpiresWhenTheServerReplacesTheTarget() throws Exception {
    forEachMiningProfile(user -> {
      MutableSingleBlockChangePacket block = WirePackets.createPlayPacket(PacketType.Server.BLOCK_CHANGE, user.protocolVersion());
      MutableUnloadChunkPacket unload = WirePackets.createPlayPacket(PacketType.Server.UNLOAD_CHUNK, user.protocolVersion());
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 1);
      animate(user);
      receive(user, CLIENT_TICK_END);
      block.setBlockUpdate(new BlockUpdate(new BlockPosition(0, 1, 0), 0));
      PacketEventBus.dispatch(new PacketSendEvent(user, block));
      unload.setChunkCoordinates(0, -1, 0);
      PacketEventBus.dispatch(new PacketSendEvent(user, unload));
      block.setBlockUpdate(new BlockUpdate(BlockPosition.ORIGIN, 0));
      PacketEventBus.dispatch(new PacketSendEvent(user, block, true));
      use(user, USE_ITEM, 2);
      endWithConflict(user, "item use while mining");

      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 3);
      animate(user);
      receive(user, CLIENT_TICK_END);
      PacketEventBus.dispatch(new PacketSendEvent(user, block));
      use(user, USE_ITEM, 4);
      receive(user, CLIENT_TICK_END);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 5);
      animate(user);
      receive(user, CLIENT_TICK_END);
      unload.setChunkCoordinates(0, 0, 0);
      PacketEventBus.dispatch(new PacketSendEvent(user, unload));
      use(user, USE_ITEM, 6);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void miningAllowsPendingEquipmentAndClientLanding() throws Exception {
    forEachMiningProfile(user -> {
      var update = user.meta().inventory().playerInventory().updateHandEquipment(MAIN_HAND, null);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 1);
      animate(user);
      use(user, USE_ITEM_ON, 2);
      receive(user, CLIENT_TICK_END);
      update.getAsBoolean();
      assertFalse(user.player().isOnGround());
      // Bare-handed stone takes 150 ticks. This multiplier makes it instant only after landing.
      user.meta().abilities().modifyBaseValue(AttributeType.BLOCK_BREAK_SPEED, 160);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 3);
      animate(user);
      use(user, USE_ITEM_ON, 4);
      receive(user, CLIENT_TICK_END);
      user.meta().abilities().modifyBaseValue(AttributeType.BLOCK_BREAK_SPEED, 1);
      dig(user, PlayerDigAction.SWAP_HELD_ITEMS);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 5);
      animate(user);
      use(user, USE_ITEM_ON, 6);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void aLaterSlotSyncOrAStandaloneDirectionChangeCannotProveMining() throws Exception {
    forEachMiningProfile(user -> {
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 1);
      animate(user);
      receive(user, CLIENT_TICK_END);
      // gameMode.tick can be the first flush of a number key pressed before startDestroyBlock.
      receive(user, HELD_ITEM_SLOT_IN);
      use(user, USE_ITEM, 2);
      receive(user, CLIENT_TICK_END);
      if (user.protocolVersion() >= 777) {
        mine(user, PlayerDigAction.ABORT_DESTROY_BLOCK, Direction.DOWN, 0);
        receive(user, CLIENT_TICK_END);
        mine(user, PlayerDigAction.CHANGE_DESTROY_DIRECTION, Direction.UP, 0);
        animate(user);
        receive(user, CLIENT_TICK_END);
        use(user, USE_ITEM, 3);
        receive(user, CLIENT_TICK_END);
      }
    });
  }

  @Test
  void miningRequiresMatchingTargetsAndRestartsButAllowsToolUncertainty() throws Exception {
    forEachMiningProfile(user -> {
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 1);
      animate(user);
      receive(user, HELD_ITEM_SLOT_IN);
      use(user, USE_ITEM_ON, 2);
      receive(user, CLIENT_TICK_END);

      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 3);
      animate(user);
      receive(user, CLIENT_TICK_END);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 4);
      animate(user);
      endWithConflict(user, "missing mining abort");

      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 5);
      animate(user);
      receive(user, CLIENT_TICK_END);
      MutableBlockDigPacket other = packet(user, BLOCK_DIG);
      other.setAction(PlayerDigAction.ABORT_DESTROY_BLOCK);
      other.setBlockPosition(new BlockPosition(2, 0, 0));
      receive(user, BLOCK_DIG, other);
      endWithConflict(user, "mining target changed");

      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 6);
      animate(user);
      receive(user, CLIENT_TICK_END);
      mine(user, PlayerDigAction.ABORT_DESTROY_BLOCK, Direction.NORTH, 0);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.NORTH, 7);
      animate(user);
      receive(user, CLIENT_TICK_END);
      if (user.protocolVersion() >= 777) {
        mine(user, PlayerDigAction.CHANGE_DESTROY_DIRECTION, Direction.UP, 0);
        animate(user);
        receive(user, CLIENT_TICK_END);
        mine(user, PlayerDigAction.CHANGE_DESTROY_DIRECTION, Direction.UP, 0);
        animate(user);
        endWithConflict(user, "mining direction unchanged");
      }
    });
  }

  @Test
  void miningRequiresTheAnimationForTheClientLayout() {
    forEachProfile(user -> {
      String missing = user.protocolVersion() < 777 ? "missing SWING" : "missing PUNCH";
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.UP, 1);
      endWithConflict(user, missing);
      mine(user, PlayerDigAction.STOP_DESTROY_BLOCK, Direction.UP, 2);
      endWithConflict(user, missing);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 3);
      receive(user, CHUNK_BATCH_RECEIVED);
      animate(user);
      receive(user, CLIENT_TICK_END);
      mine(user, PlayerDigAction.STOP_DESTROY_BLOCK, Direction.DOWN, 4);
      animate(user);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void instabuildWithoutCreativeModeCanPickAnEntityWithoutEditingASlotOn768() {
    var user = monitor(768);
    var abilities = user.meta().abilities();
    abilities.recordGameMode(GameMode.SURVIVAL).run();
    abilities.recordAbilities(true, false).run();
    attack(user);
    animate(user);
    receive(user, HELD_ITEM_SLOT_IN);
    interact(user, MAIN_HAND);
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty(), diagnostics::toString);
    abilities.recordAbilities(false, false).run();
    attack(user);
    animate(user);
    receive(user, HELD_ITEM_SLOT_IN);
    endWithConflict(user, "slot already synchronized");
  }

  @Test
  void aCreativeEntityPickCanChangeTheSlotBetweenAttackAndHeldUseOn768() {
    forEachProfile(user -> {
      user.meta().abilities().setGameMode(GameMode.CREATIVE);
      attack(user);
      animate(user);
      receive(user, SET_CREATIVE_SLOT);
      receive(user, HELD_ITEM_SLOT_IN);
      if (user.protocolVersion() == 768) {
        interact(user, MAIN_HAND);
        receive(user, CLIENT_TICK_END);
        assertTrue(diagnostics.isEmpty(), diagnostics::toString);
        attack(user);
        animate(user);
        receive(user, SET_CREATIVE_SLOT);
        receive(user, HELD_ITEM_SLOT_IN);
        interact(user, MAIN_HAND);
        interact(user, MAIN_HAND);
        endWithConflict(user, "repeated held use");
      } else {
        endWithConflict(user, "slot already synchronized");
      }
    });
  }

  @Test
  void slotSynchronizationFollowsTheClientCallSites() {
    forEachProfile(user -> {
      user.meta().abilities().recordGameMode(GameMode.SURVIVAL).run();
      receive(user, HELD_ITEM_SLOT_IN); // gameMode.tick
      command(user, PlayerAction.OPEN_INVENTORY);
      receive(user, HELD_ITEM_SLOT_IN); // Number key synchronized by attack
      attack(user);
      animate(user);
      receive(user, CLIENT_TICK_END);
      mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 1);
      animate(user);
      receive(user, HELD_ITEM_SLOT_IN); // continueDestroyBlock checks the slot, startDestroyBlock does not.
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);

      receive(user, HELD_ITEM_SLOT_IN);
      receive(user, HELD_ITEM_SLOT_IN);
      receive(user, HELD_ITEM_SLOT_IN);
      endWithConflict(user, "unexpected=SLOT");
      attack(user);
      animate(user);
      receive(user, HELD_ITEM_SLOT_IN);
      endWithConflict(user, "unexpected=SLOT");
      interact(user, MAIN_HAND);
      receive(user, HELD_ITEM_SLOT_IN);
      endWithConflict(user, "unexpected=SLOT");
      dig(user, PlayerDigAction.RELEASE_USE_ITEM);
      receive(user, HELD_ITEM_SLOT_IN);
      endWithConflict(user, "unexpected=SLOT");
      use(user, USE_ITEM, 2);
      receive(user, HELD_ITEM_SLOT_IN);
      endWithConflict(user, "unexpected=SLOT");
      dig(user, PlayerDigAction.DROP_ITEM);
      receive(user, HELD_ITEM_SLOT_IN);
      if (user.protocolVersion() >= 777) endWithConflict(user, "unexpected=SLOT");
      else receive(user, CLIENT_TICK_END);
      use(user, USE_ITEM_ON, 3);
      receive(user, HELD_ITEM_SLOT_IN);
      if (user.protocolVersion() == 768) {
        // Pick block selected a hotbar item locally before held mining.
        mine(user, PlayerDigAction.START_DESTROY_BLOCK, Direction.DOWN, 4);
        animate(user);
        receive(user, CLIENT_TICK_END);
      } else {
        endWithConflict(user, "unexpected=SLOT");
      }
    });
  }

  @Test
  void pickSeparatesQueuedUsesFromTheSingleHeldUse() {
    forEachProfile(user -> {
      Client pick = user.protocolVersion() == 768 ? PICK_ITEM : PICK_ITEM_FROM_BLOCK;
      use(user, USE_ITEM_ON, 1);
      receive(user, pick);
      receive(user, pick);
      receive(user, CLIENT_TICK_END);
      receive(user, pick);
      use(user, USE_ITEM_ON, 2);
      use(user, USE_ITEM, 3);
      use(user, USE_ITEM_ON, 4, OFF_HAND);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);

      use(user, USE_ITEM_ON, 5);
      receive(user, pick);
      use(user, USE_ITEM_ON, 6);
      endWithConflict(user, "unexpected=USE_ITEM_ON");
      receive(user, pick);
      use(user, USE_ITEM_ON, 7);
      use(user, USE_ITEM_ON, 8);
      endWithConflict(user, "repeated held use");
      receive(user, pick);
      dig(user, PlayerDigAction.SWAP_HELD_ITEMS);
      endWithConflict(user, "unexpected=SWAP");
      dig(user, PlayerDigAction.RELEASE_USE_ITEM);
      receive(user, pick);
      endWithConflict(user, "unexpected=PICK");
      command(user, PlayerAction.START_SPRINTING);
      receive(user, pick);
      endWithConflict(user, "unexpected=PICK");
    });
  }

  @Test
  void modernPickPacketsUseTheCrosshairTarget() {
    forEachProfile(user -> {
      int protocol = user.protocolVersion();
      if (protocol < 769) return;
      BlockPosition pos = new BlockPosition(-3, 62, 16);
      PickItemFromBlockPacket block = roundTrip(SERVERBOUND, PICK_ITEM_FROM_BLOCK, protocol, out -> {
        BlockPosition.WIRE_STREAM_CODEC.encode(out, pos);
        out.writeBoolean(true);
      });
      assertTrue(block.includeData());
      assertEquals(pos, block.blockPosition());
      PickItemFromEntityPacket entity = roundTrip(SERVERBOUND, PICK_ITEM_FROM_ENTITY, protocol, out -> {
        VARINT.encode(out, 314);
        out.writeBoolean(true);
      });
      assertTrue(entity.includeData());
      assertEquals(314, entity.entityId());
      attack(user);
      animate(user);
      receive(user, PICK_ITEM_FROM_ENTITY);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      interact(user, MAIN_HAND);
      receive(user, PICK_ITEM_FROM_ENTITY, entity);
      endWithConflict(user, "entity target changed");
      use(user, USE_ITEM_ON, 1);
      receive(user, PICK_ITEM_FROM_BLOCK, block);
      endWithConflict(user, "block target changed");
      receive(user, PICK_ITEM_FROM_ENTITY);
      attack(user);
      endWithConflict(user, "unexpected=ATTACK");
    });
  }

  @Test
  void flightRequiresPermissionOnlyWhenTurningItOn() {
    forEachProfile(user -> {
      var abilities = user.meta().abilities();
      abilities.recordGameMode(GameMode.SURVIVAL).run();
      flight(user, false);
      receive(user, CLIENT_TICK_END);
      flight(user, true);
      endWithConflict(user, "flight requested without permission");

      var grant = abilities.recordAbilities(false, true);
      var revoke = abilities.recordAbilities(false, false);
      flight(user, true);
      receive(user, CLIENT_TICK_END);
      grant.run();
      flight(user, true);
      receive(user, CLIENT_TICK_END);
      revoke.run();
      flight(user, true);
      endWithConflict(user, "flight requested without permission");

      abilities.recordGameMode(GameMode.CREATIVE).run();
      flight(user, true);
      receive(user, CLIENT_TICK_END);
      abilities.recordAbilities(true, false).run();
      flight(user, true);
      endWithConflict(user, "flight requested without permission");
    });
  }

  @Test
  void spectatorActionsRequireSpectatorModeEvenWithoutATarget() {
    forEachProfile(user -> {
      int protocol = user.protocolVersion();
      if (protocol < 775) {
        return;
      }
      Client type = protocol == 775 ? SPECTATE_ENTITY : SPECTATOR_ACTION;
      Packet target = roundTrip(SERVERBOUND, type, protocol, out -> VARINT.encode(out, 42));
      var abilities = user.meta().abilities();
      abilities.recordGameMode(GameMode.CREATIVE).run();
      receive(user, type, target);
      endWithConflict(user, "spectator action outside spectator mode");
      if (protocol >= 776) {
        receive(user, type);
        endWithConflict(user, "spectator action outside spectator mode");
      }

      var enter = abilities.recordGameMode(GameMode.SPECTATOR);
      var leave = abilities.recordGameMode(GameMode.SURVIVAL);
      receive(user, type, target);
      receive(user, CLIENT_TICK_END);
      enter.run();
      receive(user, type, target);
      receive(user, CLIENT_TICK_END);
      leave.run();
      receive(user, type, target);
      endWithConflict(user, "spectator action outside spectator mode");
    });
  }

  @Test
  void spectatorPacketsUseAttackOrderWithoutAnAnimation() {
    forEachProfile(user -> {
      int protocol = user.protocolVersion();
      if (protocol < 775) {
        return;
      }
      user.meta().abilities().recordGameMode(GameMode.SPECTATOR).run();
      Client type = protocol == 775 ? SPECTATE_ENTITY : SPECTATOR_ACTION;
      Packet spectate = roundTrip(SERVERBOUND, type, protocol, out -> VARINT.encode(out, protocol == 775 ? 0 : 1));
      if (protocol >= 776) {
        assertEquals(0, ((SpectatorActionPacket) spectate).spectateEntityId().getAsInt());
        SpectatorActionPacket miss = roundTrip(SERVERBOUND, type, protocol, out -> VARINT.encode(out, 0));
        assertFalse(miss.spectateEntityId().isPresent());
        receive(user, type, miss);
        receive(user, PICK_ITEM_FROM_BLOCK);
        receive(user, CLIENT_TICK_END);
        receive(user, type, miss);
        receive(user, type, spectate);
        endWithConflict(user, "entity target changed");
      }
      receive(user, type, spectate);
      interact(user, MAIN_HAND);
      receive(user, CLIENT_TICK_END);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      receive(user, PLAYER_INPUT);
      receive(user, type, spectate);
      endWithConflict(user, "unexpected=SPECTATE");
    });
  }

  private Material blockType;

  private void forEachMiningProfile(Consumer<User> scenario) throws Exception {
    var cache = new BlockView() {
      @Override
      public BlockState stateAt(int x, int y, int z) {
        return blockType == Material.STONE ? Blocks.get(Material.STONE).defaultBlockState() : Blocks.AIR.defaultBlockState();
      }

      @Override
      public BlockShape collisionShapeAt(int x, int y, int z) {
        return blockType == Material.STONE ? BlockShapes.cubeAt(x, y, z) : BlockShapes.emptyShape();
      }
    };
    for (int protocol = FIRST_PROTOCOL; protocol <= LAST_PROTOCOL; protocol++) {
      blockType = Material.STONE;
      var user = user(protocol, cache);
      user.meta().abilities().recordGameMode(GameMode.SURVIVAL).run();
      user.meta().abilities().recordAbilities(false, false).run();
      setHotbarItem(user, 0, null);
      var constraints = new Constraints(user, check);
      linker.linkSubscriptionsIn(constraints);
      receive(user, CLIENT_TICK_END);
      scenario.accept(user);
      assertTrue(diagnostics.isEmpty(), "client " + protocol + " " + diagnostics);
      linker.removeSubscriptionsOf(constraints);
    }
  }

  private void forEachProfile(Consumer<User> scenario) {
    for (int protocol = FIRST_PROTOCOL; protocol <= LAST_PROTOCOL; protocol++) {
      var user = user(protocol);
      var constraints = new Constraints(user, check);
      linker.linkSubscriptionsIn(constraints);
      receive(user, CLIENT_TICK_END);
      scenario.accept(user);
      assertTrue(diagnostics.isEmpty(), "client " + protocol + " " + diagnostics);
      linker.removeSubscriptionsOf(constraints);
    }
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
    use(user, type, sequence, MAIN_HAND);
  }

  private void use(User user, Client type, int sequence, PlayerHand hand) {
    if (type == USE_ITEM_ON) {
      MutableUseItemOnPacket packet = packet(user, type);
      packet.setHand(hand);
      packet.setSequenceNumber(sequence);
      receive(user, type, packet);
    } else {
      MutableUseItemPacket packet = packet(user, type);
      packet.setHand(hand);
      packet.setSequenceNumber(sequence);
      receive(user, type, packet);
    }
  }

  private void interact(User user, PlayerHand hand) {
    interaction(user, EntityUseAction.INTERACT_AT, hand, false);
    if (user.protocolVersion() < 775) interaction(user, EntityUseAction.INTERACT, hand, false);
  }

  private void interaction(User user, EntityUseAction action, PlayerHand hand, boolean secondary) {
    int protocol = user.protocolVersion();
    Packet packet = roundTrip(SERVERBOUND, USE_ENTITY, protocol, out -> {
      VARINT.encode(out, 0);
      if (protocol < 775) {
        VARINT.encode(out, action.wireId());
        if (action == EntityUseAction.INTERACT_AT) out.writeFloat(0).writeFloat(0).writeFloat(0);
        if (action != EntityUseAction.ATTACK) VARINT.encode(out, hand.ordinal());
      } else {
        assertEquals(EntityUseAction.INTERACT_AT, action);
        VARINT.encode(out, hand.ordinal());
        out.writeByte(0); // Zero low-precision vector.
      }
      out.writeBoolean(secondary);
    });
    receive(user, USE_ENTITY, packet);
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

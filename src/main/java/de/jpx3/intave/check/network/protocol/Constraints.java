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

import de.jpx3.intave.check.PlayerCheckPart;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.check.network.protocol.constraints.ClientTickOrder;
import de.jpx3.intave.check.network.protocol.constraints.ClientTickOrder.Action;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.Input;
import de.jpx3.intave.share.PlayerAction;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.User;

import java.util.HashMap;
import java.util.Map;
import java.util.OptionalInt;

import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.user.meta.ProtocolMetadata.*;

public final class Constraints extends PlayerCheckPart<Protocol> {
  private User session;
  private int protocol;
  private long tick;
  private boolean waitingForLoad;
  private final ClientTickOrder order = new ClientTickOrder();
  private Input lastInput;
  private PlayerAction lastSprint;
  private boolean hasPrediction;
  private int prediction;

  public Constraints(User user, Protocol parentCheck) {
    super(user, parentCheck);
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendLogin(User user, JoinGamePacket packet) {
    beginLoad(user);
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendRespawn(User user, RespawnPacket packet) {
    beginLoad(user);
  }

  private void beginLoad(User user) {
    reset(user);
    waitingForLoad = true;
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveConfigurationAck(ConfigurationAckPacket packet) {
    reset(null);
  }

  private void reset(User user) {
    session = user;
    protocol = user == null ? 0 : user.protocolVersion();
    tick = 0;
    waitingForLoad = false;
    order.reset(false);
    lastInput = null;
    lastSprint = null;
    hasPrediction = false;
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveLoaded(PlayerLoadedPacket packet) {
    waitingForLoad = false;
    order.observe(Action.PLAYER_LOADED);
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveTickEnd(User user, ClientTickEndPacket packet) {
    if (session != user || protocol != user.protocolVersion()) {
      reset(user);
    }
    if (waitingForLoad || protocol < VER_1_21_11 || protocol > VER_26_4_1) {
      return;
    }
    // The first marker after a transition only establishes a boundary.
    order.finish();
    if (order.conflict() != null) {
	    report(user);
    }
    tick++;
    order.reset(true);
  }

  private void report(User user) {
    Modules.tracker().packetLogging().logSystemMessage(user, () ->
      "Protocol Constraints protocol=" + protocol + " tick=" + tick + " after=" + order.previous()
        + " unexpected=" + order.conflict() + " phases=" + order.phaseMask() + " reason=" + order.reason());
    Modules.violationProcessor().processViolation(buildViolation(user));
  }

  Violation buildViolation(User user) {
    Map<String, String> granulars = new HashMap<>();
    granulars.put("previous", order.previous());
    granulars.put("unexpected", order.conflict().name());
    granulars.put("phases", order.phaseMask());
    granulars.put("tick", Long.toString(tick));
    granulars.put("reason", order.reason());

    return Violation.builderFor(Protocol.class)
      .forUser(user)
      .withTranslatedMessage("violation.unexpectedPacket")
      .withDetails("experimental check, " + order.conflict() + " after " + order.previous() + " on " + protocol + ", " + order.reason())
      .withCustomThreshold("experimental")
      .withGranulars(granulars)
      .withVL(1)
      .build();
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveAccept(TeleportAcceptPacket packet) {
    order.observe(Action.TELEPORT_ACCEPT);
    if (protocol < VER_26_3) {
	    order.expect(Action.POSITION_LOOK_OR_REPLY);
    }
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveSlot(HeldItemSlot packet) {
    order.observe(Action.SLOT);
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveInteraction(EntityInteraction packet) {
    if (!order.active()) {
	    return;
    }
    if (packet.action() == EntityUseAction.ATTACK) {
      order.targetEntity(Action.ATTACK, packet.entityId(), packet.hand());
      // 774 also uses ATTACK for spectators, without a mandatory swing.
      if (protocol >= VER_26_1_1) {
	      order.expect(protocol >= VER_26_3 ? Action.PUNCH : Action.SWING);
      }
    } else {
      Action action = packet.action() == EntityUseAction.INTERACT_AT ? Action.INTERACT_AT : Action.INTERACT;
      order.targetEntity(action, packet.entityId(), packet.hand());
    }
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveAnimation(ArmSwing packet) {
    if (order.active()) {
	    order.animation(packet instanceof PunchPacket, packet.hand());
    }
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveUse(ItemUseRequest packet) {
    if (!order.active()) {
	    return;
    }
    Action action = packet.isDirectItemUseRequest() ? Action.USE_ITEM : Action.USE_ITEM_ON;
    if (action == Action.USE_ITEM) {
      order.observe(action);
    } else {
      order.targetBlock(action, packet.blockPosition(), packet.direction());
    }
    predict(action, packet.sequenceNumber());
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveDig(BlockDigPacket packet) {
    if (!order.active()) {
	    return;
    }
    PlayerDigAction dig = packet.action();
    if (dig == null) {
      hasPrediction = false;
      return;
    }
    if (dig == PlayerDigAction.START_DESTROY_BLOCK || dig == PlayerDigAction.STOP_DESTROY_BLOCK) {
      Action action = dig == PlayerDigAction.START_DESTROY_BLOCK ? Action.START_DESTROY : Action.STOP_DESTROY;
      order.targetBlock(action, packet.blockPosition(), packet.direction());
      predict(action, packet.sequenceNumber());
      if (protocol >= VER_26_3) {
	      order.expect(Action.PUNCH);
      }
      return;
    }
    if (packet.sequenceNumber().orElse(0) != 0) {
      order.reject(Action.BLOCK_DIG, "nonzero sequence on " + dig);
    }
    switch (dig) {
      case SWAP_HELD_ITEMS: order.observe(Action.SWAP); break;
      case DROP_ITEM:
      case DROP_ALL_ITEMS: order.observe(Action.DROP); break;
      case STAB:
        order.observe(Action.STAB);
        if (protocol < VER_26_3) {
	        order.expect(Action.SWING);
        }
        break;
      case RELEASE_USE_ITEM: order.observe(Action.RELEASE); break;
      case ABORT_DESTROY_BLOCK: order.abort(packet.direction()); break;
      case CHANGE_DESTROY_DIRECTION:
        order.targetBlock(Action.CHANGE_DIRECTION, packet.blockPosition(), packet.direction());
        order.expect(Action.PUNCH);
        break;
      // CANCEL_USE_ITEM can originate outside gameplay input.
    }
  }

  // This counter belongs to the client level. Seed from an observed value, including
  // after uncertain level transitions. Java int overflow matches the client.
  private void predict(Action action, OptionalInt sequence) {
    if (!sequence.isPresent()) {
      hasPrediction = false;
      return;
    }
    int value = sequence.getAsInt();
    if (hasPrediction && value != prediction + 1) {
      order.reject(action, "expected sequence " + (prediction + 1) + " received " + value);
    }
    prediction = value;
    hasPrediction = true;
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveCommand(PlayerActionPacket packet) {
    if (!order.active()) {
	    return;
    }
    PlayerAction command = packet.playerAction();
    switch (command) {
      case OPEN_INVENTORY: order.observe(Action.OPEN_INVENTORY); break;
      case START_FALL_FLYING: order.observe(Action.FALL_FLYING); break;
      case START_RIDING_JUMP: order.observe(Action.RIDING_JUMP); break;
      case STOP_RIDING_JUMP:
        order.reject(Action.STOP_RIDING_JUMP, "jump release uses START_RIDING_JUMP");
        break;
      case START_SPRINTING:
      case STOP_SPRINTING:
        if (command == lastSprint) {
	        order.reject(Action.SPRINT, "repeated " + command);
        }
        lastSprint = command;
        order.observe(Action.SPRINT);
        break;
    }
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveAbilities(AbilityInPacket packet) {
    order.observe(packet.requestedFlying() ? Action.FLIGHT_ON : Action.FLIGHT_OFF);
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveInput(PlayerInputPacket packet) {
    if (!order.active()) {
	    return;
    }
    Input input = packet.input();
    if (input != null && input.equals(lastInput)) {
	    order.reject(Action.INPUT, "repeated input");
    }
    lastInput = input;
    order.observe(Action.INPUT);
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveClick(WindowClickHeaderPacket packet) {
    order.click(packet);
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveMovement(PlayerMovement packet) {
    if (packet.isVehicleMove()) {
      order.observe(Action.VEHICLE);
      return;
    }
    // A correction can have both flags clear. Keep both origins until one is ruled out.
    boolean possibleReply = packet.hasRotation() && !Boolean.TRUE.equals(packet.onGround())
      && !Boolean.TRUE.equals(packet.horizontalCollision());
    if (packet.hasRotation() && !packet.hasPosition()) {
      order.observe(possibleReply ? Action.LOOK_OR_REPLY : Action.LOOK);
    } else {
      // From 26.3 the accept carries the pose and the former-vehicle fallback is silent.
      order.observe(possibleReply && protocol < VER_26_3 ? Action.POSITION_LOOK_OR_REPLY : Action.MOVE);
    }
  }
}

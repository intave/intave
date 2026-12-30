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

package de.jpx3.intave.check.network.protocol.constraints;

import static de.jpx3.intave.version.ProtocolVersions.VER_26_3;

public enum ClientTickAction {
  TELEPORT_ACCEPT(ClientTickPhase.REPLY),
  PLAYER_LOADED(ClientTickPhase.LOADED),
  SLOT,
  OPEN_INVENTORY(ClientTickPhase.OPEN),
  SWAP(ClientTickPhase.SWAP),
  DROP(ClientTickPhase.DROP),
  ATTACK(ClientTickPhase.ATTACK),
  SPECTATE(ClientTickPhase.ATTACK),
  STAB(ClientTickPhase.ATTACK),
  RELEASE(ClientTickPhase.RELEASE),
  INTERACT_AT(ClientTickPhase.USE, ClientTickPhase.HELD_USE),
  INTERACT(ClientTickPhase.USE, ClientTickPhase.HELD_USE),
  USE_ITEM(ClientTickPhase.USE, ClientTickPhase.HELD_USE),
  USE_ITEM_ON(ClientTickPhase.USE, ClientTickPhase.HELD_USE),
  PICK(ClientTickPhase.PICK, ClientTickPhase.LATE_PICK),
  START_DESTROY(ClientTickPhase.ATTACK, ClientTickPhase.CONTINUATION),
  STOP_DESTROY(ClientTickPhase.CONTINUATION),
  CHANGE_DIRECTION(ClientTickPhase.CONTINUATION),
  PUNCH(ClientTickPhase.ATTACK, ClientTickPhase.CONTINUATION),
  FLIGHT_ON(ClientTickPhase.FLIGHT_ON),
  FLIGHT_OFF(ClientTickPhase.FLIGHT_OFF),
  FALL_FLYING(ClientTickPhase.FALL_FLYING),
  RIDING_JUMP(ClientTickPhase.RIDING_JUMP),
  SNEAK(ClientTickPhase.SNEAK),
  INPUT(ClientTickPhase.INPUT),
  SPRINT(ClientTickPhase.FOOT_SPRINT, ClientTickPhase.RIDER_SPRINT),
  MOVE(ClientTickPhase.FOOT_MOVE),
  POSITION_LOOK_OR_REPLY(ClientTickPhase.REPLY, ClientTickPhase.FOOT_MOVE),
  LOOK(ClientTickPhase.FOOT_MOVE, ClientTickPhase.RIDER_ROTATION),
  LOOK_OR_REPLY(ClientTickPhase.REPLY, ClientTickPhase.FOOT_MOVE, ClientTickPhase.RIDER_ROTATION),
  LOOK_REPLY(ClientTickPhase.REPLY),
  FORMER_VEHICLE_REPLY(ClientTickPhase.REPLY),
  VEHICLE_REPLY(ClientTickPhase.REPLY),
  VEHICLE(ClientTickPhase.VEHICLE),
  LEAVE_BED(ClientTickPhase.REPLY), CANCEL_USE(ClientTickPhase.REPLY),
  ABORT, SWING, WINDOW_CLICK, MENU, CREATIVE_SLOT, TEXT, SIGN, SETTINGS, CLIENT_COMMAND, PONG, COOKIE,
  BLOCK_DIG, STOP_RIDING_JUMP, QUICK_CRAFT, KEEP_ALIVE, CHUNK_BATCH, CRAFTER_TOGGLE, BEACON, WINDOW_CLOSE, TICK_END;

  private final ClientTickPhase[] destinations;

  ClientTickAction(ClientTickPhase... destinations) {
    this.destinations = destinations;
  }

  boolean requiresTick() {
    switch (this) {
      case SLOT:
      case FLIGHT_ON:
      case FLIGHT_OFF:
      case ATTACK:
      case SPECTATE:
      case PUNCH:
      case INTERACT_AT:
      case INTERACT:
      case USE_ITEM:
      case USE_ITEM_ON:
      case SWAP:
      case DROP:
      case STAB:
      case RELEASE:
      case START_DESTROY:
      case STOP_DESTROY:
      case CHANGE_DIRECTION:
        return true;
      default:
        return false;
    }
  }

  boolean synchronizesSlot(int protocol) {
    return this == ATTACK || this == STAB || this == RELEASE || this == DROP && protocol >= VER_26_3
      || this == INTERACT_AT || this == INTERACT || this == USE_ITEM || this == USE_ITEM_ON;
  }

  int advance(int current) {
    if (this == SLOT) {
      // A slot check can precede PlayerLoaded or occur inside several key loops.
      if ((current & ClientTickPhase.REPLY.bit) != 0) {
        return ClientTickPhase.EARLY_SLOT.bit;
      }
      return current & ClientTickPhase.CONTINUATION.allowed;
    }
    if (this == SETTINGS) {
      // Minecraft.tick() can call options.save() after level.tickEntities() (joinedFirstServer, tutorial.tick()).
      return current & (ClientTickPhase.FOOT_MOVE.allowed | ClientTickPhase.FOOT_MOVE.bit
        | ClientTickPhase.VEHICLE.bit | ClientTickPhase.RIDER_SPRINT.bit);
    }
    // Synchronous packets outside the key loops can interrupt neither a required
    // pair nor the interval from regular movement through CLIENT_TICK_END.
    if (destinations.length == 0) {
      return current & ClientTickPhase.FOOT_MOVE.allowed;
    }
    int next = 0;
    for (ClientTickPhase phase : destinations) {
      if ((phase.allowed & current) != 0) {
        next |= phase.bit;
      }
    }
    return next;
  }
}

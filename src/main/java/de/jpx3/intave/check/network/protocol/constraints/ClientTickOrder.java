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

import de.jpx3.intave.packet.contract.immutable.WindowClickHeaderPacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.WindowClickType;

/** The possible vanilla paths between two observed client tick ends. */
public final class ClientTickOrder {
  private int phases;
  private Action previous;
  private Action expected;
  private Action conflict;
  private String reason;
  private Direction replacementFace;
  private boolean hasEntity;
  private int entityId;
  private PlayerHand interactionHand;
  private BlockPosition block;
  private Direction face;
  private int dragType;
  private int dragContainer;
  private boolean dragHasSlots;

  public void reset(boolean synchronizedTick) {
    phases = synchronizedTick ? Phase.REPLY.bit : 0;
    previous = null;
    expected = null;
    conflict = null;
    reason = null;
    replacementFace = null;
    hasEntity = false;
    interactionHand = null;
    block = null;
    face = null;
    dragType = -1;
    dragHasSlots = false;
  }

  public boolean active() {
    return phases != 0;
  }

  public void finish() {
    if (expected != null) reject(Action.TICK_END, "missing " + expected);
    if (dragType != -1) reject(Action.TICK_END, "unfinished quick craft");
  }

  public void reject(Action action, String reason) {
    if (!active() || conflict != null) return;
    conflict = action;
    this.reason = reason;
  }

  public void observe(Action action) {
    if (!active() || conflict != null) return;
    if (expected != null && action != expected) {
      reject(action, "missing " + expected);
      return;
    }
    int next = action.advance(phases);
    if (next == 0) {
      reject(action, "out of order or repeated");
      return;
    }
    phases = next;
    previous = action;
    expected = null;
  }

  public void expect(Action followUp) {
    if (active() && conflict == null) expected = followUp;
  }

  public void animation(boolean punch, PlayerHand hand) {
    // The animation belongs to this action. It cannot satisfy a later attack.
    if (expected == (punch ? Action.PUNCH : Action.SWING)) {
      if (!punch && hand != PlayerHand.MAIN_HAND) {
        reject(Action.SWING, "expected main hand");
      } else {
        expected = null;
      }
    } else if (punch) {
      // Misses and held mining can punch without a preceding action packet.
      observe(Action.PUNCH);
    }
    // Older swings also have unrelated UI, item-use and server-triggered origins.
  }

  public void abort(Direction direction) {
    if (direction != null && direction != Direction.DOWN) {
      observe(Action.ABORT);
      replacementFace = direction;
      expect(Action.START_DESTROY);
    }
  }

  // Gameplay actions use the same crosshair hit. An abort refers to the previous block.
  public void targetBlock(Action action, BlockPosition position, Direction direction) {
    if (action == Action.START_DESTROY && replacementFace != null) {
      if (direction != null && direction != replacementFace) reject(action, "replacement face changed");
      replacementFace = null;
    }
    if (hasEntity || block != null && position != null && !block.equals(position)
      || face != null && direction != null && face != direction) {
      reject(action, "block target changed");
      return;
    }
    if (position != null) block = position;
    if (direction != null) face = direction;
    observe(action);
  }

  public void targetEntity(Action action, int id, PlayerHand hand) {
    if (block != null || hasEntity && id != entityId) {
      reject(action, "entity target changed");
      return;
    }
    if (action == Action.INTERACT && (previous != Action.INTERACT_AT || interactionHand != hand)) {
      reject(action, "missing matching interact-at");
      return;
    }
    hasEntity = true;
    entityId = id;
    interactionHand = hand;
    observe(action);
  }

  public void click(WindowClickHeaderPacket packet) {
    if (!active() || conflict != null) return;
    if (packet.clickType() != WindowClickType.QUICK_CRAFT) {
      if (dragType != -1) reject(Action.QUICK_CRAFT, "interrupted quick craft");
      return;
    }
    // Vanilla submits start, selected slots and end in one release callback.
    int header = packet.button() & 3;
    int type = packet.button() >>> 2;
    if (header == 0 && dragType == -1 && type <= 2 && packet.slot() == -999) {
      dragType = type;
      dragContainer = packet.containerId();
      dragHasSlots = false;
    } else if (type != dragType || packet.containerId() != dragContainer) {
      reject(Action.QUICK_CRAFT, "missing matching quick craft start");
    } else if (header == 1 && packet.slot() >= 0) {
      dragHasSlots = true;
    } else if (header == 2 && dragHasSlots && packet.slot() == -999) {
      dragType = -1;
    } else {
      reject(Action.QUICK_CRAFT, "invalid quick craft step");
    }
  }

  public Action conflict() {
    return conflict;
  }

  public String reason() {
    return reason;
  }

  public String previous() {
    return previous == null ? "TICK_START" : previous.name();
  }

  public String phaseMask() {
    return "0x" + Integer.toHexString(phases);
  }

  // A no-argument phase can repeat. A named predecessor accepts the prefix through
  // that phase. A bit mask requires a specific branch, e.g. rotation before vehicle.
  private enum Phase {
    REPLY, EARLY_SLOT(REPLY), LOADED(EARLY_SLOT), OPEN, SWAP, DROP, ATTACK, RELEASE(DROP),
    USE, CONTINUATION(USE),
    // Flight can turn on then off on landing. A new jump and a released jump are exclusive.
    FLIGHT_ON(CONTINUATION), FALL_FLYING(CONTINUATION), RIDING_JUMP(FLIGHT_ON),
    FLIGHT_OFF(RIDING_JUMP), INPUT(FLIGHT_OFF),
    FOOT_SPRINT(INPUT), FOOT_MOVE(FOOT_SPRINT),
    RIDER_ROTATION(INPUT), VEHICLE(RIDER_ROTATION.bit), RIDER_SPRINT(VEHICLE.bit);

    final int bit = 1 << ordinal();
    final int allowed;

    Phase() {
      allowed = (bit << 1) - 1;
    }

    Phase(Phase through) {
      this((through.bit << 1) - 1);
    }

    Phase(int allowed) {
      this.allowed = allowed;
    }
  }

  public enum Action {
    TELEPORT_ACCEPT(Phase.REPLY),
    PLAYER_LOADED(Phase.LOADED),
    SLOT,
    OPEN_INVENTORY(Phase.OPEN),
    SWAP(Phase.SWAP),
    DROP(Phase.DROP),
    ATTACK(Phase.ATTACK),
    STAB(Phase.ATTACK),
    RELEASE(Phase.RELEASE),
    INTERACT_AT(Phase.USE),
    INTERACT(Phase.USE),
    USE_ITEM(Phase.USE),
    USE_ITEM_ON(Phase.USE),
    START_DESTROY(Phase.ATTACK, Phase.CONTINUATION),
    STOP_DESTROY(Phase.CONTINUATION),
    CHANGE_DIRECTION(Phase.CONTINUATION),
    PUNCH(Phase.ATTACK, Phase.CONTINUATION),
    FLIGHT_ON(Phase.FLIGHT_ON),
    FLIGHT_OFF(Phase.FLIGHT_OFF),
    FALL_FLYING(Phase.FALL_FLYING),
    RIDING_JUMP(Phase.RIDING_JUMP),
    INPUT(Phase.INPUT),
    SPRINT(Phase.FOOT_SPRINT, Phase.RIDER_SPRINT),
    MOVE(Phase.FOOT_MOVE),
    POSITION_LOOK_OR_REPLY(Phase.REPLY, Phase.FOOT_MOVE),
    LOOK(Phase.FOOT_MOVE, Phase.RIDER_ROTATION),
    LOOK_OR_REPLY(Phase.REPLY, Phase.FOOT_MOVE, Phase.RIDER_ROTATION),
    VEHICLE(Phase.REPLY, Phase.VEHICLE),
    ABORT, BLOCK_DIG, SWING, STOP_RIDING_JUMP, QUICK_CRAFT, TICK_END;

    private final Phase[] destinations;

    Action(Phase... destinations) {
      this.destinations = destinations;
    }

    int advance(int current) {
      if (this == SLOT) {
        // A slot check can precede PlayerLoaded or occur inside several key loops.
        if ((current & Phase.REPLY.bit) != 0) return Phase.EARLY_SLOT.bit;
        return current & Phase.CONTINUATION.allowed;
      }
      if (this == ABORT) return current;
      int next = 0;
      for (Phase phase : destinations) {
        if ((phase.allowed & current) != 0) next |= phase.bit;
      }
      return next;
    }
  }
}

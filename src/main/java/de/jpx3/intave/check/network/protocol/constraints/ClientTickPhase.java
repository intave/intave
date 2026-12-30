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

// A no-argument phase can repeat. A named predecessor accepts the prefix through
// that phase. A bit mask requires a specific branch, e.g. rotation before vehicle.
enum ClientTickPhase {
  REPLY, EARLY_SLOT(REPLY), LOADED(EARLY_SLOT), OPEN, SWAP, DROP, ATTACK, USE,
  // The pick loop follows queued uses. Only a tick without a queued use can
  // still start one held use after picking (when rightClickDelay is zero).
  PICK(ATTACK.allowed, true), LATE_PICK(USE.bit, true), HELD_USE(PICK.bit, true),
  // Releasing drains all three click queues, but can still continue mining.
  RELEASE(DROP), CONTINUATION(RELEASE),
  // Flight can turn on then off on landing. A new jump and a released jump are exclusive.
  FLIGHT_ON(CONTINUATION), FALL_FLYING(CONTINUATION), RIDING_JUMP(FLIGHT_ON),
  FLIGHT_OFF(RIDING_JUMP), SNEAK(FLIGHT_OFF), INPUT(SNEAK),
  FOOT_SPRINT(INPUT), FOOT_MOVE(FOOT_SPRINT),
  RIDER_ROTATION(INPUT), VEHICLE(RIDER_ROTATION.bit), RIDER_SPRINT(VEHICLE.bit);

  final int bit = 1 << ordinal();
  final int allowed;

  ClientTickPhase() {
    allowed = (bit << 1) - 1;
  }

  ClientTickPhase(ClientTickPhase through) {
    this((through.bit << 1) - 1);
  }

  ClientTickPhase(int allowed) {
    this(allowed, false);
  }

  ClientTickPhase(int allowed, boolean repeatable) {
    this.allowed = repeatable ? allowed | bit : allowed;
  }
}

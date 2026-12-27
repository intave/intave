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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.share.PlayerAction;
import de.jpx3.intave.user.meta.MetadataBundle;

public final class LegacyPlayerActions {
  private final Control sprint = new Control();
  private final Control sneak = new Control();
  private int acknowledgedRespawns;

  public void reset() {
    sprint.last = null;
    sneak.last = null;
    nextTick();
  }

  public void nextTick() {
    sprint.changed = false;
    sneak.changed = false;
  }

  public @Nullable String receive(PlayerAction action, MetadataBundle meta) {
    // Commands from the old player can arrive between sending a respawn and its acknowledgement.
    if (acknowledgedRespawns != meta.movement().acknowledgedRespawns) {
      acknowledgedRespawns = meta.movement().acknowledgedRespawns;
      reset();
    }
    boolean sendsIdleMovement = meta.protocol().emptyFlyingPacketsAreExplicitlySent();
    if (action.isSneakRelated()) {
      return sneak.receive(action, sendsIdleMovement);
    }
    if (action == PlayerAction.START_SPRINTING || action == PlayerAction.STOP_SPRINTING) {
      return sprint.receive(action, sendsIdleMovement);
    }
    return null;
  }

  private static final class Control {
    // Physics can change the simulated state independently of the last command sent by the client.
    private PlayerAction last;
    private boolean changed;

    private @Nullable String receive(PlayerAction action, boolean sendsIdleMovement) {
      if (last == action) {
        return "repeated " + action;
      }
      if (changed) {
        return action + " after " + last + " in one client tick";
      }
      last = action;
      // From 1.9 through 1.21.1 several idle ticks can pass without any movement packet.
      changed = sendsIdleMovement;
      return null;
    }
  }
}

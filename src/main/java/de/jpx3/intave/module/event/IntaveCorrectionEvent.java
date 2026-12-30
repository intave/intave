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

package de.jpx3.intave.module.event;

import ac.intave.access.IntaveAccessor;
import ac.intave.access.player.PlayerAccess;
import de.jpx3.intave.module.correction.Correction;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;

/**
 * Fired before applying a correction. Cancellation leaves any associated violation unchanged.
 * A deferred correction can still be superseded after the event.
 */
public final class IntaveCorrectionEvent extends IntaveEvent implements Cancellable {
  private Player player;
  private final Correction correction;
  private boolean cancelled;

  public IntaveCorrectionEvent(Player player, Correction correction) {
    this.player = player;
    this.correction = correction;
  }

  public Player player() {
    return player;
  }

  public PlayerAccess playerAccess() {
    return IntaveAccessor.unsafeAccess().player(player.getUniqueId());
  }

  public Correction correction() {
    return correction;
  }

  @Override
  public boolean isCancelled() {
    return cancelled;
  }

  @Override
  public void setCancelled(boolean cancelled) {
    this.cancelled = cancelled;
  }

  @Override
  public void referenceInvalidate() {
    player = null;
  }
}

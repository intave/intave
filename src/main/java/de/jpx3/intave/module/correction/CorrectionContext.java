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

package de.jpx3.intave.module.correction;

import org.bukkit.entity.Player;

import java.util.concurrent.atomic.AtomicBoolean;

/** Deferred actions keep this context until dispatch succeeds. Skipped actions never call applied(). */
public final class CorrectionContext {
  private final CorrectionProcessor processor;
  private final Player player;
  private final Correction correction;
  private final boolean cancelled;
  private final AtomicBoolean applied = new AtomicBoolean();

  CorrectionContext(CorrectionProcessor processor, Player player, Correction correction, boolean cancelled) {
    this.processor = processor;
    this.player = player;
    this.correction = correction;
    this.cancelled = cancelled;
  }

  public boolean isCancelled() {
    return cancelled;
  }

  public void applied() {
    if (!cancelled && applied.compareAndSet(false, true)) {
      processor.record(player, correction);
    }
  }
}

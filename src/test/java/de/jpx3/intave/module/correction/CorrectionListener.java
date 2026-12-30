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

import ac.intave.access.event.EventAccess;
import ac.intave.access.event.EventHandler;
import ac.intave.access.event.IntaveCorrectionEvent;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;

import java.util.function.Consumer;

public final class CorrectionListener implements AutoCloseable {
  private final EventAccess events;
  private final Consumer<IntaveCorrectionEvent> listener;

  public CorrectionListener(NativeFeedbackTestSupport modules, Consumer<IntaveCorrectionEvent> listener) {
    this.events = modules.events;
    this.listener = listener;
    events.register(this);
  }

  @EventHandler
  void onCorrection(IntaveCorrectionEvent event) {
    listener.accept(event);
  }

  @Override
  public void close() {
    events.unregister(this);
  }
}

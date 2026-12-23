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

package de.jpx3.intave.module.feedback.analysis;

/** Passive listener on the connection event loop. Keep callbacks short. */
public interface FeedbackSubscriber {
  default void queued(FeedbackEvent context) {
  }

  default void resolved(FeedbackResult result) {
  }
}

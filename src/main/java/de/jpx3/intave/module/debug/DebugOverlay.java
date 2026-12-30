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

package de.jpx3.intave.module.debug;

import de.jpx3.intave.user.User;

import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

interface DebugOverlay {
  int HISTOGRAM_SAMPLE_LIMIT = 4096;
  float PANEL_DEPTH = 2f;

  IntStream entityIds();

  interface Ticking extends DebugOverlay {
    default void subscribe(User user) {
    }

    default void close() {
    }

    void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy);

    default boolean active() {
      return true;
    }
  }
}

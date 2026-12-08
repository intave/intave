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

import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;

import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import static de.jpx3.intave.user.MessageChannel.*;

interface DebugOverlay {
  IntStream entityIds();

  interface Ticking extends DebugOverlay {
    void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy);

    default boolean active() {
      return true;
    }
  }

  enum Kind {
    WATER(DEBUG_WATER, WaterFlowOverlay::new),
    BLOCK(DEBUG_BLOCK, BlockInspectionOverlay::new),
    ENTITY(DEBUG_ENTITY, EntityInspectionOverlay::new),
    HITRAY(DEBUG_HITRAY, HitRayOverlay::new),
    INVENTORY(DEBUG_INVENTORY, InventoryOverlay::new);

    final MessageChannel channel;
    final Supplier<Ticking> factory;

    Kind(MessageChannel channel, Supplier<Ticking> factory) {
      this.channel = channel;
      this.factory = factory;
    }

    boolean active(ViewerDisplays displays) {
      if (this == HITRAY || this == INVENTORY) return displays != null && displays.isTicking(channel);
      return true;
    }
  }
}

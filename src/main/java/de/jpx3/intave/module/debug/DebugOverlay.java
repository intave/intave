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
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_19_4;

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

  enum Kind {
    WATER(DEBUG_WATER, WaterFlowOverlay::new),
    BLOCK(DEBUG_BLOCK, BlockInspectionOverlay::new),
    BLOCK_CACHE(DEBUG_BLOCK_CACHE, BlockCacheOverlay::new),
    CHUNKS(DEBUG_CHUNKS, ChunkMapOverlay::new),
    PING(DEBUG_PING, PingOverlay::new),
    FEEDBACK(DEBUG_FEEDBACK, FeedbackOverlay::new),
    POSITION(DEBUG_POSITION, PositionOverlay::new),
    ACTIONS(DEBUG_PLAYER_ACTIONS, ActionsOverlay::new),
    REACH(DEBUG_REACH, ReachHistogramOverlay::new),
    PACKETS(DEBUG_PACKETS, PacketTrafficOverlay::new),
    INPUT(DEBUG_INPUT, InputOverlay::new),
    ENTITY(DEBUG_ENTITY, EntityInspectionOverlay::new),
    HITBOX_CHANGES(DEBUG_HITBOX_CHANGES, HitboxChangeOverlay::new),
    HITRAY(DEBUG_HITRAY, HitRayOverlay::new),
    INVENTORY(DEBUG_INVENTORY, InventoryOverlay::new);

    final MessageChannel channel;
    final Supplier<Ticking> factory;

    Kind(MessageChannel channel, Supplier<Ticking> factory) {
      this.channel = channel;
      this.factory = factory;
    }

    boolean active(User user, ViewerDisplays displays) {
      if (this == REACH || this == ACTIONS || this == HITBOX_CHANGES) return user.protocolVersion() >= VER_1_19_4;
      if (this == HITRAY || this == INVENTORY || this == BLOCK_CACHE) return displays != null && displays.isTicking(channel);
      return true;
    }
  }
}

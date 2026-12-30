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

import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

final class BlockUpdateOverlay implements DebugOverlay.Ticking {
  private static final int MAX_BLOCKS = 16;
  private static final int VISIBLE_TICKS = 40;
  private static final int LINES_PER_BLOCK = 3;
  private final Map<BlockPosition, Activity> blocks = new LinkedHashMap<>(MAX_BLOCKS, 0.75f, true);

  void record(BlockPosition pos, String event) {
    Activity activity = blocks.get(pos);
    if (activity == null) {
      if (blocks.size() == MAX_BLOCKS) {
        // Move the least recently updated label to the new block on the next client tick.
        Iterator<Activity> oldest = blocks.values().iterator();
        activity = oldest.next();
        oldest.remove();
        activity.events.clear();
      } else {
        activity = new Activity();
      }
      blocks.put(pos, activity);
    }
    activity.record(event);
  }

  @Override
  public boolean active() {
    return !blocks.isEmpty();
  }

  @Override
  public IntStream entityIds() {
    return blocks.values().stream().filter(activity -> activity.label != null).mapToInt(activity -> activity.label.entityId);
  }

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    IntStream.Builder expired = IntStream.builder();
    Iterator<Map.Entry<BlockPosition, Activity>> entries = blocks.entrySet().iterator();
    while (entries.hasNext()) {
      Map.Entry<BlockPosition, Activity> entry = entries.next();
      Activity activity = entry.getValue();
      if (activity.ticksRemaining > 0) {
        activity.tick(user, entry.getKey(), allocate);
      } else {
        expired.add(activity.label.entityId);
        entries.remove();
      }
    }
    destroy.accept(expired.build().toArray());
  }

  private static final class Activity {
    final ArrayDeque<String> events = new ArrayDeque<>(LINES_PER_BLOCK);
    InspectionLabel label;
    int ticksRemaining;

    void record(String event) {
      if (events.size() == LINES_PER_BLOCK) {
        events.removeLast();
      }
      events.addFirst(event);
      ticksRemaining = VISIBLE_TICKS;
    }

    void tick(User user, BlockPosition pos, IntUnaryOperator allocate) {
      if (ticksRemaining-- != VISIBLE_TICKS) {
        return;
      }
      if (label == null) {
        label = new InspectionLabel(allocate.applyAsInt(1));
      }
      InspectionText text = new InspectionText(user.protocolVersion());
      Iterator<String> lines = events.iterator();
      text.line(null, lines.next(), "aqua");
      while (lines.hasNext()) {
        text.line(null, lines.next(), "gray");
      }
      label.update(user, pos.toPosition().add(0.5, 1.08, 0.5), text.component());
    }
  }
}

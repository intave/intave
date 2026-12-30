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

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.HitboxChangeCause;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ConnectionMetadata;

import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.math.MathHelper.formatDouble;

final class HitboxChangeOverlay implements DebugOverlay.Ticking {
  private static final int MAX_CHANGES = 6;
  private static final int VISIBLE_TICKS = 60;
  private static final float CURRENT_WIDTH = 1f / 48;
  private static final float TRAIL_WIDTH = 1f / 96;

  private final Map<Entity, History> histories = new IdentityHashMap<>();

  void record(User user, Entity entity, Entity.HitboxChange change) {
    if (user.meta().connection().clientEntityById(entity.entityId()) == entity) {
      histories.computeIfAbsent(entity, History::new).record(change);
    }
  }

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    if (histories.isEmpty()) {
      return;
    }
    ConnectionMetadata connection = user.meta().connection();
    IntStream.Builder removed = IntStream.builder();
    histories.values().removeIf(history -> {
      if (connection.clientEntityById(history.target.entityId()) != history.target) {
        history.collectIds(removed);
        return true;
      }
      history.expire(removed);
      return false;
    });
    destroy.accept(removed.build().toArray());
    for (History history : histories.values()) {
      history.update(user, allocate);
    }
  }

  @Override
  public IntStream entityIds() {
    IntStream.Builder ids = IntStream.builder();
    for (History history : histories.values()) {
      history.collectIds(ids);
    }
    return ids.build();
  }

  private static final class History {
    private final Entity target;
    private final ArrayDeque<Entry> entries = new ArrayDeque<>(MAX_CHANGES);
    private int sequence;
    private boolean changed;
    private DebugWireframe current;
    private InspectionLabel label;

    History(Entity target) {
      this.target = target;
    }

    void record(Entity.HitboxChange change) {
      if (!entries.isEmpty() && entries.getLast().change.newBox().equals(change.newBox())) {
        entries.removeLast();
      }
      if (entries.size() == MAX_CHANGES) {
        // The latest box is about to join the trail, so it can take over the oldest frame.
        Entry oldest = entries.removeFirst();
        entries.getLast().trail = oldest.trail;
      }
      entries.addLast(new Entry(change));
      sequence++;
      changed = true;
    }

    void expire(IntConsumer removed) {
      while (!entries.isEmpty() && entries.getFirst().ticksRemaining == 0) {
        Entry expired = entries.removeFirst();
        if (expired.trail != null) {
          expired.trail.entityIds().forEach(removed);
        }
        changed = true;
      }
      if (entries.isEmpty() && current != null) {
        current.entityIds().forEach(removed);
        removed.accept(label.entityId);
        current = null;
        label = null;
      }
    }

    void collectIds(IntConsumer ids) {
      for (Entry entry : entries) {
        if (entry.trail != null) {
          entry.trail.entityIds().forEach(ids);
        }
      }
      if (current != null) {
        current.entityIds().forEach(ids);
        ids.accept(label.entityId);
      }
    }

    void update(User user, IntUnaryOperator allocate) {
      if (changed && !entries.isEmpty()) {
        render(user, allocate, entries.getLast());
      }
      changed = false;
      for (Entry entry : entries) {
        entry.ticksRemaining--;
      }
    }

    private void render(User user, IntUnaryOperator allocate, Entry latest) {
      int protocol = user.protocolVersion();
      Consumer<Packet> send = packet -> PacketSender.sendSilently(user, packet);
      for (Entry entry : entries) {
        if (entry == latest) {
          break;
        }
        if (entry.trail == null) {
          entry.trail = new DebugWireframe(allocate.applyAsInt(DebugWireframe.EDGE_COUNT), false, TRAIL_WIDTH);
        }
        int state = Blocks.forProtocol(protocol).defaultStateId(entry.style.glass);
        entry.trail.update(protocol, state, entry.change.newBox(), send);
      }

      if (current == null) {
        current = new DebugWireframe(allocate.applyAsInt(DebugWireframe.EDGE_COUNT), false, CURRENT_WIDTH);
        label = new InspectionLabel(allocate.applyAsInt(1));
      }
      BoundingBox box = latest.change.newBox();
      int state = Blocks.forProtocol(protocol).defaultStateId(latest.style.solid);
      current.update(protocol, state, box, send);
      InspectionText text = latest.describe(protocol, target, sequence);
      appendHistory(text, latest);
      label.update(user, Position.of(box.centerX(), box.maxY + 0.12, box.centerZ()), text.component());
    }

    private void appendHistory(InspectionText text, Entry latest) {
      if (entries.stream().allMatch(entry -> entry.style == latest.style)) {
        return;
      }
      text.line(null, "Earlier", "gray");
      Style group = entries.getFirst().style;
      int count = 0;
      for (Entry entry : entries) {
        if (entry == latest || entry.style != group) {
          text.append("  " + group.shortName, group.color);
          if (count > 1) {
            text.append(" ×" + count, "gray");
          }
          group = entry.style;
          count = 0;
        }
        count++;
      }
    }
  }

  private static final class Style {
    static final EnumMap<HitboxChangeCause, Style> BY_CAUSE = new EnumMap<>(HitboxChangeCause.class);

    static {
      BY_CAUSE.put(HitboxChangeCause.LERP, new Style("Lerp", Material.LIGHT_BLUE_CONCRETE, Material.LIGHT_BLUE_STAINED_GLASS, "#8DE8FF"));
      BY_CAUSE.put(HitboxChangeCause.SNAP_RECONCILE, new Style("Snap", Material.YELLOW_CONCRETE, Material.YELLOW_STAINED_GLASS, "#FFE270"));
      BY_CAUSE.put(HitboxChangeCause.CLIENT_TICK_DIMENSIONS, new Style("Tick size", Material.MAGENTA_CONCRETE, Material.MAGENTA_STAINED_GLASS, "#FF98E4"));
      BY_CAUSE.put(HitboxChangeCause.RELATIVE_MOVE, new Style("Move", Material.LIME_CONCRETE, Material.LIME_STAINED_GLASS, "#A8F178"));
      BY_CAUSE.put(HitboxChangeCause.TELEPORT, new Style("TP", Material.RED_CONCRETE, Material.RED_STAINED_GLASS, "#FF807A"));
      BY_CAUSE.put(HitboxChangeCause.POSITION_SYNC, new Style("Sync", Material.ORANGE_CONCRETE, Material.ORANGE_STAINED_GLASS, "#FFBC55"));
      BY_CAUSE.put(HitboxChangeCause.SPAWN, new Style("Spawn", Material.WHITE_CONCRETE, Material.WHITE_STAINED_GLASS, "white"));
      BY_CAUSE.put(HitboxChangeCause.METADATA_DIMENSIONS, new Style("Resize"));
      BY_CAUSE.put(HitboxChangeCause.SCALE_ATTRIBUTE, new Style("Scale"));
      BY_CAUSE.put(HitboxChangeCause.LEGACY_SLEEP, new Style("Sleep"));
      BY_CAUSE.put(HitboxChangeCause.TYPE_CHANGE, new Style("Type"));
    }

    final String shortName;
    final Material solid;
    final Material glass;
    final String color;
    final String sprite;

    Style(String shortName) {
      this(shortName, Material.PURPLE_CONCRETE, Material.PURPLE_STAINED_GLASS, "#D5A5FF");
    }

    Style(String shortName, Material solid, Material glass, String color) {
      this.shortName = shortName;
      this.solid = solid;
      this.glass = glass;
      this.color = color;
      this.sprite = "block/" + solid.name().toLowerCase(Locale.ROOT);
    }
  }

  private static final class Entry {
    final Entity.HitboxChange change;
    final Style style;
    DebugWireframe trail;
    int ticksRemaining = VISIBLE_TICKS;

    Entry(Entity.HitboxChange change) {
      this.change = change;
      this.style = Style.BY_CAUSE.get(change.cause());
    }

    InspectionText describe(int protocol, Entity target, int sequence) {
      InspectionText text = new InspectionText(protocol);
      String name = target.playerName();
      text.line(null, name == null ? target.entityName() : name, "white");
      text.append(" #" + target.entityId() + "    Change " + sequence, "gray");
      text.line(style.sprite, change.cause().label(), style.color);
      if (change.detail() != null) {
        text.append("   " + change.detail(), "white");
      }

      BoundingBox box = change.newBox();
      BoundingBox previous = change.previousBox();
      if (previous == null) {
        text.reading("Size", size(box));
        return text;
      }

      double dx = visibleDelta(box.centerX() - previous.centerX());
      double dy = visibleDelta(box.minY - previous.minY);
      double dz = visibleDelta(box.centerZ() - previous.centerZ());
      if (dx != 0 || dy != 0 || dz != 0) {
        text.line(null, "Δ", "gray");
        axis(text, "X", dx, "#FF807A");
        axis(text, "Y", dy, "#A8F178");
        axis(text, "Z", dz, "#8DBAFF");
      }
      if (box.sizeX() != previous.sizeX() || box.sizeY() != previous.sizeY() || box.sizeZ() != previous.sizeZ()) {
        String before = size(previous);
        String after = size(box);
        if (!before.equals(after)) {
          text.line(null, "Size " + before + " → ", "gray");
          text.append(after, "white");
        }
      }
      return text;
    }

    private static String size(BoundingBox box) {
      return formatDouble(box.sizeX(), 2) + " × " + formatDouble(box.sizeY(), 2) + " × " + formatDouble(box.sizeZ(), 2);
    }

    private static double visibleDelta(double value) {
      // Recomputing a box center after a resize can leave a residual below display precision.
      return Math.abs(value) < 0.0000005 ? 0 : value;
    }

    private static void axis(InspectionText text, String axis, double value, String color) {
      if (value == 0) {
        return;
      }
      text.append("  " + axis + " ", color);
      double magnitude = Math.abs(value);
      text.append((value < 0 ? "-" : "+") + formatDouble(magnitude, magnitude < 0.001 ? 6 : 3), "white");
    }
  }
}

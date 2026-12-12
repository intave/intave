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

import de.jpx3.intave.block.state.BlockStates;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.math.MathHelper.formatDouble;

final class HitboxChangeOverlay implements DebugOverlay.Ticking {
  private static final int MAX_CHANGES = 6;
  private static final int VISIBLE_TICKS = 60;

  private static final MinecraftKey LERP_MATERIAL = MinecraftKey.withDefaultNamespace("light_blue_concrete");
  private static final MinecraftKey SNAP_RECONCILE_MATERIAL = MinecraftKey.withDefaultNamespace("yellow_concrete");
  private static final MinecraftKey CLIENT_DIMENSIONS_MATERIAL = MinecraftKey.withDefaultNamespace("magenta_concrete");
  private static final MinecraftKey RELATIVE_MOVE_MATERIAL = MinecraftKey.withDefaultNamespace("lime_concrete");
  private static final MinecraftKey TELEPORT_MATERIAL = MinecraftKey.withDefaultNamespace("red_concrete");
  private static final MinecraftKey POSITION_SYNC_MATERIAL = MinecraftKey.withDefaultNamespace("orange_concrete");
  private static final MinecraftKey METADATA_MATERIAL = MinecraftKey.withDefaultNamespace("purple_concrete");
  private static final MinecraftKey SPAWN_MATERIAL = MinecraftKey.withDefaultNamespace("white_concrete");

  private Integer targetEntityId;
  private int sequence;
  private final ArrayDeque<Entry> entries = new ArrayDeque<>(MAX_CHANGES);
  private final List<Integer> pendingDestroy = new ArrayList<>();

  void record(User user, Entity entity, Entity.HitboxChange change) {
    Entity nearest = nearestEntity(user);
    if (nearest == null || nearest.entityId() != entity.entityId()) return;

    if (targetEntityId == null || targetEntityId != entity.entityId()) {
      retireAll();
      targetEntityId = entity.entityId();
      sequence = 0;
    }

    if (!entries.isEmpty() && entries.getLast().change.newBox().equals(change.newBox())) {
      retire(entries.removeLast());
    }
    if (entries.size() == MAX_CHANGES) {
      retire(entries.removeFirst());
    }
    entries.addLast(new Entry(++sequence, entity.entityName(), entity.entityId(), change));
  }

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    Entity nearest = nearestEntity(user);
    if (nearest == null) {
      retireAll();
      targetEntityId = null;
    } else if (targetEntityId == null || targetEntityId != nearest.entityId()) {
      retireAll();
      targetEntityId = nearest.entityId();
      sequence = 0;
    }

    Iterator<Entry> iterator = entries.iterator();
    while (iterator.hasNext()) {
      Entry entry = iterator.next();
      if (entry.ticksRemaining <= 0) {
        retire(entry);
        iterator.remove();
      }
    }

    if (!pendingDestroy.isEmpty()) {
      int[] ids = new int[pendingDestroy.size()];
      for (int i = 0; i < ids.length; i++) {
        ids[i] = pendingDestroy.get(i);
      }
      pendingDestroy.clear();
      destroy.accept(ids);
    }

    int protocol = user.protocolVersion();
    for (Entry entry : entries) {
      if (entry.frame == null) {
        entry.frame = new DebugWireframe(allocate.applyAsInt(DebugWireframe.EDGE_COUNT), false);
        entry.label = new InspectionLabel(allocate.applyAsInt(1));
        BoundingBox box = entry.change.newBox();
        int stateId = BlockStates.stateOf(protocol, materialFor(entry.change.cause()), Collections.emptyMap()).id();
        entry.frame.update(protocol, stateId, box, packet -> PacketSender.sendSilently(user, packet));
        entry.label.update(
          user,
          Position.of(box.centerX(), box.maxY + 0.12, box.centerZ()),
          entry.describe(protocol).component()
        );
      }
      entry.ticksRemaining--;
    }
  }

  @Override
  public IntStream entityIds() {
    IntStream live = entries.stream()
      .filter(entry -> entry.frame != null)
      .flatMapToInt(Entry::entityIds);
    if (pendingDestroy.isEmpty()) {
      return live;
    }
    return IntStream.concat(live, pendingDestroy.stream().mapToInt(Integer::intValue));
  }

  private void retireAll() {
    for (Entry entry : entries) {
      retire(entry);
    }
    entries.clear();
  }

  private void retire(Entry entry) {
    if (entry.frame != null) {
      entry.entityIds().forEach(pendingDestroy::add);
    }
  }

  private static Entity nearestEntity(User user) {
    int selfId = user.player().getEntityId();
    Position viewer = user.meta().movement().position();
    Entity nearest = null;
    double nearestSquared = Double.POSITIVE_INFINITY;
    for (Entity entity : user.meta().connection().entities()) {
      if (entity instanceof Entity.Destroyed || entity.entityId() == selfId) continue;
      double squared = viewer.distanceSquared(entity.position.posX, entity.position.posY, entity.position.posZ);
      if (squared < nearestSquared
        || (squared == nearestSquared && nearest != null && entity.entityId() < nearest.entityId())) {
        nearest = entity;
        nearestSquared = squared;
      }
    }
    return nearest;
  }

  private static MinecraftKey materialFor(Entity.HitboxChange.Cause cause) {
    switch (cause) {
      case LERP:
        return LERP_MATERIAL;
      case SNAP_RECONCILE:
        return SNAP_RECONCILE_MATERIAL;
      case CLIENT_TICK_DIMENSIONS:
        return CLIENT_DIMENSIONS_MATERIAL;
      case RELATIVE_MOVE:
        return RELATIVE_MOVE_MATERIAL;
      case TELEPORT:
        return TELEPORT_MATERIAL;
      case POSITION_SYNC:
        return POSITION_SYNC_MATERIAL;
      case METADATA_DIMENSIONS:
      case SCALE_ATTRIBUTE:
      case LEGACY_SLEEP:
      case TYPE_CHANGE:
        return METADATA_MATERIAL;
      case SPAWN:
      default:
        return SPAWN_MATERIAL;
    }
  }

  private static String textColorFor(Entity.HitboxChange.Cause cause) {
    switch (cause) {
      case LERP:
        return "aqua";
      case SNAP_RECONCILE:
      case POSITION_SYNC:
        return "gold";
      case CLIENT_TICK_DIMENSIONS:
      case METADATA_DIMENSIONS:
      case SCALE_ATTRIBUTE:
      case LEGACY_SLEEP:
      case TYPE_CHANGE:
        return "light_purple";
      case RELATIVE_MOVE:
        return "green";
      case TELEPORT:
        return "red";
      case SPAWN:
      default:
        return "white";
    }
  }

  private static final class Entry {
    final int sequence;
    final String entityName;
    final int entityId;
    final Entity.HitboxChange change;
    DebugWireframe frame;
    InspectionLabel label;
    int ticksRemaining = VISIBLE_TICKS;

    Entry(int sequence, String entityName, int entityId, Entity.HitboxChange change) {
      this.sequence = sequence;
      this.entityName = entityName;
      this.entityId = entityId;
      this.change = change;
    }

    IntStream entityIds() {
      return IntStream.concat(frame.entityIds(), IntStream.of(label.entityId));
    }

    InspectionText describe(int protocol) {
      InspectionText text = new InspectionText(protocol);
      text.line(null, "#" + sequence + " " + change.cause().label(), textColorFor(change.cause()));
      if (change.detail() != null) {
        text.append("  " + change.detail(), "white");
      }
      BoundingBox box = change.newBox();
      BoundingBox previous = change.previousBox();
      if (previous == null) {
        text.line(null, entityName + " #" + entityId, "gray");
        return text;
      }
      double dx = box.centerX() - previous.centerX();
      double dy = box.minY - previous.minY;
      double dz = box.centerZ() - previous.centerZ();
      if (dx != 0 || dy != 0 || dz != 0) {
        text.reading("Δ", signed(dx) + ", " + signed(dy) + ", " + signed(dz));
      }
      if (box.sizeX() != previous.sizeX() || box.sizeY() != previous.sizeY() || box.sizeZ() != previous.sizeZ()) {
        text.reading("Size", formatDouble(box.sizeX(), 2) + " × " + formatDouble(box.sizeY(), 2) + " × " + formatDouble(box.sizeZ(), 2));
      }
      return text;
    }

    private static String signed(double value) {
      String formatted = formatDouble(Math.abs(value), 3);
      if ("0.000".equals(formatted)) {
        return "0.000";
      }
      return (value < 0 ? "-" : "+") + formatted;
    }
  }
}

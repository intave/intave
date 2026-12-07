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
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.world.raytrace.Raytracing;
import de.jpx3.intave.world.raytrace.UniversalRaytracer;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.math.MathHelper.formatDouble;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_19_4;

final class EntityInspectionOverlay implements DebugOverlay.Ticking {
  private static final UniversalRaytracer RAYTRACER = new UniversalRaytracer();
  private static final MinecraftKey MATERIAL = MinecraftKey.withDefaultNamespace("light_blue_concrete");
  private int ticksUntilSample;
  private Entity lastChatTarget;
  private Map<Integer, String> lastChatMetadata;
  private DebugWireframe frame;
  private int stateId;
  private InspectionLabel label;

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    if (ticksUntilSample-- > 0) return;
    boolean displays = user.protocolVersion() >= VER_1_19_4;
    ticksUntilSample = displays ? 1 : 3;
    MovementMetadata movement = user.meta().movement();
    Position eyes = movement.position().add(0, movement.eyeHeight(), 0);
    RawVector3d start = eyes.toNativeVec();
    RawVector3d end = start.add(RawVector3d.fromBukkit(movement.lookVector()).scale(Raytracing.reachDistanceOf(user)));
    int selfId = user.player().getEntityId();
    Entity target = null;
    RawVector3d nearestHit = null;
    double nearestSquared = Double.POSITIVE_INFINITY;
    for (Entity entity : user.meta().connection().entities()) {
      if (entity instanceof Entity.Destroyed || entity.entityId() == selfId) continue;
      BoundingBox box = entity.boundingBox();
      RawVector3d hit = start;
      if (!box.contains(eyes)) {
        MovingObjectPosition intercept = box.calculateIntercept(start, end);
        if (intercept == null) continue;
        hit = intercept.hitVec;
      }
      double squared = start.squareDistanceTo(hit);
      if (squared < nearestSquared || (squared == nearestSquared && target != null && entity.entityId() < target.entityId())) {
        target = entity;
        nearestHit = hit;
        nearestSquared = squared;
      }
    }

    if (target == null || !RAYTRACER.hasClearLoadedPath(user.blockCache(), user.player().getWorld(), eyes, nearestHit.toPosition())) {
      if (frame != null) {
        destroy.accept(entityIds().toArray());
        frame = null;
        label = null;
      }
      lastChatTarget = null;
      lastChatMetadata = null;
      return;
    }

    BoundingBox box = target.boundingBox();
    if (displays) {
      if (frame == null) {
        frame = new DebugWireframe(allocate.applyAsInt(DebugWireframe.EDGE_COUNT), false);
        label = new InspectionLabel(allocate.applyAsInt(1));
        stateId = BlockStates.stateOf(user.protocolVersion(), MATERIAL, Collections.emptyMap()).id();
      }
      frame.update(user.protocolVersion(), stateId, box, packet -> PacketSender.sendSilently(user, packet));
      label.update(user, Position.of(box.centerX(), box.maxY + 0.08, box.centerZ()), describe(user, target, box, nearestSquared).component());
    } else {
      DebugBoxRenderer.particles(user, box);
      Map<Integer, String> fields = target.metadataSnapshot();
      if (lastChatTarget != target) {
        user.sendMessage(describe(user, target, box, nearestSquared).chat());
        lastChatTarget = target;
      } else if (fields != lastChatMetadata) {
        StringBuilder changes = new StringBuilder();
        fields.forEach((index, value) -> {
          if (!value.equals(lastChatMetadata.get(index))) changes.append("\n#").append(index).append(' ').append(value);
        });
        if (changes.length() > 0) user.sendMessage(target.entityName() + " #" + target.entityId() + changes);
      }
      lastChatMetadata = fields;
    }
  }

  private InspectionText describe(User user, Entity target, BoundingBox box, double distanceSquared) {
    InspectionText text = new InspectionText(user.protocolVersion());
    text.line(null, target.entityName(), "aqua");
    text.append(" #" + target.entityId(), "gray");
    text.append("   " + formatDouble(Math.sqrt(distanceSquared), 2) + " blocks", "white");
    text.reading("Position", target.position.toPosition().format(2));
    text.reading("Hitbox", formatDouble(box.sizeX(), 2) + " × " + formatDouble(box.sizeY(), 2) + " × " + formatDouble(box.sizeZ(), 2));
    text.line(null, "Client sync ", "gray");
    text.append(target.clientSynchronized ? "confirmed" : "unconfirmed", target.clientSynchronized ? "green" : "yellow");
    text.append("   Pending feedback ", "gray");
    long pending = target.pendingFeedbackPackets();
    text.append(Long.toString(pending), pending == 0 ? "white" : "yellow");

    ConnectionMetadata connection = user.meta().connection();
    Integer vehicle = connection.vehicleOf(target.entityId());
    if (vehicle != null) text.reading("Vehicle", "#" + vehicle);
    List<Integer> passengers = connection.sittingOn(target.entityId());
    if (!passengers.isEmpty()) {
      StringJoiner ids = new StringJoiner(", ");
      passengers.forEach(id -> ids.add("#" + id));
      text.reading("Passengers", ids.toString());
    }

    Map<Integer, String> fields = target.metadataSnapshot();
    if (fields.isEmpty()) {
      text.line(null, "No metadata entries received", "gray");
    } else {
      text.line(null, "Metadata (" + fields.size() + ")", "aqua");
      fields.forEach((index, value) -> text.reading("#" + index, value));
    }
    return text;
  }

  @Override
  public IntStream entityIds() {
    return frame == null ? IntStream.empty() : IntStream.concat(frame.entityIds(), IntStream.of(label.entityId));
  }
}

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

import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.state.BlockStates;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.mutable.MutableEntityPositionPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.world.raytrace.Raytracing;
import de.jpx3.intave.world.raytrace.UniversalRaytracer;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_TELEPORT;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_19_4;

/** The block under one viewer's crosshair, sampled on their connection event loop. */
final class BlockInspectionOverlay implements DebugOverlay.Ticking {
  private static final UniversalRaytracer RAYTRACER = new UniversalRaytracer();
  private static final MinecraftKey HIT_MATERIAL = MinecraftKey.withDefaultNamespace("gold_block");
  private static final float HIT_SIZE = 1f / 16;
  private final ShapeLayer collisions = new ShapeLayer("orange_concrete", 1f / 64);
  private final ShapeLayer selection = new ShapeLayer("cyan_concrete", 1f / 96);
  private int ticksUntilSample;
  private InspectionLabel label;
  private int markerId;
  private Position markerPosition;
  private String lastChatText;

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    if (ticksUntilSample-- > 0) return;
    boolean displays = user.protocolVersion() >= VER_1_19_4;
    ticksUntilSample = displays ? 1 : 3;
    MovementMetadata movement = user.meta().movement();
    Position eyes = movement.position().add(0, movement.eyeHeight(), 0);
    Position end = eyes.add(RawVector3d.fromBukkit(movement.lookVector()).scale(Raytracing.blockReachDistanceOf(user)));
    BlockCache cache = user.blockCache();
    MovingObjectPosition hit = RAYTRACER.raytraceLoaded(cache, user.player().getWorld(), eyes, end);
    if (hit == null) {
      if (label != null) {
        destroy.accept(entityIds().toArray());
        collisions.frames.clear();
        selection.frames.clear();
        label = null;
        markerPosition = null;
      }
      lastChatText = null;
      return;
    }

    BlockPosition pos = hit.getBlockPos();
    BlockCacheEntry state = cache.stateAt(pos.getX(), pos.getY(), pos.getZ());
    Set<BoundingBox> solid = new LinkedHashSet<>(state.collisionShape().elementaryBoxes());
    Set<BoundingBox> outline = new LinkedHashSet<>(state.outlineShape().elementaryBoxes());
    int selectionCount = outline.size();
    outline.removeAll(solid);
    boolean details = !displays || movement.isSneaking();
    BlockInspectionText text = new BlockInspectionText(user.protocolVersion(), state, hit, eyes);
    text.shapes(solid.size(), selectionCount, outline.size());
    text.fluid(Fluids.fluidStateOf(state.type(), state.variantIndex()), details);
    if (details) text.details(state, hit);
    text.cache(cache.isClientSpeculatingAt(pos.getX(), pos.getY(), pos.getZ()),
      cache.currentlyInOverride(pos.getX(), pos.getY(), pos.getZ()), details);
    if (displays) {
      IntStream.Builder retired = IntStream.builder();
      collisions.update(user, solid, allocate, retired);
      selection.update(user, outline, allocate, retired);
      destroy.accept(retired.build().toArray());
      double top = state.outlineShape().outline().maxY;
      if (!solid.isEmpty()) top = Math.max(top, state.collisionShape().outline().maxY);
      if (label == null) {
        label = new InspectionLabel(allocate.applyAsInt(1));
        markerId = allocate.applyAsInt(1);
      }
      label.update(user, Position.of(pos.getX() + 0.5, top + 0.08, pos.getZ() + 0.5), text.component());
      updateHitMarker(user, hit);
    } else {
      solid.forEach(box -> DebugBoxRenderer.particles(user, box));
      outline.forEach(box -> DebugBoxRenderer.particles(user, box));
      String message = text.chat();
      if (!message.equals(lastChatText)) user.sendMessage(message);
      lastChatText = message;
    }
  }

  private void updateHitMarker(User user, MovingObjectPosition hit) {
    // A block display starts at its lower corner. Rest the cube on the face at the ray intersection.
    float half = HIT_SIZE / 2;
    Position corner = hit.hitVec.add(hit.sideHit.directionVector().scale(half)).add(-half, -half, -half).toPosition();
    if (corner.equals(markerPosition)) return;
    int protocol = user.protocolVersion();
    if (markerPosition == null) {
      int stateId = BlockStates.stateOf(protocol, HIT_MATERIAL, Collections.emptyMap()).id();
      PacketSender.sendSilently(user, EntitySpawnWirePacket.blockDisplay(protocol, markerId, UUID.randomUUID(), corner));
      PacketSender.sendSilently(user, EntityMetadataWirePacket.blockDisplay(protocol, markerId, stateId, HIT_SIZE, HIT_SIZE, HIT_SIZE));
    } else {
      MutableEntityPositionPacket move = WirePackets.createPlayPacket(ENTITY_TELEPORT, protocol);
      move.setEntityId(markerId);
      move.setPosition(corner);
      PacketSender.sendSilently(user, move);
    }
    markerPosition = corner;
  }

  @Override
  public IntStream entityIds() {
    IntStream shapes = IntStream.concat(collisions.entityIds(), selection.entityIds());
    return label == null ? shapes : IntStream.concat(shapes, IntStream.of(label.entityId, markerId));
  }

  private static final class ShapeLayer {
    private final MinecraftKey material;
    private final float thickness;
    private final List<DebugWireframe> frames = new ArrayList<>();

    ShapeLayer(String material, float thickness) {
      this.material = MinecraftKey.withDefaultNamespace(material);
      this.thickness = thickness;
    }

    IntStream entityIds() {
      return frames.stream().flatMapToInt(DebugWireframe::entityIds);
    }

    void update(User user, Set<BoundingBox> boxes, IntUnaryOperator allocate, IntStream.Builder retired) {
      while (frames.size() > boxes.size()) frames.remove(frames.size() - 1).entityIds().forEach(retired);
      if (boxes.isEmpty()) return;
      int protocol = user.protocolVersion();
      int stateId = BlockStates.stateOf(protocol, material, Collections.emptyMap()).id();
      int index = 0;
      for (BoundingBox box : boxes) {
        DebugWireframe frame = index < frames.size() ? frames.get(index) : null;
        if (frame == null || !frame.canDisplayCollisionAt(box)) {
          DebugWireframe next = new DebugWireframe(allocate.applyAsInt(DebugWireframe.EDGE_COUNT), true, thickness);
          if (frame == null) frames.add(next);
          else frames.set(index, next).entityIds().forEach(retired);
          frame = next;
        }
        frame.update(protocol, stateId, box, packet -> PacketSender.sendSilently(user, packet));
        index++;
      }
    }
  }
}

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
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityPositionWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.world.raytrace.Raytracing;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.version.ProtocolVersions.VER_1_19_4;

/** The block under one viewer's crosshair, sampled on their connection event loop. */
final class BlockInspectionOverlay implements DebugOverlay.Ticking {
  private static final Material HIT_MATERIAL = Material.GOLD_BLOCK;
  private static final float HIT_SIZE = 1f / 16;
  private final ShapeLayer collisions = new ShapeLayer(Material.ORANGE_CONCRETE, 1f / 64);
  private final ShapeLayer selection = new ShapeLayer(Material.CYAN_CONCRETE, 1f / 96);
  private int ticksUntilSample;
  private InspectionLabel label;
  private int markerId;
  private Position markerPosition;
  private String lastChatText;

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    if (ticksUntilSample-- > 0) {
      return;
    }
    boolean displays = user.protocolVersion() >= VER_1_19_4;
    ticksUntilSample = displays ? 1 : 3;
    MovementMetadata movement = user.meta().movement();
    Position eyes = movement.position().add(0, movement.eyeHeight(), 0);
    BlockView blocks = user.blocks();
    MovingObjectPosition hit = Raytracing.targetedBlock(user, eyes);
    if (hit == null) {
      if (label != null) {
        destroy.accept(entityIds().toArray());
        collisions.clear();
        selection.clear();
        label = null;
        markerPosition = null;
      }
      lastChatText = null;
      return;
    }

    BlockPosition pos = hit.getBlockPos();
    BlockState state = blocks.stateAt(pos);
    BlockShape collisionShape = blocks.playerCollisionShapeAt(state, pos);
    BlockShape outlineShape = blocks.outlineShapeAt(state, pos);
    Set<BoundingBox> solid = new LinkedHashSet<>(collisionShape.elementaryBoxes());
    Set<BoundingBox> outline = new LinkedHashSet<>(outlineShape.elementaryBoxes());
    int selectionCount = outline.size();
    outline.removeAll(solid);
    boolean details = !displays || movement.isSneaking();
    BlockInspectionText text = new BlockInspectionText(user.protocolVersion(), state, hit, eyes);
    text.shapes(solid.size(), selectionCount, outline.size());
    text.fluid(blocks.fluidAt(pos), details);
    if (details) {
      text.details(state, hit);
    }
    text.terrain(blocks.hasSequencedPrediction(pos.getX(), pos.getY(), pos.getZ()),
      blocks.hasPrediction(pos.getX(), pos.getY(), pos.getZ()), details);
    if (displays) {
      IntStream.Builder retired = IntStream.builder();
      collisions.update(user, solid, allocate, retired);
      selection.update(user, outline, allocate, retired);
      destroy.accept(retired.build().toArray());
      double top = outlineShape.outline().maxY;
      if (!solid.isEmpty()) {
        top = Math.max(top, collisionShape.outline().maxY);
      }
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
      if (!message.equals(lastChatText)) {
        user.sendMessage(message);
      }
      lastChatText = message;
    }
  }

  private void updateHitMarker(User user, MovingObjectPosition hit) {
    // A block display starts at its lower corner. Rest the cube on the face at the ray intersection.
    float half = HIT_SIZE / 2;
    Position corner = hit.hitVec.add(hit.sideHit.directionVector().scale(half)).add(-half, -half, -half).toPosition();
    if (corner.equals(markerPosition)) {
      return;
    }
    int protocol = user.protocolVersion();
    if (markerPosition == null) {
      int stateId = Blocks.forProtocol(protocol).defaultStateId(HIT_MATERIAL);
      PacketSender.sendSilently(user, EntitySpawnWirePacket.blockDisplay(protocol, markerId, UUID.randomUUID(), corner));
      PacketSender.sendSilently(user, EntityMetadataWirePacket.blockDisplay(protocol, markerId, stateId, HIT_SIZE, HIT_SIZE, HIT_SIZE));
    } else {
      PacketSender.sendSilently(user, EntityPositionWirePacket.teleport(protocol, markerId, corner));
    }
    markerPosition = corner;
  }

  @Override
  public IntStream entityIds() {
    IntStream shapes = IntStream.concat(collisions.entityIds(), selection.entityIds());
    return label == null ? shapes : IntStream.concat(shapes, IntStream.of(label.entityId, markerId));
  }
}

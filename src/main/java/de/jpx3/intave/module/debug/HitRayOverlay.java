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
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.mutable.MutableEntityPositionPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;

import java.util.Collections;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_TELEPORT;

final class HitRayOverlay implements DebugOverlay.Ticking {
  private static final MinecraftKey MATERIAL = MinecraftKey.withDefaultNamespace("lime_concrete");
  private static final int VISIBLE_TICKS = 20;
  private int ticksRemaining;
  private Position origin;
  private RawVector3d delta;
  private Position displayedOrigin;
  private RawVector3d displayedDelta;
  private int entityId;
  private int stateId;

  // An interaction can evaluate many candidate rays. Draw the latest sample once per client tick.
  void record(RawVector3d from, RawVector3d to) {
    origin = from.toPosition();
    delta = to.subtract(from);
    double lengthSquared = delta.lengthSqr();
    ticksRemaining = lengthSquared > 0 && Double.isFinite(lengthSquared) ? VISIBLE_TICKS : 0;
  }

  @Override
  public boolean active() {
    return ticksRemaining > 0;
  }

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    if (ticksRemaining-- != VISIBLE_TICKS) return;
    int protocol = user.protocolVersion();
    if (displayedOrigin == null) {
      entityId = allocate.applyAsInt(1);
      stateId = BlockStates.stateOf(protocol, MATERIAL, Collections.emptyMap()).id();
      PacketSender.sendSilently(user, EntitySpawnWirePacket.blockDisplay(protocol, entityId, UUID.randomUUID(), origin));
    } else if (!origin.equals(displayedOrigin)) {
      MutableEntityPositionPacket move = WirePackets.createPlayPacket(ENTITY_TELEPORT, protocol);
      move.setEntityId(entityId);
      move.setPosition(origin);
      PacketSender.sendSilently(user, move);
    }
    if (displayedDelta == null || delta.squareDistanceTo(displayedDelta) != 0) {
      PacketSender.sendSilently(user, EntityMetadataWirePacket.blockDisplayLine(protocol, entityId, stateId,
        RawVector3d.ZERO, delta, 1f / 64));
    }
    displayedOrigin = origin;
    displayedDelta = delta;
  }

  @Override
  public IntStream entityIds() {
    return displayedOrigin == null ? IntStream.empty() : IntStream.of(entityId);
  }
}

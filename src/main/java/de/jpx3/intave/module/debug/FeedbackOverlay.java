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

import de.jpx3.intave.module.feedback.analysis.FeedbackStream;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityPositionWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;

import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_19_4;

final class FeedbackOverlay implements DebugOverlay.Ticking {
  private final FeedbackTimeline timeline = new FeedbackTimeline();
  private Position anchor;
  private int entityId, refreshInTicks;
  private long lastIdleSequence = -1;

  @Override
  public void subscribe(User user) {
    timeline.subscribe(user);
  }

  @Override
  public void close() {
    timeline.close();
  }

  @Override
  public IntStream entityIds() {
    return anchor == null ? IntStream.empty() : IntStream.of(entityId);
  }

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    int protocol = user.protocolVersion();
    if (protocol < VER_1_19_4) return;
    MovementMetadata movement = user.meta().movement();
    Position eyes = movement.position().add(0, movement.eyeHeight(), 0);
    boolean first = anchor == null;
    if (!first && !eyes.equals(anchor)) {
      PacketSender.sendSilently(user, EntityPositionWirePacket.teleport(protocol, entityId, eyes));
    }
    anchor = eyes;
    if (--refreshInTicks > 0) return;
    refreshInTicks = 4;
    long sequence = user.meta().connection().transactionNumCounter;
    if (sequence == lastIdleSequence) return;
    FeedbackStream feedback = user.meta().connection().feedback();
    lastIdleSequence = feedback.pendingCount() == 0 ? sequence : -1;
    InspectionText text = new InspectionText(protocol);
    text.line(null, "Feedback timing", "white");
    timeline.display((line, color) -> text.line(null, line, color), System.nanoTime(), feedback);
    if (first) {
      entityId = allocate.applyAsInt(1);
      PacketSender.sendSilently(user, EntitySpawnWirePacket.textDisplay(protocol, entityId, UUID.randomUUID(), eyes));
      PacketSender.sendSilently(user, EntityMetadataWirePacket.billboardPanel(protocol, entityId, text.component(),
        1.05f, -0.65f, -PANEL_DEPTH, 0.225f, true));
    } else {
      PacketSender.sendSilently(user, EntityMetadataWirePacket.textDisplayContent(protocol, entityId, text.component()));
    }
  }
}

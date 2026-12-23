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

package de.jpx3.intave.module.feedback.analysis;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.share.Motion;

import static de.jpx3.intave.module.feedback.FeedbackOptions.*;

public final class FeedbackEvent {
  private final long sequence, key, requestedNanos;
  private final FeedbackTransport transport;
  private final FeedbackPosition position;
  private final @Nullable FeedbackSource source;
  private final int options;

  public FeedbackEvent(
    long sequence, long key, long requestedNanos, FeedbackTransport transport,
    FeedbackPosition position, @Nullable FeedbackSource source, int options
  ) {
    this.sequence = sequence;
    this.key = key;
    this.requestedNanos = requestedNanos;
    this.transport = transport;
    this.position = position;
    this.source = source;
    this.options = options;
  }

  public long sequence() {
    return sequence;
  }

  public long groupId() {
    return source == null ? sequence : source.groupId;
  }

  public long key() {
    return key;
  }

  public long requestedNanos() {
    return requestedNanos;
  }

  public FeedbackTransport transport() {
    return transport;
  }

  public FeedbackPosition position() {
    return position;
  }

  public @Nullable Server source() {
    return source == null ? null : source.type;
  }

  public @Nullable Integer entityId() {
    return source == null ? null : source.entityId;
  }

  /** Defensive copy of the motion at synchronization time, when present. */
  public @Nullable Motion motion() {
    return source == null ? null : source.motion();
  }

  public boolean onGround() {
    return source != null && source.onGround;
  }

  public int options() {
    return options;
  }

  public boolean entityNear() {
    return matches(TRACER_ENTITY_IS_NEAR, options);
  }

  public boolean entityFar() {
    return matches(TRACER_ENTITY_IS_FAR, options);
  }

  public boolean movedCloser() {
    return matches(TRACER_ENTITY_MOVED_CLOSER, options);
  }

  public boolean movedFarther() {
    return matches(TRACER_ENTITY_MOVED_FARTHER, options);
  }
}

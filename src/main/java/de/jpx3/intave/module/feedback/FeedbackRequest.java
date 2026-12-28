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

package de.jpx3.intave.module.feedback;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.module.feedback.analysis.FeedbackEvent;
import de.jpx3.intave.module.feedback.analysis.FeedbackPosition;
import de.jpx3.intave.module.feedback.analysis.FeedbackSource;
import de.jpx3.intave.module.feedback.analysis.FeedbackTransport;
import de.jpx3.intave.module.feedback.key.KeyGenerator;
import de.jpx3.intave.packet.contract.Packet;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class FeedbackRequest<T> {
  private final FeedbackCallback<T> callback;
  private final FeedbackObserver observer;
  private final T obj;
  private final @Nullable KeyGenerator generator;
  private final @Nullable Packet sentPacket;
  private final long userKey;
  private final long key;
  private final long created;
  private final int options;
  private final @Nullable FeedbackEvent event;
  private @Nullable List<Runnable> afterAcknowledgement;

  private boolean preThreadInjectionPassed = false;
  private @Nullable String debugSource;

  FeedbackRequest(
    FeedbackCallback<T> callback,
    FeedbackObserver observer,
    T obj, @Nullable KeyGenerator generator,
    @Nullable Packet sentPacket,
    long userKey,
    long key, int options
  ) {
    this(callback, observer, obj, generator, sentPacket, userKey, key, options,
      sentPacket == null ? FeedbackPosition.EXTERNAL : FeedbackPosition.STANDALONE, null);
  }

  FeedbackRequest(
    FeedbackCallback<T> callback, FeedbackObserver observer, T obj,
    @Nullable KeyGenerator generator, @Nullable Packet sentPacket, long userKey, long key, int options,
    FeedbackPosition position, @Nullable FeedbackSource source
  ) {
    this.callback = callback;
    this.observer = observer;
    this.obj = obj;
    this.generator = generator;
    this.sentPacket = sentPacket;
    this.userKey = userKey;
    this.key = key;
    this.options = options;
    this.created = System.nanoTime();
    // Appended callbacks share a request and never create another stream entry.
    this.event = generator == null ? null : new FeedbackEvent(
      key, userKey, created, FeedbackTransport.of(generator), position, source, options
    );
  }

  FeedbackEvent event() {
    if (event == null) {
      throw new IllegalStateException("Appended feedback has no independent request");
    }
    return event;
  }

  void sent() {
    if (observer != null) {
      observer.sent(this);
    }
  }

  void afterAcknowledgement(Runnable action) {
    if (afterAcknowledgement == null) {
      afterAcknowledgement = new ArrayList<>();
    }
    afterAcknowledgement.add(action);
  }

  void acknowledge(Player player) {
    try {
      if (callback != null) {
        callback.success(player, obj);
      }
      if (observer != null) {
        observer.received(this);
      }
    } catch (Exception e) {
      if (IntaveControl.DEBUG) {
        IntaveLogger.logger().error("Error while acknowledging " + callback + " for " + player, e);
      }
    }
    if (afterAcknowledgement != null) {
      for (Runnable action : afterAcknowledgement) {
        try {
          action.run();
        } catch (Exception e) {
          IntaveLogger.report("Failed to apply feedback callback", e);
        }
      }
      afterAcknowledgement = null;
    }
  }

  T target() {
    return obj;
  }

  FeedbackCallback<T> callback() {
    return callback;
  }

  long userKey() {
    return userKey;
  }

  boolean uses(KeyGenerator generator) {
    return this.generator == generator;
  }

  boolean isIntaveRequest() {
    return sentPacket != null;
  }

  boolean sentAs(Packet packet) {
    return sentPacket == packet;
  }

  long num() {
    return key;
  }

  void setDebugSource(@Nullable String debugSource) {
    this.debugSource = debugSource;
  }

  String debugContext() {
    if (!isIntaveRequest()) return "[transport=external]";
    return debugSource == null ? "[transport=native]" : "[transport=native, source=" + debugSource + "]";
  }

  public boolean preThreadInjectionPassed() {
    return preThreadInjectionPassed;
  }

  public void verifyPreThreadInjection() {
    preThreadInjectionPassed = true;
  }

  public long requestedAsNanos() {
    return created;
  }

  public long passedTime() {
    return passedTimeAs(TimeUnit.MILLISECONDS);
  }

  public long passedTimeAs(TimeUnit unit) {
    return unit.convert(System.nanoTime() - created, TimeUnit.NANOSECONDS);
  }

  public int options() {
    return options;
  }
}

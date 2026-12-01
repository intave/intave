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
import org.bukkit.entity.Player;

import java.util.concurrent.TimeUnit;

public class FeedbackRequest<T> {
  private final FeedbackCallback<T> callback;
  private final FeedbackObserver observer;
  private final T obj;
  private final short userKey;
  private final long key;
  private final long created;
  private final int options;

  private boolean preThreadInjectionPassed = false;
  private int pingId;
  private @Nullable String debugSource;

  void setDebugSource(@Nullable String debugSource) {
    this.debugSource = debugSource;
  }

  String debugContext() {
    return debugSource == null ? "[transport=native]" : "[transport=native, source=" + debugSource + "]";
  }

  void useUnmaskedPing() {
    pingId = userKey;
  }

  int pingId() {
    return pingId;
  }

  FeedbackRequest(
    FeedbackCallback<T> callback,
    FeedbackObserver observer,
    T obj, short userKey,
    long key, int options
  ) {
    this.callback = callback;
    this.observer = observer;
    this.obj = obj;
    this.userKey = userKey;
    this.pingId = FeedbackSender.PING_MASK | Short.toUnsignedInt(userKey);
    this.key = key;
    this.options = options;
    this.created = System.nanoTime();
  }

  void sent() {
    if (observer != null) {
      observer.sent(this);
    }
  }

  void acknowledge(Player player) {
    try {
      callback.success(player, obj);
      if (observer != null) {
        observer.received(this);
      }
    } catch (Exception e) {
      if (IntaveControl.DEBUG) {
        IntaveLogger.logger().error("Error while acknowledging " + callback + " for " + player);
        e.printStackTrace();
      }
    }
  }

  T target() {
    return obj;
  }

  FeedbackCallback<T> callback() {
    return callback;
  }

  short userKey() {
    return userKey;
  }

  long num() {
    return key;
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

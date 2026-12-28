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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.module.feedback.analysis.FeedbackEvent;
import de.jpx3.intave.module.feedback.key.KeyGenerator;
import de.jpx3.intave.packet.contract.Packet;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public final class FeedbackQueue {
  private final Long2ObjectMap<FeedbackEntry> localAccess = new Long2ObjectOpenHashMap<>();
  private FeedbackEntry head, tail;
  private int size;
  private final ReadWriteLock lock = new ReentrantReadWriteLock();
  private final Lock readLock = lock.readLock();
  private final Lock writeLock = lock.writeLock();

  /** Outbound work after the most recently sent request, including its own acknowledgement callback. */
  public void afterLastRequest(Runnable action) {
    writeLock.lock();
    try {
      if (tail != null) {
        tail.request.afterAcknowledgement(action);
        return;
      }
    } finally {
      writeLock.unlock();
    }
    action.run();
  }

  public void add(FeedbackRequest<?> request) {
    FeedbackEntry entry = new FeedbackEntry(request);
    writeLock.lock();
    try {
      FeedbackEntry existing = localAccess.putIfAbsent(request.userKey(), entry);
      if (existing != null) {
        existing.appendSameUserKey(entry);
      }
      if (head == null) {
        head = tail = entry;
      } else {
        tail.setFollowingRequest(entry);
        tail = entry;
      }
      size++;
    } finally {
      writeLock.unlock();
    }
  }

  public @Nullable FeedbackEvent oldestEvent() {
    FeedbackRequest<?> oldest = peek();
    return oldest == null ? null : oldest.event();
  }

  public List<FeedbackEvent> pendingEvents() {
    readLock.lock();
    try {
      List<FeedbackEvent> pending = new ArrayList<>(size);
      for (FeedbackEntry entry = head; entry != null; entry = entry.followingRequest()) {
        pending.add(entry.request.event());
      }
      return pending;
    } finally {
      readLock.unlock();
    }
  }

  public FeedbackRequest<?> peek() {
    readLock.lock();
    try {
      return head == null ? null : head.request;
    } finally {
      readLock.unlock();
    }
  }

  public FeedbackRequest<?> peek(long userKey) {
    readLock.lock();
    try {
      FeedbackEntry entry = localAccess.get(userKey);
      return entry == null ? null : entry.request;
    } finally {
      readLock.unlock();
    }
  }

  @Nullable
  public FeedbackRequest<?> peek(
    KeyGenerator generator, long userKey, @Nullable Packet sentPacket
  ) {
    readLock.lock();
    try {
      for (FeedbackEntry entry = localAccess.get(userKey); entry != null; entry = entry.nextSameUserKeyEntry()) {
        FeedbackRequest<?> request = entry.request;
        if (request.uses(generator) && (sentPacket == null || request.sentAs(sentPacket))) {
          return request;
        }
      }
      return null;
    } finally {
      readLock.unlock();
    }
  }

  public FeedbackRequest<?> poll() {
    writeLock.lock();
    try {
      if (head == null) {
        return null;
      }
      FeedbackEntry entry = head;
      head = head.followingRequest();
      if (head == null) {
        tail = null;
      }
      long userKey = entry.request.userKey();
      FeedbackEntry replacement = entry.nextSameUserKeyEntry();
      if (replacement != null) {
        localAccess.put(userKey, replacement);
      } else {
        localAccess.remove(userKey);
      }
      if (replacement != null) {
        replacement.sameUserKeyTail = entry.sameUserKeyTail;
        entry.sameUserKeyNext = null;
      }
      size--;
      return entry.request;
    } finally {
      writeLock.unlock();
    }
  }

  // can be a bit expensive, shouldn't be used too often though
  public synchronized List<FeedbackRequest<?>> pollUpTo(long globalKey) {
    writeLock.lock();
    try {
      if (head == null) {
        return Collections.emptyList();
      }
      FeedbackEntry entry = head;
      List<FeedbackRequest<?>> list = null;
      while (entry != null && entry.globalIndex() < globalKey) {
        if (list == null) {
          list = new ArrayList<>();
        }
        list.add(entry.request);
        head = head.followingRequest();
        if (head == null) {
          tail = null;
        }
        FeedbackEntry replacement = entry.nextSameUserKeyEntry();
        long userKey = entry.request.userKey();
        if (replacement != null) {
          localAccess.put(userKey, replacement);
        } else {
          localAccess.remove(userKey);
        }
        if (replacement != null) {
          replacement.sameUserKeyTail = entry.sameUserKeyTail;
          entry.sameUserKeyNext = null;
        }
        size--;
        entry = head;
        if (list.size() > 500 && list.size() % 100 == 0) {
          writeLock.unlock();
          writeLock.lock();
        }
      }
      return list == null ? Collections.emptyList() : list;
    } finally {
      writeLock.unlock();
    }
  }

  public synchronized boolean hasUserKey(long userKey) {
    readLock.lock();
    try {
      return localAccess.containsKey(userKey);
    } finally {
      readLock.unlock();
    }
  }

  public synchronized int size() {
    readLock.lock();
    try {
      return size;
    } finally {
      readLock.unlock();
    }
  }

  public static class FeedbackEntry {
    private final FeedbackRequest<?> request;
    private FeedbackEntry nextRequest;
    private FeedbackEntry sameUserKeyNext;
    private FeedbackEntry sameUserKeyTail;

    public FeedbackEntry(FeedbackRequest<?> request) {
      this.request = request;
    }

    public FeedbackEntry followingRequest() {
      return nextRequest;
    }

    public void setFollowingRequest(FeedbackEntry nextRequest) {
      this.nextRequest = nextRequest;
    }

    public FeedbackEntry nextSameUserKeyEntry() {
      return sameUserKeyNext;
    }

    public void appendSameUserKey(FeedbackEntry entry) {
      if (sameUserKeyNext == null) {
        sameUserKeyNext = entry;
      } else {
        sameUserKeyTail.sameUserKeyNext = entry;
      }
      sameUserKeyTail = entry;
    }

    public long globalIndex() {
      return request.num();
    }

    @Override
    public String toString() {
      return "FeedbackEntry{" +
        "request=" + request +
        ", nextRequest=" + nextRequest +
        ", sameUserKeyNext=" + sameUserKeyNext +
        ", userKey=" + request.userKey() +
        '}';
    }
  }
}

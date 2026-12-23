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

package de.jpx3.intave.check.interaction.interaction;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.share.BlockPosition;

import java.util.LinkedList;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

public class BlockTrustChain {
  public static final int MAXIMUM_CHAIN_LENGTH = 5;
  public static final int MAXIMUM_CHAIN_AGE = 5000;

  private final Map<BlockPosition, Queue<BlockTrust>> pendingMap = new ConcurrentHashMap<>();
  private final ReentrantLock lock = new ReentrantLock();

  public boolean tryAction(BlockPosition position, BlockPosition anchor) {
    return tryAction(position, anchor, System.currentTimeMillis());
  }

  boolean tryAction(BlockPosition position, BlockPosition anchor, long now) {
    lock.lock();
    try {
      clearExpired(now);
      Queue<BlockTrust> queue = pendingMap.get(anchor);
      BlockTrust anchorTrust = queue == null ? null : queue.peek();
      if (IntaveControl.DEBUG_INTERACTION_TRUST_CHAIN) {
        System.out.println("tryAction(" + position + ", " + anchor + ")");
      }
      if (anchorTrust != null) {
        if (IntaveControl.DEBUG_INTERACTION_TRUST_CHAIN) {
          System.out.println("  anchorTrust = " + anchorTrust);
        }
        int chainLength = anchorTrust.chainLength();
        boolean trusted = anchorTrust.hasBenefitOfDoubt(now);
        if (!trusted || chainLength > MAXIMUM_CHAIN_LENGTH) {
          if (IntaveControl.DEBUG_INTERACTION_TRUST_CHAIN) {
            System.out.println("  return false, benefitOfDoubt = " + trusted + ", chainLength = " + chainLength);
          }
          return false;
        }
      }
      // if anchor is not pending, placement is not speculative
      pendingMap
        .computeIfAbsent(position, x -> new LinkedList<>())
        .add(new BlockTrust(anchorTrust, nextTick(), now));
      if (IntaveControl.DEBUG_INTERACTION_TRUST_CHAIN) {
        System.out.println("  return true");
      }
      return true;
    } finally {
      lock.unlock();
    }
  }

  public boolean collapseState(
    BlockPosition position, boolean valid
  ) {
    lock.lock();
    try {
      Queue<BlockTrust> queue = pendingMap.get(position);
      BlockTrust trust = queue == null ? null : queue.peek();
      if (IntaveControl.DEBUG_INTERACTION_TRUST_CHAIN) {
        System.out.println("collapseState(" + position + ", " + valid + ")");
        System.out.println("  trust = " + trust);
      }
      if (trust == null) {
        return false;
      }
      for (Queue<BlockTrust> value : pendingMap.values()) {
        for (BlockTrust blockTrust : value) {
          if (blockTrust.anchor != null && blockTrust.anchor.equals(trust)) {
            if (!valid) {
              blockTrust.invalidate();
            }
            // we clear that to avoid memory leaks,
            // trust-knot is still invalidated
            blockTrust.clearAnchor();
          }
        }
      }
      if (!valid) {
        // We keep the invalidated block-trust in the chain,
        // until the client has received and acknowledged the
        // block change packet to AIR by the server.
        trust.invalidate();
        return true;
      } else {
        queue.remove();
        return false;
      }
    } finally {
      lock.unlock();
    }
  }

  public void removeCollapsedState(BlockPosition position) {
    lock.lock();
    try {
      Queue<BlockTrust> queue = pendingMap.get(position);
      if (queue == null) {
        return;
      }
      if (!queue.isEmpty()) {
        queue.remove();
      }
      if (queue.isEmpty()) {
        pendingMap.remove(position);
      }
    } finally {
      lock.unlock();
    }
  }

  private long currentTick;

  private long nextTick() {
    return currentTick++;
  }

  private void clearExpired(long now) {
    pendingMap.values().removeIf(queue -> {
      queue.removeIf(trust -> trust.expired(now));
      return queue.isEmpty();
    });
  }

  public static class BlockTrust {
    // trust anchor, null if placement not speculative
    private BlockTrust anchor;
    private final long birth;
    private final long tick;
    private boolean benefitOfDoubt = true;

    public BlockTrust(BlockTrust anchor, long tick) {
      this(anchor, tick, System.currentTimeMillis());
    }

    private BlockTrust(BlockTrust anchor, long tick, long birth) {
      this.anchor = anchor;
      this.tick = tick;
      this.birth = birth;
    }

    public void clearAnchor() {
      if (!anchor.hasBenefitOfDoubt()) {
        benefitOfDoubt = false;
      }
      anchor = null;
    }

    public void invalidate() {
      benefitOfDoubt = false;
    }

    public boolean hasBenefitOfDoubt() {
      return hasBenefitOfDoubt(System.currentTimeMillis());
    }

    private boolean hasBenefitOfDoubt(long now) {
      return benefitOfDoubt && !expired(now) &&
        (anchor == null || anchor.hasBenefitOfDoubt(now));
    }

    public int chainLength() {
      return anchor == null ? 0 : 1 + anchor.chainLength();
    }

    public boolean isSpeculative() {
      return anchor != null;
    }

    public long tick() {
      return tick;
    }

    public boolean expired() {
      return expired(System.currentTimeMillis());
    }

    private boolean expired(long now) {
      return now - birth >= MAXIMUM_CHAIN_AGE;
    }

    @Override
    public String toString() {
      return "BlockTrust{" +
        "trustsIn=" + anchor +
        ", benefitOfDoubt=" + benefitOfDoubt +
        '}';
    }
  }
}

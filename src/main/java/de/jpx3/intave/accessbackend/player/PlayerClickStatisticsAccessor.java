package de.jpx3.intave.accessbackend.player;

import ac.intave.access.player.PlayerClicks;
import de.jpx3.intave.IntaveLogger;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public final class PlayerClickStatisticsAccessor implements PlayerClicks {
  private final List<Consumer<Integer>> subscribers = new CopyOnWriteArrayList<>();
  private final Deque<Long> clicks = new ArrayDeque<>();
  private long lastUpdate = System.currentTimeMillis();

  public synchronized void recordClick(long now) {
    expire(now);
    clicks.addLast(now);
  }

  void tick() {
    if (subscribers.isEmpty()) {
      return;
    }
    long now = System.currentTimeMillis();
    if (now - lastUpdate < 1000) {
      return;
    }
    lastUpdate = now;
    int count = clicksLastSecond();
    for (Consumer<Integer> subscriber : subscribers) {
      try {
        subscriber.accept(count);
      } catch (RuntimeException failure) {
        subscribers.remove(subscriber);
        IntaveLogger.report("Removed a failing click statistics subscriber", failure);
      }
    }
  }

  private void expire(long now) {
    while (!clicks.isEmpty() && clicks.getFirst() <= now - 1000) {
      clicks.removeFirst();
    }
  }

  @Override
  public synchronized int clicksLastSecond() {
    expire(System.currentTimeMillis());
    return clicks.size();
  }

  @Override
  public void subscribeToSecond(Consumer<Integer> callback) {
    subscribers.add(Objects.requireNonNull(callback, "callback"));
  }
}

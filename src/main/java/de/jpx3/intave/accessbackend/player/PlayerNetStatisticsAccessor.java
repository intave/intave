package de.jpx3.intave.accessbackend.player;

import ac.intave.access.player.PlayerConnection;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.injection.PacketCounter;
import de.jpx3.intave.user.User;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

public final class PlayerNetStatisticsAccessor implements PlayerConnection {
  private final User user;
  private volatile Binding binding;
  private final List<BiConsumer<Integer, Integer>> subscribers = new CopyOnWriteArrayList<>();
  private volatile long fromClient;
  private volatile long toClient;

  PlayerNetStatisticsAccessor(User user) {
    this.user = user;
  }

  public void pushPingJitterUpdate(int ping, int jitter) {
    for (BiConsumer<Integer, Integer> subscriber : subscribers) {
      try {
        subscriber.accept(ping, jitter);
      } catch (RuntimeException failure) {
        subscribers.remove(subscriber);
        IntaveLogger.report("Removed a failing connection statistics subscriber", failure);
      }
    }
  }

  public void bind(Binding binding) {
    this.binding = binding;
  }

  // Binding owns the counters on the connection's event loop. Publish totals for other threads.
  void sampleTraffic() {
    Binding binding = this.binding;
    if (binding == null || !binding.eventLoop().inEventLoop()) {
      return;
    }
    long received = 0;
    long sent = 0;
    for (PacketCounter counter : binding.packetCounters()) {
      if (counter.type() instanceof PacketType.Client) {
        received += counter.count();
      } else {
        sent += counter.count();
      }
    }
    fromClient = received;
    toClient = sent;
  }

  @Override
  public int latency() {
    return user.latency();
  }

  @Override
  public int latencyJitter() {
    return user.latencyJitter();
  }

  @Override
  public void subscribe(BiConsumer<Integer, Integer> callback) {
    subscribers.add(Objects.requireNonNull(callback, "callback"));
  }

  @Override
  public long packetSentByClient() {
    return fromClient;
  }

  @Override
  public long packetSentToClient() {
    return toClient;
  }
}

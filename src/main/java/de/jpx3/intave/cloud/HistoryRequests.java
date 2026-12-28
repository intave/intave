package de.jpx3.intave.cloud;

import ac.intave.access.cloud.CloudUnavailableException;
import ac.intave.access.player.UnknownPlayerException;
import de.jpx3.intave.executor.BackgroundExecutors;
import io.netty.channel.EventLoop;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class HistoryRequests<T> {
  private final Map<UUID, Pending<T>> pending = new ConcurrentHashMap<>();

  CompletableFuture<T> start(UUID requestId, UUID playerId, EventLoop loop) {
    Pending<T> request = new Pending<>(playerId);
    // The deadline includes time spent waiting for the cloud to assign a player ID.
    ScheduledFuture<?> timeout = loop.schedule(() ->
      request.result.completeExceptionally(new TimeoutException("Cloud history request timed out")), 10, TimeUnit.SECONDS);
    pending.put(requestId, request);
    request.result.whenComplete((response, failure) -> {
      timeout.cancel(false);
      pending.remove(requestId, request);
    });
    return request.result;
  }

  void complete(UUID requestId, T value) {
    Pending<T> request = requestId == null ? null : pending.get(requestId);
    if (request != null) {
      BackgroundExecutors.execute(() -> request.result.complete(value));
    }
  }

  void logout(UUID playerId) {
    for (Pending<T> request : pending.values()) {
      if (request.playerId.equals(playerId)) {
        request.result.completeExceptionally(new UnknownPlayerException("Player disconnected"));
      }
    }
  }

  void disconnect() {
    for (Pending<T> request : pending.values()) {
      request.result.completeExceptionally(new CloudUnavailableException("Intave Cloud disconnected"));
    }
  }

  private static final class Pending<T> {
    private final UUID playerId;
    private final CompletableFuture<T> result = new CompletableFuture<>();

    private Pending(UUID playerId) {
      this.playerId = playerId;
    }
  }
}

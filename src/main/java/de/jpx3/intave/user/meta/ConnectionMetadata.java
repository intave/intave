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

package de.jpx3.intave.user.meta;

import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.annotate.DispatchTarget;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.executor.RateLimiter;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.math.Occurrences;
import de.jpx3.intave.diagnostic.LatencyStudy;
import de.jpx3.intave.math.random.RandomGenerator;
import de.jpx3.intave.module.feedback.FeedbackQueue;
import de.jpx3.intave.module.feedback.FeedbackRequest;
import de.jpx3.intave.module.feedback.analysis.FeedbackPosition;
import de.jpx3.intave.module.feedback.analysis.FeedbackStream;
import de.jpx3.intave.module.feedback.OutboundPacketBuffer;
import de.jpx3.intave.module.feedback.PendingCountingFeedbackObserver;
import de.jpx3.intave.module.feedback.key.KeyGenerator;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.EntityPistonTracker;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.world.WorldHeight;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

public final class ConnectionMetadata {
  private final Player player;
  // Published by player lifecycle events for same-world lookups on other players' packet threads.
  public volatile UUID playerWorldId;
  private final FeedbackQueue feedbackQueue = new FeedbackQueue();
  private final FeedbackStream feedbackStream;
  // Feedback sends can synchronously invoke teleport and velocity listeners.
  public final ReentrantLock feedbackAndTeleportLock = new ReentrantLock();
  private final Map<Long, Queue<FeedbackRequest<?>>> transactionOptionalAppendMap = Maps.newConcurrentMap();
  private final Map<Integer, Entity> entitiesById = Maps.newConcurrentMap();
  // The connection's event loop queues movement here while Bukkit resolves a missed spawn.
  private final Map<Integer, Queue<Consumer<Entity>>> pendingEntityMoves = new HashMap<>();
  public final EntityPistonTracker entityPistons = new EntityPistonTracker();
  private final Map<Integer, Integer> entityVehicles = Maps.newConcurrentMap();
  private final Map<Integer, Set<Integer>> entityMounts = Maps.newConcurrentMap();
  private float relativeEntityTickSpeed = 1f;
  private boolean entityTicksFrozen;
  private int frozenTicksToRun;
  private static final long LOADED_CLIENT_CHUNK = 0L;
  // Bounds for outgoing chunks. Unknown until the client's dimension type is resolved.
  public volatile @Nullable WorldHeight.Bounds clientWorldHeight;
  private final Map<Long, Long> clientChunkStates = Maps.newConcurrentMap();
  private final AtomicLong clientChunkSequence = new AtomicLong();
  private final ClientScoreboard clientScoreboard = new ClientScoreboard();
  public final Map<UUID, String> playerProfileNames = Collections.synchronizedMap(new HashMap<>());

  private final Set<Integer> entityIds = ConcurrentHashMap.newKeySet();
  private final List<Entity> synchronizedEntities = Lists.newCopyOnWriteArrayList();
  public PendingCountingFeedbackObserver pendingBlockUpdates;
  private List<Entity> tickedEntities = new CopyOnWriteArrayList<>();
  private final Map<Long, Deque<Long>> remainingPingPacketTimestamps = new ConcurrentHashMap<>();
  private final List<Long> latencyDifferenceBalance = Lists.newCopyOnWriteArrayList();

  // not used
  private final Map<Integer, Integer> localEntityIdsToGlobalIds = Maps.newConcurrentMap();
  private final Map<Integer, Integer> globalEntityIdsToLocalIds = Maps.newConcurrentMap();
  private final Set<Integer> globalEntityIdsForRemoval = new HashSet<>();

  public final Queue<Runnable> nextFeedbackSubscribers = new LinkedList<>();

  public boolean debugEntityTracing = false;

  public RateLimiter refreshBlockRatelimit = new RateLimiter(400, 2, TimeUnit.SECONDS);

  public final Random feedbackUserKeyRandom = new Random();
  public long lastFeedbackUserKey = Long.MIN_VALUE;
  public long lastShortFeedbackKey = Long.MIN_VALUE;

  public final Object generatorSwapLock = new Object();
  public int generatorProtocol = -1;
  public List<KeyGenerator> generators = new ArrayList<>();
  public RandomGenerator weightedChoiceGenerator;
  public List<KeyGenerator> bundledGenerators = new ArrayList<>();
  public RandomGenerator bundledWeightedChoiceGenerator;

  public int simulatedBlockAckNum;

  public enum ClientChunkState {
    UNLOADED,
    PENDING,
    LOADED,
  }

  public enum MarlowCrystalStatus {
    UNKNOWN, DETECTED, SUPPORTED, UNSUPPORTED, DISABLED, KICKED
  }

  private int localEntityIdCounter = 1;
  public long lastCCCInfoMessageSent = 0;
  public boolean reportedViaVersionProxy;
  public MarlowCrystalStatus marlowCrystalStatus = MarlowCrystalStatus.UNKNOWN;
  public boolean marlowCrystalOptOutSent;
  public @Nullable ScheduledFuture<?> marlowCrystalTimeout;
  public boolean sendAsyncMessage = false;
  public boolean eligibleForTransactionTimeout = false;

  private final OutboundPacketBuffer outboundPacketBuffer = new OutboundPacketBuffer();
  public long lastBufferEnqueue = 0;
  public long timestampRequiredForAttack = 0;
  public long delayedPackets = 0;
  public long lastDelayRequest = 0;
  public long blinkDeactivated = 0;
  public long lastRespawn = 0;
  public boolean lastBlinkState = false;

  // Client Synchronization
  public int latency;
  public long lastKeepAliveDifference;
  public int latencyJitter;
  public long transactionNumCounter = 0;
  public long lastReceivedTransactionNum = -1;
  public long pendingBundleGroup = -1;
  public boolean bundleCrossedTickEnd;
  public long lastSynchronization = System.nanoTime();
  public long transactionPacketCounter;
  public long transactionPacketCounterReset;
  // Accessed on this player's packet event loop.
  public long simulatedFeedbackLossUntilNanos;

  public long feedbackFaults = 0;

  public int nextWindowOpenSlots = 0;
  public boolean assumeWindowOpen = false;
  public int assumedWindowId = 0;

  // Lag identification
  private long lastMovementTimestamps;
  private final List<Long> movementLagSpikeHistory = new ArrayList<>();

  private static final long DELAY_PURGE_INTERVAL = 1000 * 60;
  public final Occurrences<Integer> attackDelays = new Occurrences<>(DELAY_PURGE_INTERVAL);
  public final Occurrences<Integer> feedbackDelays = new Occurrences<>(DELAY_PURGE_INTERVAL);

  public ConnectionMetadata(Player player) {
    this(player, null);
  }

  ConnectionMetadata(Player player, AttackMetadata attack) {
    this.player = player;
    feedbackStream = new FeedbackStream(feedbackQueue, () -> attack != null && attack.recentlyAttacked(1000));
    feedbackStream.onReply(result -> {
      if (result.position() == FeedbackPosition.PRE_BUNDLE) return;
      long millis = TimeUnit.NANOSECONDS.toMillis(result.rttNanos());
      receivedTransactionAfter(millis);
      LatencyStudy.receivedTransactionAfter(millis);
    });

    this.globalEntityIdsToLocalIds.put(-1, -1);
    this.localEntityIdsToGlobalIds.put(-1, -1);
    this.globalEntityIdsToLocalIds.put(0, 0);
    this.localEntityIdsToGlobalIds.put(0, 0);
    if (player != null) {
      int entityId = player.getEntityId();
      this.globalEntityIdsToLocalIds.put(entityId, entityId);
      this.localEntityIdsToGlobalIds.put(entityId, entityId);
    }
  }

  @DispatchTarget
  public void receiveMovement() {
    long now = System.currentTimeMillis();
    if (this.lastMovementTimestamps != 0) {
      long difference = now - lastMovementTimestamps;
      movementLagSpikeHistory.add(difference);
      if (movementLagSpikeHistory.size() > 3) {
        movementLagSpikeHistory.remove(0);
      }
    }
    this.lastMovementTimestamps = now;
  }

  public long lastMovementPacket() {
    return lastMovementTimestamps;
  }

  public double averageMovementPacketTimestamp() {
    return averageOf(movementLagSpikeHistory);
  }

  private double averageOf(List<? extends Number> data) {
	  return MathHelper.averageOf(data);
  }

  private long transactionSum = 0;
  private long transactionNum = 0;

  private long shortTransactionSum = 0;
  private long shortTransactionNum = 0;
  private long lastShortReset = System.currentTimeMillis();
  private long lastFeedbackDecay = lastShortReset;
  private double feedbackWeight;
  private double feedbackSum;
  private double feedbackSquareSum;

  public void receivedTransactionAfter(long milliseconds) {
    long cappedMillis = Math.min(milliseconds, 1000);
    transactionSum += cappedMillis;
    transactionNum++;
    shortTransactionSum += cappedMillis;
    shortTransactionNum++;
    if (transactionNum > 4096) {
      transactionSum /= 2;
      transactionNum /= 2;
    }
    long now = System.currentTimeMillis();
    if (now - lastShortReset > 4000) {
      shortTransactionSum /= 2;
      shortTransactionNum /= 2;
      lastShortReset = now;
    }
    recordFeedbackDelay(milliseconds, now);
    if (IntaveControl.LATENCY_PING_AS_XP_LEVEL && transactionNum % 10 == 0) {
      UserRepository.userOf(player).sendExperienceLevel((int) ((int) transactionPingAverage() * 1000 + shortTransactionPingAverage()));
    }
  }

  private void recordFeedbackDelay(long milliseconds, long now) {
    // Keep the 40-tick cap and decay of the diagnostic histogram, but measure jitter
    // before grouping replies into 50 ms buckets. A 49/51 ms pair is only 1 ms of jitter.
    long delay = Math.min(2000L, milliseconds);
    feedbackDelays.occurred((int) (delay / 50));
    if (now - lastFeedbackDecay > DELAY_PURGE_INTERVAL) {
      feedbackWeight *= 0.6;
      feedbackSum *= 0.6;
      feedbackSquareSum *= 0.6;
      lastFeedbackDecay = now;
    }
    feedbackWeight++;
    feedbackSum += delay;
    feedbackSquareSum += delay * delay;
  }

  public double feedbackDelayDeviationMillis() {
    if (feedbackWeight == 0) return 0;
    double mean = feedbackSum / feedbackWeight;
    return Math.sqrt(Math.max(0, feedbackSquareSum / feedbackWeight - mean * mean));
  }

  public long transactionPingAverage() {
    return transactionNum == 0 ? 0 : transactionSum / transactionNum;
  }

  public long shortTransactionPingAverage() {
    return shortTransactionNum == 0 ? 0 : shortTransactionSum / shortTransactionNum;
  }

  public FeedbackStream feedback() {
    return feedbackStream;
  }

  public FeedbackQueue feedbackQueue() {
    return feedbackQueue;
  }

  public ClientScoreboard clientScoreboard() {
    return clientScoreboard;
  }

  public Map<Long, Queue<FeedbackRequest<?>>> transactionAppendMap() {
    return transactionOptionalAppendMap;
  }

  /**
   * Marks a chunk packet as sent and returns the action that confirms the chunk after feedback.
   * Replaced, unloaded, and world-invalidated loads cannot be confirmed by an older callback.
   */
  public Runnable pendingClientChunkLoad(int chunkX, int chunkZ) {
    long chunkKey = clientChunkKey(chunkX, chunkZ);
    long sequence;
    do {
      sequence = clientChunkSequence.incrementAndGet();
    } while (sequence == LOADED_CLIENT_CHUNK);
    clientChunkStates.put(chunkKey, sequence);
    long expectedSequence = sequence;
    return () -> clientChunkStates.replace(chunkKey, expectedSequence, LOADED_CLIENT_CHUNK);
  }

  public void unloadClientChunk(int chunkX, int chunkZ) {
    clientChunkStates.remove(clientChunkKey(chunkX, chunkZ));
  }

  public void clearClientChunks() {
    clientChunkStates.clear();
  }

  public boolean hasClientChunk(int chunkX, int chunkZ) {
    return clientChunkStates.getOrDefault(clientChunkKey(chunkX, chunkZ), -1L) == LOADED_CLIENT_CHUNK;
  }

  public ClientChunkState clientChunkState(int chunkX, int chunkZ) {
    Long state = clientChunkStates.get(clientChunkKey(chunkX, chunkZ));
    if (state == null) {
      return ClientChunkState.UNLOADED;
    }
    return state == LOADED_CLIENT_CHUNK ? ClientChunkState.LOADED : ClientChunkState.PENDING;
  }

  /**
   * Returns a snapshot of feedback-confirmed chunks using Minecraft's packed chunk coordinate format.
   */
  public Set<Long> clientChunks() {
    Set<Long> chunks = new HashSet<>();
    clientChunkStates.forEach((chunk, state) -> {
      if (state == LOADED_CLIENT_CHUNK) {
        chunks.add(chunk);
      }
    });
    return chunks;
  }

  public static long clientChunkKey(int chunkX, int chunkZ) {
    return (chunkX & 0xFFFFFFFFL) | ((long) chunkZ << 32);
  }

  public static int clientChunkX(long chunkKey) {
    return (int) chunkKey;
  }

  public static int clientChunkZ(long chunkKey) {
    return (int) (chunkKey >> 32);
  }

  public Integer globalEntityIdFromLocal(Integer localEntityId) {
    return localEntityIdsToGlobalIds.getOrDefault(localEntityId, -1);
  }

  public Integer localEntityIdFromGlobal(Integer globalEntityId) {
    return globalEntityIdsToLocalIds.getOrDefault(globalEntityId, -1);
  }

  public Map<Integer, Integer> globalEntityIdsToLocalIds() {
    return new HashMap<>(globalEntityIdsToLocalIds);
  }

  public void insertIdTranslations(Map<Integer, Integer> globalToLocal) {
    int highestLocalId = 0;
    for (Map.Entry<Integer, Integer> entry : globalToLocal.entrySet()) {
      globalEntityIdsToLocalIds.put(entry.getKey(), entry.getValue());
      localEntityIdsToGlobalIds.put(entry.getValue(), entry.getKey());
      if (entry.getValue() > highestLocalId) {
        highestLocalId = entry.getValue();
      }
    }
    localEntityIdCounter = highestLocalId + 1;
  }

  public synchronized Integer newLocalIdFor(int globalEntityId) {
    int localEntityId = localEntityIdCounter++;
    int attempt = 0;
    while (localEntityIdsToGlobalIds.containsKey(localEntityId)) {
      localEntityId = localEntityIdCounter += 7;
      if (attempt++ > 50) {
        localEntityId = localEntityIdCounter += 100;
      }
    }
    globalEntityIdsForRemoval.remove(globalEntityId);
    localEntityIdsToGlobalIds.put(localEntityId, globalEntityId);
    globalEntityIdsToLocalIds.put(globalEntityId, localEntityId);
    return localEntityId;
  }

  public synchronized void markIdAsDeprecated(int globalEntityId) {
    globalEntityIdsForRemoval.add(globalEntityId);
  }

  public synchronized void removeId(int globalEntityId) {
    if (globalEntityId == -1 || globalEntityId == 0 || player == null || globalEntityId == player.getEntityId()) {
      return;
    }
    if (!globalEntityIdsForRemoval.remove(globalEntityId)) {
      return;
    }
    Integer localEntityId = globalEntityIdsToLocalIds.remove(globalEntityId);
    if (localEntityId != null) {
      localEntityIdsToGlobalIds.remove(localEntityId);
//      localEntityIdCounter = Math.min(localEntityIdCounter, localEntityId);
    }
  }

  public void noteMount(int entityId, int vehicleId) {
    Integer previousVehicle = entityVehicles.get(entityId);
    if (previousVehicle != null && previousVehicle != vehicleId) {
      noteDismount(entityId);
    }
    entityVehicles.put(entityId, vehicleId);
    // MOUNT lists every seat in order, even when the same riders swap seats.
    Set<Integer> passengers = entityMounts.computeIfAbsent(vehicleId, k -> new LinkedHashSet<>());
    passengers.remove(entityId);
    passengers.add(entityId);
  }

  public boolean isSecondaryPassenger(int vehicleId, int entityId) {
    Set<Integer> passengers = entityMounts.get(vehicleId);
    return passengers != null && passengers.size() > 1 && passengers.contains(entityId)
      && passengers.iterator().next() != entityId;
  }

  public void noteDismount(int entityId) {
    Integer vehicleId = entityVehicles.remove(entityId);
    if (vehicleId != null) {
      Set<Integer> mounts = entityMounts.get(vehicleId);
      if (mounts != null) {
        mounts.remove(entityId);
        if (mounts.isEmpty()) {
          entityMounts.remove(vehicleId);
        }
      }
    }
  }

  public Integer vehicleOf(int entityId) {
    return entityVehicles.get(entityId);
  }

  public List<Integer> sittingOn(int entityId) {
    return entityMounts.get(entityId) == null ? Collections.emptyList() : new ArrayList<>(entityMounts.get(entityId));
  }

  public void setEntityTickingState(float rate, boolean frozen) {
    relativeEntityTickSpeed = rate > 20f ? rate / 20f : 1f;
    entityTicksFrozen = frozen;
  }

  public void setFrozenTicksToRun(int ticks) {
    frozenTicksToRun = ticks;
  }

  public float relativeEntityTickSpeed() {
    return relativeEntityTickSpeed;
  }

  public Collection<Entity> entitiesForClientTick() {
    if (frozenTicksToRun > 0) {
      frozenTicksToRun--;
      return entitiesById.values();
    }
    if (!entityTicksFrozen) return entitiesById.values();

    // Frozen worlds still tick players, their root vehicles and the passengers of those vehicles.
    Deque<Integer> pending = new ArrayDeque<>();
    pending.add(player.getEntityId());
    for (Entity entity : entitiesById.values()) {
      if (entity.isPlayer) pending.add(entity.entityId());
    }
    Set<Integer> visited = new HashSet<>();
    List<Entity> ticking = new ArrayList<>();
    while (!pending.isEmpty()) {
      int id = pending.remove();
      if (!visited.add(id)) continue;
      Entity entity = entityBy(id);
      if (entity != null) ticking.add(entity);
      Integer vehicle = vehicleOf(id);
      if (vehicle != null) pending.add(vehicle);
      pending.addAll(entityMounts.getOrDefault(id, Collections.emptySet()));
    }
    return ticking;
  }

  @Deprecated
  public Collection<Entity> entities() {
    return entitiesById.values();
  }

  @Nullable
  public Entity entityBy(int identifier) {
    return entitiesById.get(identifier);
  }

  @Nullable
  public Entity entityBy(Integer identifier) {
    return entitiesById.get(identifier);
  }

  public Map<Integer, Queue<Consumer<Entity>>> pendingEntityMoves() {
    return pendingEntityMoves;
  }

  public void enterEntity(Entity entity) {
    pendingEntityMoves.remove(entity.entityId());
    entitiesById.put(entity.entityId(), entity);
    entityIds.add(entity.entityId());
//    entities.add(entity);
//    tickedEntities.add(entity);
  }

  public Entity markForDeletion(int entityId) {
    return markForDeletion(entityId, (Entity.Destroyed) Entity.destroyedEntity());
  }

  public Entity markForDeletion(int entityId, Entity.Destroyed marker) {
    pendingEntityMoves.remove(entityId);
    Entity old = entitiesById.put(entityId, marker);
    entityIds.remove(entityId);
    return old;
  }

  public void removeEntityIfMarked(int entityId) {
    entitiesById.remove(entityId, Entity.destroyedEntity());
  }

  public void removeEntitiesIfMarked(int[] entityIds) {
    for (int entityId : entityIds) {
      removeEntityIfMarked(entityId);
    }
  }

  public void removeEntitiesIfMarked(int[] entityIds, Entity.Destroyed marker) {
    for (int entityId : entityIds) {
      entitiesById.remove(entityId, marker);
    }
  }

  public void queueToNextTransaction(Runnable runnable) {
    nextFeedbackSubscribers.add(runnable);
  }

  public List<Entity> tracedEntities() {
    return synchronizedEntities;
  }

  public List<Entity> tickedEntities() {
    return tickedEntities;
  }

  public void setTickedEntities(List<Entity> ticked) {
    this.tickedEntities = ticked;
  }

  public void addPendingKeepAlive(long identifier, long sentAt) {
    remainingPingPacketTimestamps.compute(identifier, (key, timestamps) -> {
      Deque<Long> pending = timestamps;
      if (pending == null) {
        pending = new ConcurrentLinkedDeque<>();
      }
      pending.addLast(sentAt);
      return pending;
    });
  }

  public @Nullable Long pollPendingKeepAlive(long identifier) {
    Long[] result = new Long[1];
    remainingPingPacketTimestamps.computeIfPresent(identifier, (key, timestamps) -> {
      result[0] = timestamps.pollFirst();
      return timestamps.isEmpty() ? null : timestamps;
    });
    return result[0];
  }

  public void discardPendingKeepAlivesBefore(long cutoff) {
    for (Long identifier : remainingPingPacketTimestamps.keySet()) {
      remainingPingPacketTimestamps.computeIfPresent(identifier, (key, timestamps) -> {
        Long first;
        while ((first = timestamps.peekFirst()) != null && first < cutoff) {
          timestamps.pollFirst();
        }
        return timestamps.isEmpty() ? null : timestamps;
      });
    }
  }

  public Set<Long> pendingKeepAliveIdentifiers() {
    return new HashSet<>(remainingPingPacketTimestamps.keySet());
  }

  public List<Long> latencyDifferenceBalance() {
    return latencyDifferenceBalance;
  }

  public OutboundPacketBuffer outboundPacketBuffer() {
    return outboundPacketBuffer;
  }

  public Set<Integer> entityIds() {
    return entityIds;
  }
}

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
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.math.random.RandomGenerator;
import de.jpx3.intave.math.random.RandomGenerators;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.feedback.analysis.FeedbackPosition;
import de.jpx3.intave.module.feedback.analysis.FeedbackSource;
import de.jpx3.intave.module.feedback.key.*;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.CookieRequestPacket;
import de.jpx3.intave.packet.contract.immutable.PingPacket;
import de.jpx3.intave.packet.contract.immutable.ResourcePackPushPacket;
import de.jpx3.intave.packet.contract.immutable.TransactionOutPacket;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.injection.PacketCounter;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import org.bukkit.entity.Player;

import java.security.SecureRandom;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static de.jpx3.intave.module.feedback.FeedbackOptions.*;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.ListenerPriority.FIRST;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.PacketSender.sendSilently;
import static de.jpx3.intave.packet.contract.PacketType.Server.BUNDLE_DELIMITER;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_VELOCITY;
import static de.jpx3.intave.packet.contract.PacketType.Server.LOGIN;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_19_4;

public final class FeedbackSender extends Module {
  public static final short MIN_USER_KEY = Short.MIN_VALUE + 2000;
  public static final short MAX_USER_KEY = Short.MAX_VALUE - 2000;
  public static final int PING_MASK = randomPingMask();

  private static int randomPingMask() {
    SecureRandom random = new SecureRandom();
    int upper;
    do {
      upper = 1 + random.nextInt(0x7ffe);
    } while (upper == 0x4000);
    return upper << 16;
  }
  private static final long OPTIONAL_PENDING_LIMIT = 20;
  private static final long OPTIONAL_SENT_LIMIT = 150;

  private boolean dumpFeedback;

  @Override
  public void enable() {
    dumpFeedback = plugin.settings().getBoolean("logging.feedback-dump", false);
  }

  public void synchronize(User user, PacketSendEvent event, EmptyFeedbackCallback callback) {
    synchronize(user, event, callback, null, 0);
  }

  public void synchronizeBefore(User user, PacketSendEvent event, EmptyFeedbackCallback callback) {
    synchronizePacket(user, event, FeedbackPosition.BEFORE, callback, null, null, 0, null);
  }

  public void synchronize(User user, EmptyFeedbackCallback callback) {
    synchronize(user, callback, 0);
  }

  public void synchronize(User user, EmptyFeedbackCallback callback, int options) {
    synchronize(user, null, callback, options);
  }

  public void synchronize(
    User user, PacketSendEvent event, EmptyFeedbackCallback callback,
    @Nullable FeedbackObserver observer, int options
  ) {
    synchronizePacket(user, event, FeedbackPosition.AFTER, null, callback, observer, options, null);
  }

  public void doubleSynchronize(
    User user, PacketSendEvent event,
    EmptyFeedbackCallback before, EmptyFeedbackCallback after
  ) {
    doubleSynchronize(user, event, before, after, 0);
  }

  public void doubleSynchronize(
    User user, PacketSendEvent event,
    EmptyFeedbackCallback before, EmptyFeedbackCallback after, int options
  ) {
    doubleSynchronize(user, event, before, after, null, options);
  }

  public void doubleSynchronize(
    User user, PacketSendEvent event, EmptyFeedbackCallback before, EmptyFeedbackCallback after,
    @Nullable FeedbackObserver observer, int options
  ) {
    synchronizePacket(user, event, FeedbackPosition.BEFORE, before, after, observer, options, null);
  }

  public void doubleSynchronize(
    User user, PacketSendEvent event, Motion motion, EmptyFeedbackCallback before, EmptyFeedbackCallback after
  ) {
    synchronizePacket(user, event, FeedbackPosition.BEFORE, before, after, null, 0, motion);
  }

  private void synchronizePacket(
    User user, PacketSendEvent event, FeedbackPosition first,
    @Nullable EmptyFeedbackCallback before, @Nullable EmptyFeedbackCallback after,
    @Nullable FeedbackObserver observer, int options, @Nullable Motion motion
  ) {
    ReentrantLock lock = userLock(user);
    lock.lock();
    try {
      // Proxies can start forwarding at Join Game and discard a preceding bundle delimiter.
      if (event.packetType() != LOGIN) {
        event.requireInBundle();
        options |= IN_BUNDLE;
      }
      FeedbackSource source = source(user, event.packet(), motion);
      String debugSource = captureDebugSource();
      if (matches(COMPARE_BUNDLE, options)) {
        if (first == FeedbackPosition.BEFORE && canProbeBundle(user, event)) {
          // addSendBefore is inside the bundle. This write runs immediately, before the plan is framed.
          sendSilently(user, () -> queueRequest(user, null, null, null, COMPARE_BUNDLE, debugSource,
            FeedbackPosition.PRE_BUNDLE, source));
        } else {
          options &= ~COMPARE_BUNDLE;
        }
      }
      if (first == FeedbackPosition.BEFORE) {
        event.addSendBefore(queueRequest(user, null, before, observer, options, debugSource,
          FeedbackPosition.BEFORE, source));
      }
      if (after != null) {
        event.addSendAfter(queueRequest(user, null, after, observer, options, debugSource,
          FeedbackPosition.AFTER, source));
      }
    } finally {
      lock.unlock();
    }
  }

  private boolean canProbeBundle(User user, PacketSendEvent event) {
    if (event.packetType() != ENTITY_VELOCITY || event.isCancelled() || event.otherPacketsToSend()
      || user.protocolVersion() < VER_1_19_4 || simulateLoss(user, user.meta().connection())) return false;
    Binding binding;
    try {
      binding = user.binding();
    } catch (IllegalStateException | UnsupportedOperationException unavailable) {
      return false;
    }
    if (!binding.isActivePlayConnection() || !binding.eventLoop().inEventLoop()) return false;
    // An odd delimiter count means the server already opened the bundle containing this velocity.
    for (PacketCounter counter : binding.packetCounters()) {
      if (counter.type() == BUNDLE_DELIMITER) return (counter.count() & 1L) == 0;
    }
    return true;
  }

  private FeedbackSource source(User user, Packet packet, @Nullable Motion motion) {
    return new FeedbackSource(user.meta().connection().transactionNumCounter, packet, user.meta().movement().onGround(), motion);
  }

  private <T> Packet queueRequest(
    User user, T target, FeedbackCallback<T> callback, @Nullable FeedbackObserver observer, int options,
    @Nullable String debugSource, FeedbackPosition position, @Nullable FeedbackSource source
  ) {
    ConnectionMetadata connection = user.meta().connection();
    int protocol = user.protocolVersion();

    // Keep the outside and both inside measurements on the same client handler.
    KeyGenerator generator = matches(COMPARE_BUNDLE, options) ? KeyGenerators.PING
      : selectGenerator(connection, protocol, matches(IN_BUNDLE, options));

    long key = generator.next(user, connection.lastFeedbackUserKey);
    Packet packet = generator.packetFor(user, key);
    if (target == null) {
      //noinspection unchecked
      target = (T) FALLBACK_OBJECT;
    }
    FeedbackRequest<T> request = new FeedbackRequest<>(
      callback, observer, target, generator, packet, key,
      connection.transactionNumCounter++, options, position, source
    );
    request.setDebugSource(debugSource);
    enqueue(user, request);
    return packet;
  }

  private KeyGenerator selectGenerator(ConnectionMetadata connection, int protocol, boolean inBundle) {
    synchronized (connection.generatorSwapLock) {
      if (connection.generatorProtocol != protocol) {
        connection.generators.clear();
        connection.weightedChoiceGenerator = null;
        connection.bundledGenerators.clear();
        connection.bundledWeightedChoiceGenerator = null;
        connection.generatorProtocol = protocol;
      }
      List<KeyGenerator> pool = inBundle ? connection.bundledGenerators : connection.generators;
      RandomGenerator choice = inBundle ? connection.bundledWeightedChoiceGenerator : connection.weightedChoiceGenerator;
      if (pool.isEmpty() || choice == null) {
        List<KeyGenerator> matching = KeyGenerators.activeGenerators(protocol, inBundle);
        if (matching.isEmpty()) {
          throw new IllegalArgumentException("Unsupported feedback protocol " + protocol);
        }
        pool.clear();
        pool.addAll(matching);
        choice = RandomGenerators.weightedChoice(
          IntStream.range(0, matching.size()).mapToDouble(value -> value).toArray(),
          IntStream.range(0, matching.size()).mapToDouble(value -> matching.get(value).weight()).toArray()
        );
        if (inBundle) {
          connection.bundledWeightedChoiceGenerator = choice;
        } else {
          connection.weightedChoiceGenerator = choice;
        }
      }
      int index = (int) choice.next(connection.feedbackUserKeyRandom);
      return pool.get(index);
    }
  }

  private void enqueue(User user, FeedbackRequest<?> request) {
    ConnectionMetadata connection = user.meta().connection();
    countTransactionPacket(user);
    connection.lastFeedbackUserKey = request.userKey();
    if (request.event().position() == FeedbackPosition.PRE_BUNDLE) {
      // Appended work still belongs to the original BEFORE request.
      Queue<FeedbackRequest<?>> appended = connection.transactionAppendMap().remove(request.num());
      if (appended != null) connection.transactionAppendMap().put(request.num() + 1, appended);
    }
    connection.feedbackQueue().add(request);
    if (dumpFeedback) {
      Thread.dumpStack();
    }
    connection.feedback().queued(request.event());
    request.sent();
    if (IntaveControl.DEBUG_FEEDBACK_PACKETS) {
      System.out.println("Sent " + request.userKey() + "/" + request.num() + " to " + user.name() + " on " + Thread.currentThread().getName() + " " + request.debugContext());
    }
  }

  public void synchronize(Player player, Consumer<Void> callback) {
    synchronize(player, callback, (player1, target) -> target.accept(null));
  }

  public void synchronize(Player player, FeedbackCallback<Object> callback) {
    synchronize(player, null, callback, 0);
  }

  public void synchronize(Player player, FeedbackCallback<Object> callback, int options) {
    synchronize(player, null, callback, options);
  }

  public <T> void synchronize(Player player, T target, FeedbackCallback<T> callback) {
    synchronize(player, target, callback, 0);
  }

  public <T> void synchronize(Player player, T target, FeedbackCallback<T> callback, int options) {
    synchronize(UserRepository.userOf(player), target, callback, options);
  }

  private <T> void synchronize(User user, T target, FeedbackCallback<T> callback, int options) {
    if (!user.hasPlayer()) {
      return;
    }
    String debugSource = captureDebugSource();
    Binding binding = user.binding();
    try {
      binding.executeOnEventLoop(() -> {
        if (!binding.isActivePlayConnection()) {
          return;
        }
        ReentrantLock lock = userLock(user);
        lock.lock();
        try {
          ConnectionMetadata connection = user.meta().connection();
          boolean overflow = connection.feedbackQueue().size() > OPTIONAL_PENDING_LIMIT
            || connection.transactionPacketCounter > OPTIONAL_SENT_LIMIT;
          if (matches(APPEND, options) || matches(APPEND_ON_OVERFLOW, options) && overflow) {
            appendRequest(user, target, callback, options);
          } else if (simulateLoss(user, connection)) {
            // Count the request normally so the missing acknowledgement exercises timeout handling.
            queueRequest(user, target, callback, null, options, debugSource,
              FeedbackPosition.STANDALONE, null);
          } else {
            sendSilently(user, () -> queueRequest(user, target, callback, null, options, debugSource,
              FeedbackPosition.STANDALONE, null));
          }
        } finally {
          lock.unlock();
        }
      });
    } catch (RejectedExecutionException closed) {
      if (binding.isActivePlayConnection()) throw closed;
    }
  }

  private @Nullable String captureDebugSource() {
    if (!IntaveControl.DEBUG_FEEDBACK_PACKETS) {
      return null;
    }
    // Capture before handing off to Netty, and skip the public feedback convenience methods.
    for (StackTraceElement frame : new Throwable().getStackTrace()) {
      String className = frame.getClassName();
      if (className.equals(FeedbackSender.class.getName())) {
        continue;
      }
      if ((className.equals("de.jpx3.intave.user.PlayerUser") || className.equals(User.class.getName()))
        && frame.getMethodName().endsWith("Feedback")) {
        continue;
      }
      return frame.toString();
    }
    return null;
  }

  private static final Object FALLBACK_OBJECT = new Object();

  private <T> void appendRequest(
    User user, T obj, FeedbackCallback<T> callback, int options
  ) {
    ConnectionMetadata synchronizeData = user.meta().connection();
    Queue<FeedbackRequest<?>> queue = synchronizeData
      .transactionAppendMap()
      .computeIfAbsent(synchronizeData.transactionNumCounter, aLong -> new LinkedBlockingDeque<>());
    if (obj == null) {
      //noinspection unchecked
      obj = (T) FALLBACK_OBJECT;
    }
    queue.add(new FeedbackRequest<>(callback, null, obj, null, null, -1, -1, options));
  }

  private void countTransactionPacket(User user) {
    ConnectionMetadata connectionData = user.meta().connection();
    connectionData.transactionPacketCounter++;

    if (System.currentTimeMillis() - connectionData.transactionPacketCounterReset > 3000) {
      connectionData.transactionPacketCounter = 0;
      connectionData.transactionPacketCounterReset = System.currentTimeMillis();
    }
  }

  private static ReentrantLock userLock(User user) {
    return user.meta().connection().feedbackAndTeleportLock;
  }

  @OnSend(stage = AFTER, state = PLAY)
  public void trackPing(User user, PingPacket packet) {
    trackExternal(user, KeyGenerators.PING, packet);
  }

  @OnSend(stage = AFTER, state = PLAY)
  public void trackTransaction(User user, TransactionOutPacket packet) {
    trackExternal(user, KeyGenerators.TRANSACTION, packet);
  }

  @OnSend(stage = AFTER, state = PLAY)
  public void trackCookie(User user, CookieRequestPacket packet) {
    trackExternal(user, KeyGenerators.COOKIE, packet);
  }

  @OnSend(stage = AFTER, state = PLAY)
  public void trackResourcePack(User user, ResourcePackPushPacket packet) {
    trackExternal(user, KeyGenerators.RESOURCE_PACK, packet);
  }

  private void trackExternal(User user, KeyGenerator generator, Packet packet) {
    Long key = generator.keyFromPacket(packet);
    if (key == null || !generator.supportedOn(user.protocolVersion())) {
      return;
    }
    ConnectionMetadata connection = user.meta().connection();
    ReentrantLock lock = userLock(user);
    lock.lock();
    try {
      if (connection.feedbackQueue().peek(generator, key, packet) != null) {
        return;
      }
      FeedbackSource source = source(user, packet, null);
      enqueue(user, new FeedbackRequest<>(null, null, null, generator, null, key, connection.transactionNumCounter++,
        0, FeedbackPosition.EXTERNAL, source));
    } finally {
      lock.unlock();
    }
  }

  // DEBUGGING ONLY //

  public void simulateNoFeedback(User user) {
    Binding binding = user.binding();
    binding.executeOnEventLoop(() -> {
      if (binding.isActivePlayConnection()) {
        user.meta().connection().simulatedFeedbackLossUntilNanos = System.nanoTime() + TimeUnit.MINUTES.toNanos(1);
        user.sendTranslatedMessage("feedback.off");
      }
    });
  }

  @OnSend(priority = FIRST)
  public void onPing(User user, PingPacket packet, Cancellable cancellation) {
    cancelSimulatedFeedback(user, KeyGenerators.PING, packet, cancellation);
  }

  @OnSend(priority = FIRST)
  public void onTransaction(User user, TransactionOutPacket packet, Cancellable cancellation) {
    cancelSimulatedFeedback(user, KeyGenerators.TRANSACTION, packet, cancellation);
  }

  @OnSend(priority = FIRST)
  public void onCookie(User user, CookieRequestPacket packet, Cancellable cancellation) {
    cancelSimulatedFeedback(user, KeyGenerators.COOKIE, packet, cancellation);
  }

  @OnSend(priority = FIRST)
  public void onResourcePack(User user, ResourcePackPushPacket packet, Cancellable cancellation) {
    cancelSimulatedFeedback(user, KeyGenerators.RESOURCE_PACK, packet, cancellation);
  }

  private void cancelSimulatedFeedback(User user, KeyGenerator generator, Packet packet, Cancellable cancellation) {
    ConnectionMetadata connection = user.meta().connection();
    if (connection.simulatedFeedbackLossUntilNanos == 0 || !user.binding().isActivePlayConnection()) return;
    Long key = generator.keyFromPacket(packet);
    if (key == null || connection.feedbackQueue().peek(generator, key, packet) == null) return;
    if (simulateLoss(user, connection)) cancellation.setCancelled(true);
  }

  private boolean simulateLoss(User user, ConnectionMetadata connection) {
    long deadline = connection.simulatedFeedbackLossUntilNanos;
    if (deadline == 0) return false;
    if (System.nanoTime() - deadline < 0) return true;
    connection.simulatedFeedbackLossUntilNanos = 0;
    user.sendTranslatedMessage("feedback.on");
    return false;
  }

  // DEBUGGING ONLY //

}

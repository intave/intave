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
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.PingPacket;
import de.jpx3.intave.packet.contract.immutable.TransactionPacket;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.connection.PingWirePacket;
import de.jpx3.intave.packet.wire.window.TransactionWirePacket;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;

import java.util.Arrays;
import java.util.List;
import java.util.Queue;
import java.util.Random;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

import static de.jpx3.intave.module.feedback.FeedbackOptions.*;
import static de.jpx3.intave.packet.ListenerPriority.FIRST;
import static de.jpx3.intave.packet.PacketSender.sendSilently;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_17;

public final class FeedbackSender extends Module {
  public static final short MIN_USER_KEY = Short.MIN_VALUE + 2000;
  public static final short MAX_USER_KEY = Short.MAX_VALUE - 2000;
  public static final int PING_MASK = 0xf5550000;
  private static final long OPTIONAL_PENDING_LIMIT = 20;
  private static final long OPTIONAL_SENT_LIMIT = 150;

  private static final long bootTime = System.currentTimeMillis();
  private @Nullable IdGeneratorMode obfuscatedTransactionIds;
  private boolean dumpFeedback;

  @Override
  public void enable() {
    dumpFeedback = plugin.settings().getBoolean("logging.feedback-dump", false);
    boolean disabledTransactionObfuscation = plugin.settings().getBoolean("compatibility.no-transaction-obfuscation", false);
    obfuscatedTransactionIds = disabledTransactionObfuscation || shouldRefrainFromObfuscation()
      ? null : IdGeneratorMode.modeOfTheDay();
  }

  private final List<String> compatibilityModePlugins = Arrays.asList("Vulcan", "Grim", "Verus", "Karhu", "Polar");

  private boolean shouldRefrainFromObfuscation() {
    return compatibilityModePlugins.stream().anyMatch(pluginName -> Bukkit.getPluginManager().isPluginEnabled(pluginName));
  }

  public void simulateNoFeedback(User user) {
    Binding binding = user.binding();
    binding.executeOnEventLoop(() -> {
      if (binding.isActivePlayConnection()) {
        user.meta().connection().simulatedFeedbackLossUntilNanos = System.nanoTime() + TimeUnit.MINUTES.toNanos(1);
        user.sendMessage(ChatColor.RED + "You will need to wait one minute to get feedback again.");
      }
    });
  }

  @OnSend(priority = FIRST)
  public void onPing(User user, PingPacket packet, Cancellable cancellation) {
    cancelSimulatedFeedback(user, cancellation);
  }

  @OnSend(priority = FIRST)
  public void onTransaction(User user, TransactionPacket packet, Cancellable cancellation) {
    cancelSimulatedFeedback(user, cancellation);
  }

  private void cancelSimulatedFeedback(User user, Cancellable cancellation) {
    ConnectionMetadata connection = user.meta().connection();
    long deadline = connection.simulatedFeedbackLossUntilNanos;
    if (deadline == 0 || !user.binding().isActivePlayConnection()) return;
    if (System.nanoTime() - deadline < 0) {
      cancellation.setCancelled(true);
    } else {
      connection.simulatedFeedbackLossUntilNanos = 0;
      user.sendMessage(IntavePlugin.prefix() + ChatColor.GREEN + "You can now get feedback again.");
    }
  }

  public void synchronize(User user, PacketSendEvent event, EmptyFeedbackCallback callback) {
    synchronize(user, event, callback, null, 0);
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
    ReentrantLock lock = userLock(user);
    lock.lock();
    try {
      event.addSendAfter(createRequestWithPacket(user, callback, observer, options));
      // Proxies can start forwarding at Join Game and discard a preceding bundle delimiter.
      if (event.packetType() != PacketType.Server.LOGIN) {
        event.requireInBundle();
      }
    } finally {
      lock.unlock();
    }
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
    ReentrantLock lock = userLock(user);
    lock.lock();
    try {
      event.addSendBefore(createRequestWithPacket(user, before, observer, options));
      event.addSendAfter(createRequestWithPacket(user, after, observer, options));
      event.requireInBundle();
    } finally {
      lock.unlock();
    }
  }

  private Packet createRequestWithPacket(
    User user, EmptyFeedbackCallback callback, @Nullable FeedbackObserver observer, int options
  ) {
    return createRequestWithPacket(user, null, callback, observer, options, captureDebugSource());
  }

  private <T> Packet createRequestWithPacket(
    User user, T target, FeedbackCallback<T> callback, @Nullable FeedbackObserver observer, int options,
    @Nullable String debugSource
  ) {
    countTransactionPacket(user);
    FeedbackRequest<T> request = createRequest(user, target, callback, observer, options);
    request.setDebugSource(debugSource);
    if (dumpFeedback) {
      Thread.dumpStack();
    }
    Modules.feedbackAnalysis().sentTransaction(user, request);
    request.sent();
    if (IntaveControl.DEBUG_FEEDBACK_PACKETS) {
//      System.out.println("Received " + transactionIdentifier + "/" +transactionResponse.num() + " from " + player.getName());
      System.out.println("Sent " + request.userKey() + "/"+request.num() + " to " + user.name() + " on " + Thread.currentThread().getName() + " " + request.debugContext());
    }
    if (usesPing(user.protocolVersion())) {
      return new PingWirePacket(request.pingId());
    }
    return new TransactionWirePacket(
      0, request.userKey(), false
    );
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
          } else if (connection.simulatedFeedbackLossUntilNanos != 0) {
            // Count the request normally so the missing acknowledgement exercises timeout handling.
            PacketSender.send(user, createRequestWithPacket(user, target, callback, null, options, debugSource));
          } else {
            sendSilently(user, () -> createRequestWithPacket(user, target, callback, null, options, debugSource));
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
    queue.add(new FeedbackRequest<>(callback, null, obj, (short) -1, -1, options));
  }

  private <T> FeedbackRequest<T> createRequest(
    User user, T obj, FeedbackCallback<T> callback, FeedbackObserver tracker, int options
  ) {
    ConnectionMetadata connection = user.meta().connection();
    if (obj == null) {
      //noinspection unchecked
      obj = (T) FALLBACK_OBJECT;
    }
    short userKey = findUserKey(user);
    long transactionNumCounter = connection.transactionNumCounter++;
    FeedbackRequest<T> feedbackEntry = new FeedbackRequest<T>(callback, tracker, obj, userKey, transactionNumCounter, options);
    connection.feedbackQueue().add(feedbackEntry);
    return feedbackEntry;
  }

  private static boolean usesPing(int clientProtocol) {
    return clientProtocol >= VER_1_17;
  }

  static IdGeneratorMode idGeneratorFor(int clientProtocol, @Nullable IdGeneratorMode obfuscatedTransactionIds) {
    if (obfuscatedTransactionIds == null) return IdGeneratorMode.highestCompatibility();
    return usesPing(clientProtocol) ? IdGeneratorMode.FULL_RANDOM : obfuscatedTransactionIds;
  }

  private short findUserKey(User user) {
    ConnectionMetadata connection = user.meta().connection();
    FeedbackQueue feedbackQueue = connection.feedbackQueue();
    Random selectedRandom = connection.feedbackUserKeyRandom;

    int pending = feedbackQueue.size();
    int attempts = 100;
    short counter = Short.MIN_VALUE;
    // select a random seed every time to prevent players from predicting the user key in RAND mode
    // predicted transactions could be a security issue, at least theoretically
    selectedRandom.setSeed(System.currentTimeMillis() ^ System.nanoTime() ^ pending ^ user.id().hashCode());
    connection.generatorRunningNum = 0;
    boolean recentlyBooted = System.currentTimeMillis() - bootTime < 120_000;
    IdGeneratorMode selectedGenerator = idGeneratorFor(user.protocolVersion(), recentlyBooted ? null : obfuscatedTransactionIds);

    int lastGeneration;
    do {
      lastGeneration = counter;
      int generatedKey = selectedGenerator.generate(user, connection.lastFeedbackUserKey);
      if (generatedKey <= MIN_USER_KEY || generatedKey >= MAX_USER_KEY) {
        generatedKey = IdGeneratorMode.highestCompatibility().generate(user, connection.lastFeedbackUserKey);
      }
      counter = (short) generatedKey;
    } while (feedbackQueue.hasUserKey(counter) && lastGeneration != counter && --attempts > 0);
    // if 100 searches are not enough
    if (attempts <= 0) {
      // relax uniqueness requirements
      counter = (short) IdGeneratorMode.FULL_RANDOM.generate(user, connection.lastFeedbackUserKey);
    }
    return (short) (connection.lastFeedbackUserKey = counter);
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

}

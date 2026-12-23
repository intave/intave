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
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.feedback.analysis.FeedbackEvent;
import de.jpx3.intave.module.feedback.analysis.FeedbackPosition;
import de.jpx3.intave.module.feedback.analysis.FeedbackStatus;
import de.jpx3.intave.module.feedback.key.KeyGenerator;
import de.jpx3.intave.module.feedback.key.KeyGenerators;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.player.FaultKicks;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;

import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.packet.ListenerPriority.FIRST;
import static de.jpx3.intave.packet.ListenerPriority.LATER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;

public final class FeedbackReceiver extends Module {
  private static final long TIMEOUT = TimeUnit.SECONDS.toMillis(8);
  private static final long TIMEOUT_KICK = TimeUnit.SECONDS.toMillis(40);
  private static final long CHECK_TIMEOUT_KICK_TICKS = 20 * 10;

  public FeedbackReceiver() {
    Tasks.periodicNamed(
      "FeedbackReceiver.transactionTimeout",
      this::checkTransactionTimeout,
      CHECK_TIMEOUT_KICK_TICKS,
      CHECK_TIMEOUT_KICK_TICKS
    ).startAsync();
  }

  private void checkTransactionTimeout() {
    UserRepository.applyOnOnlineUsers(user ->
      Synchronizer.synchronize(user, () -> checkTransactionTimeoutFor(user))
    );
  }

  private void checkTransactionTimeoutFor(User user) {
    ConnectionMetadata connection = user.meta().connection();
    if (oldestPendingTransaction(user) > TIMEOUT_KICK &&
      connection.eligibleForTransactionTimeout &&
      FaultKicks.IGNORING_FEEDBACK
    ) {
      IntaveLogger.logger().error(user.player().getName() + " is not responding to any feedback packets");
      user.kick("Not responding to feedback packets");
      if (IntaveControl.NETTY_DUMP_ON_TIMEOUT) {
        dumpNettyThreads();
      }
    }
  }

  private void dumpNettyThreads() {
    Thread.getAllStackTraces().forEach((thread, stackTraceElements) -> {
      if (thread.getName().contains("Netty")) {
        boolean containsIntave = false;
        for (StackTraceElement stackTraceElement : stackTraceElements) {
          if (stackTraceElement.getClassName().toLowerCase(Locale.ROOT).contains("intave")) {
            containsIntave = true;
            break;
          }
        }
        if (containsIntave) {
          StringBuilder dump = new StringBuilder("Thread: ").append(thread.getName());
          for (StackTraceElement frame : stackTraceElements) {
            dump.append("\n\tat ").append(frame);
          }
          IntaveLogger.logger().printLine(dump.toString());
        }
      }
    });
  }

  @OnReceive(priority = FIRST)
  public void receivePong(User user, PongPacket packet, Cancellable cancellable) {
    receiveReply(user, KeyGenerators.PING, packet, cancellable);
  }

  @OnReceive(stage = BEFORE, priority = FIRST)
  public void receiveClientTickEnd(User user, ClientTickEndPacket packet) {
    ConnectionMetadata connection = user.meta().connection();
    connection.bundleCrossedTickEnd = connection.pendingBundleGroup != -1;
  }

  @OnReceive(priority = FIRST)
  public void receiveTransaction(User user, TransactionInPacket packet, Cancellable cancellable) {
    receiveReply(user, KeyGenerators.TRANSACTION, packet, cancellable);
  }

  @OnReceive(priority = FIRST)
  public void receiveCookie(User user, CookieResponsePacket packet, Cancellable cancellable) {
    receiveReply(user, KeyGenerators.COOKIE, packet, cancellable);
  }

  @OnReceive(priority = FIRST)
  public void receiveResourcePack(User user, ResourcePackStatusPacket packet, Cancellable cancellable) {
    receiveReply(user, KeyGenerators.RESOURCE_PACK, packet, cancellable);
  }

  private void receiveReply(User user, KeyGenerator generator, Packet packet, Cancellable cancellable) {
    Long key = generator.keyFromPacket(packet);
    if (key == null) return;
    FeedbackRequest<?> response = user.meta().connection().feedbackQueue().peek(generator, key, null);
    if (response != null) {
      receiveAcknowledgement(user, response, cancellable);
    }
  }

  private void receiveAcknowledgement(User user, FeedbackRequest<?> response, Cancellable event) {
    // Sample before running any callbacks, including callbacks for skipped requests.
    long arrival = System.nanoTime();
    long tick = user.meta().movement().currentTick();
    Player player = user.player();
    ConnectionMetadata connection = user.meta().connection();
    FeedbackQueue feedbackQueue = connection.feedbackQueue();
    long userKey = response.userKey();

    long expected = connection.lastReceivedTransactionNum + 1;
    long received = response.num();

    if (IntaveControl.DEBUG_FEEDBACK_PACKETS) {
      System.out.println("Expected: " + expected + ", received: " + received);
    }

    if (received != expected) {
      boolean missedSynchronization = false;
      for (FeedbackRequest<?> missedRequest : feedbackQueue.pollUpTo(Math.max(expected, received))) {
        if (IntaveControl.DEBUG_FEEDBACK_PACKETS) {
          System.out.println("Emulating " + missedRequest.userKey() + "/" + missedRequest.num() + " for " + player.getName() + " " + missedRequest.debugContext());
        }
        if (missedRequest.event().position() != FeedbackPosition.PRE_BUNDLE) missedSynchronization = true;
        receiveRequest(user, missedRequest);
        connection.feedback().resolved(missedRequest.event(), FeedbackStatus.EMULATED, arrival, tick);
      }
      if (missedSynchronization) user.noteFeedbackFault();
    }

    if (IntaveControl.DEBUG_FEEDBACK_PACKETS) {
      System.out.println("Received " + userKey + "/" + response.num() + " from " + player.getName() + " " + response.debugContext());
//      Synchronizer.synchronize(() -> {
//        player.sendMessage("Received " + userKey + "/" +response.num());
//      });
    }

    FeedbackRequest<?> poll = feedbackQueue.poll();
    if (poll != response) {
      throw new IllegalStateException("Polling from feedback queue did not return the expected request");
    }

    checkBundleReply(user, connection, response.event());
    receiveRequest(user, response);
    if (response.isIntaveRequest()) {
      event.setCancelled(true);
      if (IntaveControl.DEBUG_FEEDBACK_PACKETS) {
        System.out.println("Cancelling " + response.debugContext());
      }
    } else {
      if (IntaveControl.DEBUG_FEEDBACK_PACKETS) {
        System.out.println("Not cancelling " + response.debugContext());
      }
    }
    connection.feedback().resolved(response.event(), FeedbackStatus.ACKNOWLEDGED, arrival, tick);
  }

  private void checkBundleReply(User user, ConnectionMetadata connection, FeedbackEvent reply) {
    // Only real BEFORE and AFTER acknowledgements in the same bundle must share a client tick.
    boolean bundled = FeedbackOptions.matches(FeedbackOptions.IN_BUNDLE, reply.options());
    if (bundled && reply.position() == FeedbackPosition.AFTER && connection.bundleCrossedTickEnd
      && connection.pendingBundleGroup == reply.groupId()) {

      Protocol protocol = IntavePlugin.singletonInstance().checks().searchCheck(Protocol.class);
      if (protocol.enabled()) {
        Violation violation = Violation.builderFor(Protocol.class)
          .forUser(user)
          .withTranslatedMessage("violation.bundleTicks")
          .withCustomThreshold("experimental") // experimental for now
          .withDetails("group: " + reply.groupId() + ", position: " + reply.position())
          .withVL(1) // we debug for now
          .build();
        Modules.violationProcessor().processViolation(violation);
      } /*else*/
//      if (FaultKicks.FEEDBACK_FAULTS) {
//        user.kick("Bundled feedback crossed a client tick boundary");
//      }
    }
    connection.pendingBundleGroup = bundled && reply.position() == FeedbackPosition.BEFORE ? reply.groupId() : -1;
    connection.bundleCrossedTickEnd = false;
  }

  private void receiveRequest(User user, FeedbackRequest<?> feedbackRequest) {
    Player player = user.player();
    ConnectionMetadata connection = user.meta().connection();
    if (feedbackRequest.event().position() == FeedbackPosition.PRE_BUNDLE) {
      connection.lastReceivedTransactionNum = feedbackRequest.num();
      return;
    }
    for (Runnable nextFeedbackSubscriber : connection.nextFeedbackSubscribers) {
      nextFeedbackSubscriber.run();
    }
    connection.nextFeedbackSubscribers.clear();
    connection.lastSynchronization = feedbackRequest.requestedAsNanos();
    connection.lastReceivedTransactionNum = feedbackRequest.num();
    Map<Long, Queue<FeedbackRequest<?>>> appendMap = connection.transactionAppendMap();
    Queue<FeedbackRequest<?>> appendedRequests = appendMap.get(feedbackRequest.num());
    if (appendedRequests != null && !appendedRequests.isEmpty()) {
      for (FeedbackRequest<?> appendedRequest : appendedRequests) {
        acknowledge(player, appendedRequest);
      }
      appendMap.remove(feedbackRequest.num());
    }
    acknowledge(player, feedbackRequest);
  }

  private void acknowledge(Player player, FeedbackRequest<?> feedbackRequest) {
    try {
      feedbackRequest.acknowledge(player);
    } catch (Exception e) {
      if (IntaveControl.DEBUG) {
        IntaveLogger.logger().error("Error while acknowledging " + feedbackRequest.callback() + " for " + feedbackRequest.target(), e);
      }
    }
  }

  @OnReceive(priority = FIRST)
  public void cancelAttacksIfTransactionMissing(User user, Cancellable cancellable, EntityInteraction packet) {
    ConnectionMetadata connection = user.meta().connection();
    connection.eligibleForTransactionTimeout = true;
    if (oldestPendingTransaction(user) > TIMEOUT ||
      // Logically, this is part of the PacketDelayer,
      // but I've put this stuff in this if-clause to have a common place for
      // any transaction-related attack cancels
      connection.outboundPacketBuffer().isBlinking() ||
      System.currentTimeMillis() - connection.timestampRequiredForAttack < 0
    ) {
      cancellable.setCancelled(true);
    }
  }

  // Apply timeouts after the break-speed checks and before Civbreak and Interaction process the dig.
  @OnReceive
  public void receiveDig(User user, Cancellable cancellable, BlockDigPacket packet) {
    cancelInteractionsOnTimeout(user, cancellable);
  }

  // Reject timed-out interactions before Interaction can hold one for replay.
  @OnReceive(priority = LATER)
  public void receiveBlockInteraction(User user, Cancellable cancellable, ItemUseRequest packet) {
    cancelInteractionsOnTimeout(user, cancellable);
  }

  private void cancelInteractionsOnTimeout(User user, Cancellable cancellable) {
    user.meta().connection().eligibleForTransactionTimeout = true;
    if (oldestPendingTransaction(user) > TIMEOUT * 2) {
      cancellable.setCancelled(true);
    }
  }

  public long oldestPendingTransaction(User user) {
    ConnectionMetadata connection = user.meta().connection();
    FeedbackRequest<?> peek = connection.feedbackQueue().peek();
    return peek == null ? 0 : peek.passedTime();
  }

  public User userOf(Player player) {
    return UserRepository.userOf(player);
  }
}

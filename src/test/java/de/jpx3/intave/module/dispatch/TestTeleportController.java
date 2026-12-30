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

package de.jpx3.intave.module.dispatch;

import ac.intave.samples.event.TeleportEvent;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableTeleportAcceptPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.PositionAndRotation;
import de.jpx3.intave.share.PositionMoveRotation;
import de.jpx3.intave.share.Teleport;
import de.jpx3.intave.user.User;
import io.netty.channel.ChannelFuture;
import io.netty.channel.embedded.EmbeddedChannel;

import java.util.concurrent.Executor;
import java.util.function.Consumer;

public final class TestTeleportController extends TeleportController {
  private final ChannelFuture sent = new EmbeddedChannel().newSucceededFuture();
  private final Executor scheduler;
  private final Consumer<Teleport> onSend;
  private final Consumer<TeleportEvent> onEvent;
  private final Consumer<PositionAndRotation> onForwardMovement;

  public TestTeleportController(Executor scheduler, Consumer<Teleport> onSend) {
    this(scheduler, onSend, event -> {}, state -> {});
  }

  TestTeleportController(Executor scheduler, Consumer<Teleport> onSend, Consumer<TeleportEvent> onEvent) {
    this(scheduler, onSend, onEvent, state -> {});
  }

  TestTeleportController(
    Executor scheduler,
    Consumer<Teleport> onSend,
    Consumer<TeleportEvent> onEvent,
    Consumer<PositionAndRotation> onForwardMovement
  ) {
    this.scheduler = scheduler;
    this.onSend = onSend;
    this.onEvent = onEvent;
    this.onForwardMovement = onForwardMovement;
  }

  boolean receiveTeleportAccept(User user, int id, PositionAndRotation state) {
    MutableTeleportAcceptPacket packet = WirePackets.createPlayPacket(
      PacketType.Client.TELEPORT_ACCEPT, user.meta().protocol().protocolVersion());
    packet.setTeleportId(id);
    if (state != null) packet.setPositionAndRotation(state);
    return receiveTeleportAccept(user, packet);
  }

  @Override void sendCorrection(User user, long recovery, PositionMoveRotation snapshot, Boolean onGround, Runnable onSent) {
    scheduler.execute(() -> super.sendCorrection(user, recovery, snapshot, onGround, onSent));
  }

  @Override void executeOnConnection(User user, Runnable task) {
    task.run();
  }

  @Override ChannelFuture sendTeleport(User user, Teleport teleport) {
    user.meta().movement().replacePendingTeleports(teleport);
    onSend.accept(teleport);
    return sent;
  }

  @Override void emitTeleport(User user, TeleportEvent event) {
    onEvent.accept(event);
  }

  @Override void forwardTeleportMovement(User user, PositionAndRotation acceptedState) {
    onForwardMovement.accept(acceptedState);
  }

  @Override public void beforeTeleportTransactionReceive(User user, Teleport teleport) {
    super.beforeTeleportTransactionReceive(user, teleport);
  }

  @Override public void afterTeleportTransactionReceive(User user, Teleport teleport) {
    super.afterTeleportTransactionReceive(user, teleport);
  }
}

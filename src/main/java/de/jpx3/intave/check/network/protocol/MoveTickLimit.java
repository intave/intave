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

package de.jpx3.intave.check.network.protocol;

import de.jpx3.intave.check.PlayerCheckPart;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.ClientboundPlayerRotationPacket;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutableTeleportAcceptPacket;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.user.User;
import org.bukkit.event.Cancellable;

import java.util.concurrent.locks.ReentrantLock;

import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;
import static de.jpx3.intave.packet.ListenerPriority.FIRST;
import static de.jpx3.intave.packet.ListenerPriority.LAST;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.MUTABLE;
import static de.jpx3.intave.packet.contract.PacketType.Client.LOOK;
import static de.jpx3.intave.packet.contract.PacketType.Client.POSITION_LOOK;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_21_2;

public final class MoveTickLimit extends PlayerCheckPart<Protocol> {
  private final int violationLevel;
  private int movementPacketsSinceTickEnd;
  private long pendingPositionPacketNumber;
  private ClientboundPlayerRotationPacket expectedRotation;

  public MoveTickLimit(User user, Protocol parentCheck) {
    super(user, parentCheck);
    this.violationLevel = parentCheck.configuration().settings().intBy("packet-order-vl", 5);
  }

  @OnSend(stage = AFTER)
  public void sentRotation(User user, ClientboundPlayerRotationPacket packet, PacketSendEvent event) {
    if (violationLevel == 0) return;
    // Both feedback markers and the rotation are handled together on the vanilla client thread.
    Modules.feedback().doubleSynchronize(user, event, () -> expectedRotation = packet, () -> expectedRotation = null);
  }

  @OnReceive(stage = MUTABLE, priority = FIRST)
  public void receiveMovement(User user, Cancellable cancellable, PlayerMovement packet, PacketReceiveEvent event) {
    if (!user.meta().protocol().sendsClientTickEnd() || violationLevel == 0) {
      return;
    }
    if (countUnconfirmedPosition(user)) {
      cancellable.setCancelled(true);
      return;
    }
    ClientboundPlayerRotationPacket rotation = expectedRotation;
    expectedRotation = null;
    if (user.meta().movement().ignoresMovement(packet) || packet.isVehicleMove()) {
      return;
    }
    if (Boolean.FALSE.equals(packet.onGround()) && Boolean.FALSE.equals(packet.horizontalCollision())) {
      if (event.packetId() == LOOK && rotation != null && rotation.matchesReply(packet.rotation())) {
        user.meta().movement().serverRotationReply = true;
        return;
      }
      if (event.packetId() == POSITION_LOOK && handleTeleportPosition(user, event.incomingPacketNumber())) return;
    }
    if (countMovement(user)) cancellable.setCancelled(true);
  }

  private boolean handleTeleportPosition(User user, long packetNumber) {
    if (user.protocolVersion() != VER_1_21_2) {
      long accepted = user.meta().movement().splitTeleportAcceptPacketNumber;
      return accepted != 0 && packetNumber == accepted + 1;
    }

    // Protocol 768 sends its position first. Defer counting until we can check the adjacent teleport ID.
    ReentrantLock lock = user.meta().connection().feedbackAndTeleportLock;
    lock.lock();
    try {
      if (packetNumber == 0 || user.meta().movement().expectedTeleportPositionReplies.isEmpty()) return false;
      pendingPositionPacketNumber = packetNumber;
      return true;
    } finally {
      lock.unlock();
    }
  }

  private boolean countUnconfirmedPosition(User user) {
    if (pendingPositionPacketNumber == 0) return false;
    long expectedAccept = pendingPositionPacketNumber + 1;
    pendingPositionPacketNumber = 0;
    return user.meta().movement().splitTeleportAcceptPacketNumber != expectedAccept && countMovement(user);
  }

  @OnReceive(stage = MUTABLE, priority = LAST, cancellationPolicy = RECEIVE_CANCELLED)
  public void receiveTeleportAccept(User user, MutableTeleportAcceptPacket packet) {
    // TeleportController records a matching transmission even when the native server already received its ID.
    countUnconfirmedPosition(user);
  }

  private boolean countMovement(User user) {
    int packetCount = ++movementPacketsSinceTickEnd;
    if (packetCount == 1) return false;
    Violation violation = Violation.builderFor(Protocol.class)
      .forPlayer(user.player())
      .withTranslatedMessage("violation.movementPackets")
      .withDetails(packetCount + " packets without client tick end")
      .withVL(violationLevel)
      .build();
    Modules.violationProcessor().processViolation(violation);
    user.kick("Received " + packetCount + " player movement packets in one client tick (expected at most one)");
    return true;
  }

  @OnReceive(stage = AFTER, priority = FIRST)
  public void receiveClientTickEnd(User user, ClientTickEndPacket packet) {
    countUnconfirmedPosition(user);
    movementPacketsSinceTickEnd = 0;
    expectedRotation = null;
  }
}

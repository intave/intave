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
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.user.User;
import org.bukkit.event.Cancellable;

import static de.jpx3.intave.packet.ListenerPriority.FIRST;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.MUTABLE;
import static de.jpx3.intave.packet.contract.PacketType.Client.POSITION_LOOK;

public final class MoveTickLimit extends PlayerCheckPart<Protocol> {
  private final int violationLevel;
  private int movementPacketsSinceTickEnd;

  public MoveTickLimit(User user, Protocol parentCheck) {
    super(user, parentCheck);
    this.violationLevel = parentCheck.configuration().settings().intBy("packet-order-vl", 5);
  }

  @OnReceive(stage = MUTABLE, priority = FIRST)
  public void receiveMovement(User user, Cancellable cancellable, MutablePlayerMovement packet, PacketReceiveEvent event) {
    if (user.meta().movement().ignoresMovement(packet) || packet.isVehicleMove()) {
      return;
    }
    if (!user.meta().protocol().sendsClientTickEnd()) {
      return;
    }
    // Vanilla immediately replies with its current position, even while a passenger.
    // TeleportController independently checks whether that position reached the destination.
    long teleportAcceptPacketNumber = user.meta().movement().splitTeleportAcceptPacketNumber;
    if (event.packetId() == POSITION_LOOK && teleportAcceptPacketNumber != 0
      && event.incomingPacketNumber() == teleportAcceptPacketNumber + 1
      && Boolean.FALSE.equals(packet.onGround()) && Boolean.FALSE.equals(packet.horizontalCollision())) {
      return;
    }

    int packetCount = ++movementPacketsSinceTickEnd;
    if (packetCount == 1 || violationLevel == 0) {
      return;
    }

    cancellable.setCancelled(true);
    Violation violation = Violation.builderFor(Protocol.class)
      .forPlayer(user.player())
      .withMessage("sent multiple movement packets")
      .withDetails(packetCount + " packets without client tick end")
      .withVL(violationLevel)
      .build();
    Modules.violationProcessor().processViolation(violation);
    user.kick("Received " + packetCount + " player movement packets in one client tick (expected at most one)");
  }

  @OnReceive(stage = AFTER, priority = FIRST)
  public void receiveClientTickEnd(ClientTickEndPacket packet) {
    movementPacketsSinceTickEnd = 0;
  }
}

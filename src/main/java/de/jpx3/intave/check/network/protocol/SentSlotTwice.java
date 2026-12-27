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
import de.jpx3.intave.packet.contract.immutable.HeldItemSlotInPacket;
import de.jpx3.intave.packet.contract.immutable.RespawnPacket;
import de.jpx3.intave.user.User;

import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;

public final class SentSlotTwice extends PlayerCheckPart<Protocol> {
  private static final int JOIN_GRACE_PACKETS = 5;
  private final int vl;
  private int lastSlot = -1;
  private int slotPacketsSent;
  private int acknowledgedRespawns;

  public SentSlotTwice(User user, Protocol parentCheck) {
    super(user, parentCheck);
    this.vl = parentCheck.configuration().settings().intBy("sst-vl", parentCheck.configuration().settings().intBy("check_sent_slot_twice_vl", 100));
  }

  @OnSend(stage = AFTER)
  public void sentRespawn(RespawnPacket packet) {
    lastSlot = -1;
  }

  @OnReceive(stage = BEFORE)
  public void receiveSlotSwitch(User user, HeldItemSlotInPacket packet) {
    if (vl == 0) {
      return;
    }

    int slot = packet.slot();
    if (slot < 0 || slot >= 9) {
      return;
    }
    if (acknowledgedRespawns != user.meta().movement().acknowledgedRespawns) {
      acknowledgedRespawns = user.meta().movement().acknowledgedRespawns;
      lastSlot = -1;
    }
    boolean joining = slotPacketsSent < JOIN_GRACE_PACKETS;
    if (lastSlot == slot && (!joining || slot != 0)) {
      Violation violation = Violation.builderFor(Protocol.class)
        .forUser(user).withTranslatedMessage("violation.slot").withDetails("slot " + slot)
        .withVL(joining ? 0 : vl)
        .build();
      Modules.violationProcessor().processViolation(violation);
    }
    lastSlot = slot;
    slotPacketsSent++;
  }
}

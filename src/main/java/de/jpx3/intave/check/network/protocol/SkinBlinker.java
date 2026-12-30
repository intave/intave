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

import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.math.Hypot;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.packet.contract.immutable.ClientSettingsPacket;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;

import static de.jpx3.intave.packet.ConnectionState.PLAY;

public final class SkinBlinker extends CheckPart<Protocol> {
  private static final Correction SKIN_BLINK = Correction.builderFor(Protocol.class)
    .withType(CorrectionType.PACKET_CANCELLATION)
    .withReason("skin_blink")
    .build();

  public SkinBlinker(Protocol parentCheck) {
    super(parentCheck);
  }

  @OnReceive(state = PLAY)
  public void receiveClientOptions(User user, Cancellable cancellable, ClientSettingsPacket packet) {
    if (packet.hasMainHand() && packet.mainHand() != user.meta().protocol().mainHand()) {
      return;
    }
    MovementMetadata movementData = user.meta().movement();
    int keyForward = movementData.keyForward;
    int keyStrafe = movementData.keyStrafe;
    double distanceMoved = Hypot.fast(movementData.offsetMotionX(), movementData.offsetMotionZ());
    if (movementData.inWeb || movementData.receivedFlyingPacketIn(2)) {
      return;
    }
    if ((keyForward != 0 || keyStrafe != 0) && distanceMoved > 0.1) {
      Modules.correctionProcessor().apply(user, SKIN_BLINK, () -> cancellable.setCancelled(true));
    }
  }
}

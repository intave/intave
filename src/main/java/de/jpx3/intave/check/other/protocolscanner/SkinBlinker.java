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

package de.jpx3.intave.check.other.protocolscanner;

import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.other.ProtocolScanner;
import de.jpx3.intave.math.Hypot;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.packet.contract.mutable.MutableClientSettingsPacket;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.event.Cancellable;

import static de.jpx3.intave.packet.ConnectionState.PLAY;

public final class SkinBlinker extends CheckPart<ProtocolScanner> {
  public SkinBlinker(ProtocolScanner parentCheck) {
    super(parentCheck);
  }

  @OnReceive
  public void receiveClientOptions(User user, Cancellable cancellable, MutableClientSettingsPacket packet) {
    if (MinecraftVersions.VER1_20_2.atOrAbove()
      || user.binding().connectionState() != PLAY) {
      return;
    }
    if (MinecraftVersions.VER1_9_0.atOrAbove() && user.meta().protocol().combatUpdate()) {
      if (!packet.hasMainHand() || !packet.mainHand().name().equals(user.player().getMainHand().name())) {
        return;
      }
    }
    MovementMetadata movementData = user.meta().movement();
    int keyForward = movementData.keyForward;
    int keyStrafe = movementData.keyStrafe;
    double distanceMoved = Hypot.fast(movementData.offsetMotionX(), movementData.offsetMotionZ());
    if (movementData.inWeb || movementData.receivedFlyingPacketIn(2)) {
      return;
    }
    if ((keyForward != 0 || keyStrafe != 0) && distanceMoved > 0.1) {
      cancellable.setCancelled(true);
    }
  }
}

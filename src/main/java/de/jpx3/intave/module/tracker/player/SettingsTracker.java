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

package de.jpx3.intave.module.tracker.player;

import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.packet.contract.immutable.ClientSettingsPacket;
import de.jpx3.intave.packet.contract.immutable.PayloadInPacket;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ProtocolMetadata;

public final class SettingsTracker extends Module {
  @OnReceive
  public void receiveClientOptions(User user, ClientSettingsPacket packet) {
    ProtocolMetadata protocol = user.meta().protocol();
    protocol.setMainHand(packet.mainHand());
    String locale = packet.locale();
    if (!locale.equals(protocol.reportedLocale())) {
      protocol.setLocale(locale);
      metadataChanged(user);
    }
  }

  @OnReceive
  public void receivePayloadPacket(User user, PayloadInPacket packet) {
    packet.clientBrand().ifPresent(brand -> {
      ProtocolMetadata protocol = user.meta().protocol();
      if (!brand.equals(protocol.clientBrand())) {
        protocol.setClientBrand(brand);
        metadataChanged(user);
      }
    });
  }

  private void metadataChanged(User user) {
    if (plugin != null) {
      plugin.cloud().updatePlayerMetadata(user);
    }
  }
}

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

package de.jpx3.intave.player;

import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.TypedPacketContract;
import de.jpx3.intave.packet.contract.mutable.MutableChatOutPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import static de.jpx3.intave.packet.contract.PacketType.Server.CHAT_OUT;
import static de.jpx3.intave.packet.contract.PacketType.Server.SET_ACTION_BAR_TEXT;
import static de.jpx3.intave.packet.contract.immutable.ChatOutPacket.Channel.ACTION_BAR;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_17;

public final class ActionBar {
  private ActionBar() {
  }

  public static void sendActionBar(Player player, String text) {
    if (Bukkit.getServer() != null) {
      sendActionBar(UserRepository.userOf(player), text);
    }
  }

  public static void sendActionBar(User receiver, String text) {
    if (receiver.hasPlayer()) {
      PacketSender.sendSilently(receiver, () -> displayPacket(receiver.binding().protocolVersion(), text));
    }
  }

  private static TypedPacketContract displayPacket(int protocol, String text) {
    Server type = protocol >= VER_1_17 ? SET_ACTION_BAR_TEXT : CHAT_OUT;
    MutableChatOutPacket packet = WirePackets.createPlayPacket(type, protocol);
    packet.setChannel(ACTION_BAR);
    packet.setLineJson(ChatComponent.legacy(text).json());
    return packet.typedTo(type);
  }
}

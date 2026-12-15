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
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.mutable.MutableChatOutPacket;
import de.jpx3.intave.packet.contract.mutable.MutableSetActionBarTextPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import static de.jpx3.intave.packet.contract.PacketType.Server.CHAT_OUT;
import static de.jpx3.intave.packet.contract.PacketType.Server.SET_ACTION_BAR_TEXT;
import static de.jpx3.intave.packet.contract.immutable.OutboundChat.Channel.ACTION_BAR;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_8;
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
    if (receiver.hasPlayer() && receiver.binding().protocolVersion() >= VER_1_8) {
      PacketSender.sendSilently(receiver, () -> displayPacket(receiver.binding().protocolVersion(), text));
    }
  }

  private static Packet displayPacket(int protocol, String text) {
    ChatComponent message = ChatComponent.legacy(text);
    if (protocol >= VER_1_17) {
      MutableSetActionBarTextPacket packet = WirePackets.createPlayPacket(SET_ACTION_BAR_TEXT, protocol);
      packet.setMessage(message);
      return packet;
    }
    MutableChatOutPacket packet = WirePackets.createPlayPacket(CHAT_OUT, protocol);
    packet.setChannel(ACTION_BAR);
    packet.setMessage(message);
    return packet;
  }
}

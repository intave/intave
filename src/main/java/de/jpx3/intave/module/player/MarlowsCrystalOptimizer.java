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

package de.jpx3.intave.module.player;

import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.JoinGamePacket;
import de.jpx3.intave.packet.contract.immutable.OutboundChat;
import de.jpx3.intave.packet.contract.immutable.PayloadInPacket;
import de.jpx3.intave.packet.contract.immutable.TeleportAcceptPacket;
import de.jpx3.intave.packet.contract.mutable.MutableDisconnectPacket;
import de.jpx3.intave.packet.contract.mutable.MutableOutboundChat;
import de.jpx3.intave.packet.contract.mutable.MutablePayloadOutPacket;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import de.jpx3.intave.user.meta.ConnectionMetadata.MarlowCrystalStatus;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFutureListener;

import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.contract.PacketType.Server.CHAT_OUT;
import static de.jpx3.intave.packet.contract.PacketType.Server.CUSTOM_PAYLOAD_OUT;
import static de.jpx3.intave.packet.contract.PacketType.Server.DISCONNECT;
import static de.jpx3.intave.packet.contract.PacketType.Server.SYSTEM_CHAT;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_19;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_2;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_4;

public final class MarlowsCrystalOptimizer extends Module {
  private static final String OPT_OUT = "marlowcrystal:opt_out";
  private static final String DISABLED = "notice.marlowsCrystalOptimizer";
  private static final String KICK_REASON = "kick.marlowsCrystalOptimizer";
  private static final int RESPONSE_TIMEOUT_SECONDS = 5;

  @OnSend
  public void onJoin(User user, JoinGamePacket packet, PacketSendEvent event) {
    applyInPlay(user, event::addSendAfter);
  }

  @OnReceive
  public void onTeleportAccept(User user, TeleportAcceptPacket packet) {
    // The initial position acknowledgement also covers users associated after Join Game.
    if (!user.meta().connection().marlowCrystalOptOutSent) {
      applyInPlay(user, outgoing -> PacketSender.send(user, outgoing));
    }
  }

  @OnReceive
  public void onPayload(User user, PayloadInPacket packet) {
    ConnectionMetadata connection = user.meta().connection();
    MarlowCrystalStatus status = connection.marlowCrystalStatus;
    if (status == MarlowCrystalStatus.KICKED || status == MarlowCrystalStatus.UNSUPPORTED || status == MarlowCrystalStatus.DISABLED) {
      return;
    }
    switch (packet.tag()) {
      case "minecraft:mco":
        connection.marlowCrystalStatus = MarlowCrystalStatus.UNSUPPORTED;
        break;
      case "marlowcrystal:version":
        int major = majorVersion(packet);
        if (major < 1) {
          return;
        }
        connection.marlowCrystalStatus = major < 2 && requiresVersionTwo(user.protocolVersion())
          ? MarlowCrystalStatus.UNSUPPORTED : MarlowCrystalStatus.SUPPORTED;
        break;
      case "marlowcrystal:opt_out_ack":
        if (connection.marlowCrystalOptOutSent && packet.copyPayload().length == 0 && user.binding().isActivePlayConnection()) {
          confirmedDisabled(user);
        }
        return;
      default:
        if (status != MarlowCrystalStatus.UNKNOWN) {
          return;
        }
        PayloadInPacket.ChannelRegistration change = packet.channelRegistration().orElse(null);
        if (change == null || !change.register() || !change.names().contains(OPT_OUT)) {
          return;
        }
        connection.marlowCrystalStatus = MarlowCrystalStatus.DETECTED;
    }
    applyInPlay(user, outgoing -> PacketSender.send(user, outgoing));
  }

  private void applyInPlay(User user, Consumer<Packet> send) {
    if (!user.binding().isActivePlayConnection()) {
      return;
    }
    ConnectionMetadata connection = user.meta().connection();
    MarlowCrystalStatus status = connection.marlowCrystalStatus;
    if (status == MarlowCrystalStatus.KICKED || status == MarlowCrystalStatus.DISABLED) {
      return;
    }
    int protocol = user.protocolVersion();
    // The namespaced channel exceeds the legacy 20-character limit.
    if (status == MarlowCrystalStatus.UNSUPPORTED || protocol < VER_1_13) {
      if (status != MarlowCrystalStatus.UNKNOWN) {
        kick(user);
      }
      return;
    }
    if (!connection.marlowCrystalOptOutSent && (!requiresVersionTwo(protocol) || status == MarlowCrystalStatus.SUPPORTED)) {
      MutablePayloadOutPacket packet = WirePackets.createPlayPacket(CUSTOM_PAYLOAD_OUT, protocol);
      packet.setTag(OPT_OUT);
      packet.setPayload(new byte[0]);
      send.accept(packet);
      connection.marlowCrystalOptOutSent = true;
      // Give the client a full response window if we had to wait for its version first.
      cancelTimeout(connection);
    }
    if (status != MarlowCrystalStatus.UNKNOWN && connection.marlowCrystalTimeout == null) {
      connection.marlowCrystalTimeout = user.binding().eventLoop().schedule(() -> {
        connection.marlowCrystalTimeout = null;
        if (user.binding().isActivePlayConnection()) {
          kick(user);
        }
      }, RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }
  }

  private boolean requiresVersionTwo(int protocol) {
    // The opt-out crashes older builds on Minecraft 1.21.2 through 1.21.4.
    return protocol >= VER_1_21_2 && protocol <= VER_1_21_4;
  }

  private void cancelTimeout(ConnectionMetadata connection) {
    if (connection.marlowCrystalTimeout != null) {
      connection.marlowCrystalTimeout.cancel(false);
      connection.marlowCrystalTimeout = null;
    }
  }

  private void confirmedDisabled(User user) {
    ConnectionMetadata connection = user.meta().connection();
    connection.marlowCrystalStatus = MarlowCrystalStatus.DISABLED;
    cancelTimeout(connection);
    // Initial client settings can arrive after the acknowledgement.
    user.binding().eventLoop().schedule(() -> {
      if (user.binding().isActivePlayConnection()) {
        PacketSender.send(user, warning(user));
      }
    }, 1, TimeUnit.SECONDS);
  }

  private void kick(User user) {
    ConnectionMetadata connection = user.meta().connection();
    connection.marlowCrystalStatus = MarlowCrystalStatus.KICKED;
    cancelTimeout(connection);
    // Finish dispatching Join Game before writing a play disconnect and closing the channel.
    user.binding().eventLoop().execute(() -> {
      if (user.binding().isActivePlayConnection()) {
        MutableDisconnectPacket packet = WirePackets.createPlayPacket(DISCONNECT, user.protocolVersion());
        packet.setReasonText(user.translation(KICK_REASON));
        PacketSender.sendSilently(user, packet).addListener(ChannelFutureListener.CLOSE);
      }
    });
  }

  private Packet warning(User user) {
    int protocol = user.protocolVersion();
    Packet packet = WirePackets.createPlayPacket(protocol >= VER_1_19 ? SYSTEM_CHAT : CHAT_OUT, protocol);
    MutableOutboundChat chat = (MutableOutboundChat) packet;
    chat.setChannel(OutboundChat.Channel.SYSTEM);
    chat.setMessage(ChatComponent.legacy(user.translation(DISABLED)));
    return packet;
  }

  private int majorVersion(PayloadInPacket packet) {
    ByteBuf input = Unpooled.wrappedBuffer(packet.copyPayload());
    try {
      int major = VARINT.decode(input);
      int minor = VARINT.decode(input);
      int patch = VARINT.decode(input);
      int snapshot = input.readUnsignedByte();
      return minor >= 0 && patch >= 0 && snapshot <= 1 ? major : 0;
    } catch (RuntimeException malformed) {
      return 0;
    } finally {
      input.release();
    }
  }
}

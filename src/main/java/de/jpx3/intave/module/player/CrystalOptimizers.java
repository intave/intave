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
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFutureListener;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.contract.PacketType.Server.CHAT_OUT;
import static de.jpx3.intave.packet.contract.PacketType.Server.CUSTOM_PAYLOAD_OUT;
import static de.jpx3.intave.packet.contract.PacketType.Server.DISCONNECT;
import static de.jpx3.intave.packet.contract.PacketType.Server.SYSTEM_CHAT;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_16;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_19;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_19_4;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_20_1;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_2;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_4;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_11;
import static de.jpx3.intave.version.ProtocolVersions.VER_INVALID;

public final class CrystalOptimizers extends Module {
  private static final int RESPONSE_TIMEOUT_SECONDS = 5;
  private static final byte[] EMPTY = new byte[0];

  private enum Optimizer {
    MARLOW("Marlow's Crystal Optimizer", "marlowcrystal:opt_out", VER_1_13),
    FAST_CRYSTAL("FastCrystal", "fastcrystal:disable_fast_crystal", VER_1_13),
    G1AX("G1ax Crystal Optimizer", "g1axcrystaloptimizer:server_opt_out", VER_1_16),
    LINXFAX("LinxfaX's Crystal Optimizer", "linxfaxcrystal:opt_out", VER_1_19_4),
    BLUMBO("Client-Sided Crystals", "clientsidedcrystals:mod_disable", VER_1_19, VER_1_20_1),
    OPTIPLUS("OptiPlus-Crystal", "optiplus-crystal:disable", VER_1_20_1),
    DONUT("DonutSMP Crystal Optimizer", "donutsmp_crystal_optimizer:opt_out", VER_1_21),
    FLECKY("Flecky's Crystal Optimizer", "crystaloptimizersync:disable", VER_1_21_4),
    SHIKARU_LEGACY("Shikaru's Crystal Optimizer", "crystaloptimizer:server_opt_out", VER_1_21_11),
    // These channels have incompatible formats across mods or releases. Wait for identification.
    KIND("Kind's Crystal Optimizer", "kindscrystaloptimizer:opt_out"),
    JAY("Jays Crystal Optimizer", "crystaloptimizer:opt_out"),
    SHIKARU("Shikaru's Crystal Optimizer", "crystaloptimizer:opt_out");

    private final String displayName;
    private final String channel;
    private final int firstProtocol;
    private final int lastProtocol;

    Optimizer(String displayName, String channel) {
      this(displayName, channel, VER_INVALID);
    }

    Optimizer(String displayName, String channel, int firstProtocol) {
      this(displayName, channel, firstProtocol, Integer.MAX_VALUE);
    }

    Optimizer(String displayName, String channel, int firstProtocol, int lastProtocol) {
      this.displayName = displayName;
      this.channel = channel;
      this.firstProtocol = firstProtocol;
      this.lastProtocol = lastProtocol;
    }

    boolean sendOnJoin(int protocol) {
      return firstProtocol != VER_INVALID && protocol >= firstProtocol && protocol <= lastProtocol;
    }

    Packet optOut(int protocol) {
      MutablePayloadOutPacket packet = WirePackets.createPlayPacket(CUSTOM_PAYLOAD_OUT, protocol);
      packet.setTag(channel);
      // Shikaru's action 0 disables the optimizer, followed by an empty UTF-8 message.
      packet.setPayload(this == SHIKARU ? new byte[]{0, 0} : EMPTY);
      return packet;
    }
  }

  private static final Optimizer[] OPTIMIZERS = Optimizer.values();
  private static final EnumSet<Optimizer> IDENTIFIED_BY_REGISTRATION = EnumSet.of(Optimizer.MARLOW, Optimizer.G1AX, Optimizer.LINXFAX);

  public static final class State {
    private boolean joined;
    private boolean marlowVersionKnown;
    private String incompatibleMod;
    private boolean kicked;
    private final EnumSet<Optimizer> detected = EnumSet.noneOf(Optimizer.class);
    private final EnumSet<Optimizer> sent = EnumSet.noneOf(Optimizer.class);
    private final EnumSet<Optimizer> confirmed = EnumSet.noneOf(Optimizer.class);
    private final EnumMap<Optimizer, ScheduledFuture<?>> timeouts = new EnumMap<>(Optimizer.class);
  }

  @OnSend
  public void onJoin(User user, JoinGamePacket packet, PacketSendEvent event) {
    applyInPlay(user, event::addSendAfter);
  }

  @OnReceive
  public void onTeleportAccept(User user, TeleportAcceptPacket packet) {
    // The initial position acknowledgement also covers users associated after Join Game.
    if (!user.meta().connection().crystalOptimizers.joined) {
      applyInPlay(user, outgoing -> PacketSender.send(user, outgoing));
    }
  }

  @OnReceive
  public void onPayload(User user, PayloadInPacket packet) {
    State state = user.meta().connection().crystalOptimizers;
    if (state.kicked) {
      return;
    }
    switch (packet.tag()) {
      case "minecraft:mco":
        if (!state.confirmed.contains(Optimizer.MARLOW)) {
          state.incompatibleMod = Optimizer.MARLOW.displayName;
        }
        break;
      case "marlowcrystal:version":
        int major = majorVersion(packet);
        if (major < 1 || state.confirmed.contains(Optimizer.MARLOW)) {
          return;
        }
        if (major < 2 && requiresVersionTwo(user.protocolVersion())) {
          state.incompatibleMod = Optimizer.MARLOW.displayName;
        }
        state.marlowVersionKnown = true;
        state.detected.add(Optimizer.MARLOW);
        break;
      case "g1axcrystaloptimizer:version":
        if (majorVersion(packet) < 1) {
          return;
        }
        state.detected.add(Optimizer.G1AX);
        break;
      case "crystaloptimizer:version":
        // Jay and Shikaru share a channel, but their decoders are incompatible.
        if (majorVersion(packet) < 1 || state.detected.contains(Optimizer.SHIKARU)) {
          return;
        }
        state.detected.add(Optimizer.JAY);
        break;
      case "crystaloptimizer:join":
        if (packet.copyPayload().length != 0 || state.detected.contains(Optimizer.JAY)) {
          return;
        }
        state.detected.add(Optimizer.SHIKARU);
        break;
      case "kindscrystaloptimizer:version":
        if (majorVersion(packet) < 1) {
          return;
        }
        state.detected.add(Optimizer.KIND);
        break;
      case "kindscrystaloptimizer:handshake":
      case "kinds_crystal_optimizer:handshake":
        // Kind's 1.6.3 only supports disconnecting with a reason on its opt-out channel.
        if (packet.copyPayload().length != 0) {
          return;
        }
        state.incompatibleMod = Optimizer.KIND.displayName;
        break;
      case "marlowcrystal:opt_out_ack":
        acknowledge(user, packet, Optimizer.MARLOW);
        return;
      case "g1axcrystaloptimizer:opt_out_ack":
        acknowledge(user, packet, Optimizer.G1AX);
        return;
      case "linxfaxcrystal:opt_out_ack":
        acknowledge(user, packet, Optimizer.LINXFAX);
        return;
      case "kindscrystaloptimizer:opt_out_ack":
        acknowledge(user, packet, Optimizer.KIND);
        return;
      case "crystaloptimizer:opt_out_ack":
        acknowledge(user, packet, Optimizer.JAY);
        return;
      default:
        PayloadInPacket.ChannelRegistration change = packet.channelRegistration().orElse(null);
        if (change == null || !change.register()) {
          return;
        }
        if (change.names().contains("hcscr:imhere")) {
          state.incompatibleMod = "HCsCR";
        }
        for (Optimizer optimizer : IDENTIFIED_BY_REGISTRATION) {
          if (change.names().contains(optimizer.channel)) {
            state.detected.add(optimizer);
          }
        }
        if (state.incompatibleMod == null && state.detected.isEmpty()) {
          return;
        }
    }
    applyInPlay(user, outgoing -> PacketSender.send(user, outgoing));
  }

  private void applyInPlay(User user, Consumer<Packet> send) {
    State state = user.meta().connection().crystalOptimizers;
    if (state.kicked || !user.binding().isActivePlayConnection()) {
      return;
    }
    if (state.incompatibleMod != null) {
      kick(user, state.incompatibleMod);
      return;
    }
    int protocol = user.protocolVersion();
    if (protocol < VER_1_13) {
      // Namespaced opt-outs exceed the legacy 20-character channel limit.
      if (!state.detected.isEmpty()) {
        kick(user, state.detected.iterator().next().displayName);
      }
      return;
    }
    boolean joining = !state.joined;
    state.joined = true;
    for (Optimizer optimizer : OPTIMIZERS) {
      boolean detected = state.detected.contains(optimizer);
      boolean sendOnJoin = joining && optimizer.sendOnJoin(protocol);
      if ((!detected && !sendOnJoin) || state.confirmed.contains(optimizer)) {
        continue;
      }
      boolean waitingForVersion = optimizer == Optimizer.MARLOW && requiresVersionTwo(protocol) && !state.marlowVersionKnown;
      if (!waitingForVersion && state.sent.add(optimizer)) {
        send.accept(optimizer.optOut(protocol));
        // Give a full response window when we had to wait for a compatible version.
        cancelTimeout(state, optimizer);
      }
      if (detected && optimizer != Optimizer.SHIKARU && !state.timeouts.containsKey(optimizer)) {
        state.timeouts.put(optimizer, user.binding().eventLoop().schedule(() -> {
          state.timeouts.remove(optimizer);
          if (user.binding().isActivePlayConnection()) {
            kick(user, optimizer.displayName);
          }
        }, RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS));
      }
    }
  }

  private boolean requiresVersionTwo(int protocol) {
    // Marlow's older builds crash on opt-out on Minecraft 1.21.2 through 1.21.4.
    return protocol >= VER_1_21_2 && protocol <= VER_1_21_4;
  }

  private void cancelTimeout(State state, Optimizer optimizer) {
    ScheduledFuture<?> timeout = state.timeouts.remove(optimizer);
    if (timeout != null) {
      timeout.cancel(false);
    }
  }

  private void acknowledge(User user, PayloadInPacket packet, Optimizer optimizer) {
    State state = user.meta().connection().crystalOptimizers;
    if (!state.sent.contains(optimizer) || !user.binding().isActivePlayConnection()
      || packet.copyPayload().length != 0 || !state.confirmed.add(optimizer)) {
      return;
    }
    cancelTimeout(state, optimizer);
    // Initial client settings can arrive after the acknowledgement.
    user.binding().eventLoop().schedule(() -> {
      if (!state.kicked && user.binding().isActivePlayConnection()) {
        PacketSender.send(user, warning(user, optimizer.displayName));
      }
    }, 1, TimeUnit.SECONDS);
  }

  private void kick(User user, String mod) {
    State state = user.meta().connection().crystalOptimizers;
    if (state.kicked) {
      return;
    }
    state.kicked = true;
    for (ScheduledFuture<?> timeout : state.timeouts.values()) {
      timeout.cancel(false);
    }
    state.timeouts.clear();
    // Finish dispatching Join Game before writing a play disconnect and closing the channel.
    user.binding().eventLoop().execute(() -> {
      if (user.binding().isActivePlayConnection()) {
        MutableDisconnectPacket packet = WirePackets.createPlayPacket(DISCONNECT, user.protocolVersion());
        packet.setReasonText(user.translation("kick.crystalOptimizer", mod));
        PacketSender.sendSilently(user, packet).addListener(ChannelFutureListener.CLOSE);
      }
    });
  }

  private Packet warning(User user, String mod) {
    int protocol = user.protocolVersion();
    Packet packet = WirePackets.createPlayPacket(protocol >= VER_1_19 ? SYSTEM_CHAT : CHAT_OUT, protocol);
    MutableOutboundChat chat = (MutableOutboundChat) packet;
    chat.setChannel(OutboundChat.Channel.SYSTEM);
    chat.setMessage(ChatComponent.legacy(user.translation("notice.crystalOptimizer", mod)));
    return packet;
  }

  private int majorVersion(PayloadInPacket packet) {
    ByteBuf input = Unpooled.wrappedBuffer(packet.copyPayload());
    try {
      int major = VARINT.decode(input);
      int minor = VARINT.decode(input);
      int patch = VARINT.decode(input);
      int snapshot = input.readUnsignedByte();
      // Marlow's newer announcements append fields after the version.
      if (input.isReadable() && !"marlowcrystal:version".equals(packet.tag())) {
        return 0;
      }
      return minor >= 0 && patch >= 0 && snapshot <= 1 ? major : 0;
    } catch (RuntimeException malformed) {
      return 0;
    } finally {
      input.release();
    }
  }
}

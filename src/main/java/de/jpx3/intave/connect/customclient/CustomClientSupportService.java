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

package de.jpx3.intave.connect.customclient;

import com.google.gson.JsonParser;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.config.ConfigSection;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.immutable.JoinGamePacket;
import de.jpx3.intave.packet.contract.immutable.PayloadInPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePayloadOutPacket;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.nio.charset.StandardCharsets;

import static de.jpx3.intave.packet.CancellationPolicy.DONT_RECEIVE_CANCELLED;
import static de.jpx3.intave.packet.contract.PacketType.Server.CUSTOM_PAYLOAD_OUT;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;

public final class CustomClientSupportService extends Module {
  private static final JsonParser jsonParser = new JsonParser();
  private static final String MINECRAFT_CHANNEL = "minecraft:intave";
  private static final String CUSTOM_CLIENT_CHANNEL = "intave:customclient";
  private static final String LABYMOD_CHANNEL = "labymod3:main";
  private static final String BADLION_CHANNEL = "badlion:modapi";
  private static final byte[] ACKNOWLEDGEMENT = LabyModChannelHelper.getBytesToSend("clientconfig", "received");
  private static final byte[] BLOCKBUILD_PERMISSION = LabyModChannelHelper.getBytesToSend("PERMISSIONS", "{\"BLOCKBUILD\":false}");
  private static final byte[] BADLION_BLOCK_HIT_RESTRICTION = ("{\"modsDisallowed\":{\"Animations\":{\"disabled\":false,"
    + "\"extra_data\":{\"blockHit\":{\"disabled\":true}}}}}").getBytes(StandardCharsets.UTF_8);
  private final boolean disableLabyModBlockbuild;
  private final boolean disableBadlionBlockHit;

  public CustomClientSupportService(IntavePlugin plugin) {
    this(plugin.settings());
  }

  CustomClientSupportService(ConfigSection settings) {
    disableLabyModBlockbuild = settings.getBoolean("compatibility.disable-labymod-blockbuild", true);
    disableBadlionBlockHit = settings.getBoolean("compatibility.disable-badlion-blockhit", true);
  }

  @OnSend(cancellationPolicy = DONT_RECEIVE_CANCELLED)
  public void onJoin(User user, JoinGamePacket packet, PacketSendEvent event) {
    if (disableBadlionBlockHit && user.protocolVersion() == VER_1_8 && user.binding().isActivePlayConnection()) {
      event.addSendAfter(payloadPacket(user, BADLION_CHANNEL, BADLION_BLOCK_HIT_RESTRICTION));
    }
  }

  @OnReceive
  public void receivePayloadPacket(User user, PayloadInPacket packet) {
    String tag = packet.tag();
    if (disableLabyModBlockbuild && LABYMOD_CHANNEL.equals(tag)) {
      if (user.protocolVersion() != VER_1_8 || !user.binding().isActivePlayConnection()) {
        return;
      }
      ConnectionMetadata connection = user.meta().connection();
      if (!connection.labyModBlockbuildPermissionSent && LabyModChannelHelper.isInfo(packet.copyPayload())) {
        connection.labyModBlockbuildPermissionSent = true;
        sendPayload(user, LABYMOD_CHANNEL, BLOCKBUILD_PERMISSION);
      }
      return;
    }
    if (!"intave".equalsIgnoreCase(tag) && !MINECRAFT_CHANNEL.equalsIgnoreCase(tag)) {
      return;
    }
    if (!user.binding().isActivePlayConnection()) {
      return;
    }
    CustomClientSupportConfig config;
    ByteBuf bytes = Unpooled.wrappedBuffer(packet.copyPayload());
    try {
      String messageKey = LabyModChannelHelper.readString(bytes, 100);
      if (!messageKey.equalsIgnoreCase("clientconfig")) {
        return;
      }
      String messageContent = LabyModChannelHelper.readString(bytes, 32767);
      config = CustomClientSupportConfig.createFrom(jsonParser.parse(messageContent));
    } catch (RuntimeException invalidPayload) {
      user.kick("Invalid Intave client support payload packet");
      return;
    } finally {
      bytes.release();
    }
    user.setCustomClientSupport(config);
    ConnectionMetadata connectionData = user.meta().connection();
    long now = System.currentTimeMillis();
    if (now - connectionData.lastCCCInfoMessageSent > 4000) {
      IntaveLogger.logger().info(user.name() + " has sent a custom client configuration (client has special Intave support)");
      connectionData.lastCCCInfoMessageSent = now;
    }
    sendPayload(user, MINECRAFT_CHANNEL, ACKNOWLEDGEMENT);
    sendPayload(user, CUSTOM_CLIENT_CHANNEL, ACKNOWLEDGEMENT);
  }

  private void sendPayload(User user, String channel, byte[] payload) {
    PacketSender.send(user, payloadPacket(user, channel, payload));
  }

  private MutablePayloadOutPacket payloadPacket(User user, String channel, byte[] payload) {
    MutablePayloadOutPacket packet = WirePackets.createPlayPacket(CUSTOM_PAYLOAD_OUT, user.protocolVersion());
    packet.setTag(channel);
    packet.setPayload(payload);
    return packet;
  }
}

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

package de.jpx3.intave.adapter;

import com.google.common.collect.Lists;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.adapter.viaversion.*;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.reflect.PlayerChannel;
import de.jpx3.intave.version.ServerProtocolVersion;
import io.netty.channel.Channel;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Created by Jpx3 on 27.07.2018.
 */

public final class ViaVersionAdapter {
  private static final List<ViaVersionAccess> available = Lists.newArrayList();

  static {
    available.add(new ViaVersion2Access());
    available.add(new ViaVersion3Access());
    available.add(new ViaVersion4Access());
    available.add(new ViaVersion5Access());
  }

  private static ViaVersionAccess access;

  public static void setup() {
    PluginManager pluginManager = Bukkit.getServer().getPluginManager();
    Plugin viaVersion = pluginManager.getPlugin("ViaVersion");
    if (viaVersion == null) {
      return;
    }
    String version = viaVersion.getDescription().getVersion();
    ViaVersionAccess found = null;
    for (ViaVersionAccess viaVersionAccess : available) {
      if (viaVersionAccess.available(version)) {
        found = viaVersionAccess;
        break;
      }
    }
    access = found;
    available.clear();
    if (access != null) {
      access.setup();
    } else {
      IntaveLogger.logger().error("Unknown ViaVersion version, using backup linkage (ViaVersion version: " + version + ")");
      access = new ViaVersion5Access();
      access.setup();
    }
  }

  public static void patchConfiguration() {
    if (foundLinkage()) {
      access.patchConfiguration();
    }
  }

  public static boolean ignoreBlocking(Player player) {
    return foundLinkage() && access.ignoreBlocking(player);
  }

  public static int protocolVersionOf(Player player) {
    if (foundLinkage()) {
      return access.protocolVersionOf(player);
    }
    if (player.hasMetadata("intave.testplayer.protocolversion")) {
      return player.getMetadata("intave.testplayer.protocolversion").get(0).asInt();
    }
    return nativeProtocolVersion(PlayerChannel.findChannel(player));
  }

  static int nativeProtocolVersion(@Nullable Channel channel) {
    if (channel != null) {
      try {
        int protocol = Binding.of(channel).protocolVersion();
        if (protocol > 0) return protocol;
      } catch (IllegalStateException noBinding) {
        // A player already online when Intave starts has no captured handshake.
      }
    }
    return ServerProtocolVersion.current();
  }

  public static void decrementReceivedPackets(Player player, int amount) {
    if (foundLinkage()) {
      access.decrementReceivedPackets(player, amount);
    }
  }

  public static boolean foundLinkage() {
    return access != null;
  }

  public static String version() {
    return access != null ? access.version() : "unknown";
  }

  public static boolean serverSideBlockConnections() {
    return !foundLinkage() || access.serverSideBlockConnections();
  }
}

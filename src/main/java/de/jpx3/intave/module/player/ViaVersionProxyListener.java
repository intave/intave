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

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.packet.contract.immutable.PayloadInPacket;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import org.bukkit.entity.Player;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

public final class ViaVersionProxyListener extends Module {
  private static final String PROXY_FIX = "Remove ViaVersion from the proxy and install it on each backend server running Intave. Restart the proxy and the backend servers.";
  private final Consumer<String> logError;

  public ViaVersionProxyListener(IntavePlugin plugin) {
    this(plugin.logger()::error);
  }

  ViaVersionProxyListener(Consumer<String> logError) {
    this.logError = logError;
  }

  @OnReceive
  public void receiveProxyDetails(User user, PayloadInPacket packet) {
    if (!"vv:proxy_details".equals(packet.tag())) {
      return;
    }
    ConnectionMetadata connection = user.meta().connection();
    if (connection.reportedViaVersionProxy || !isPlayerDetails(packet.copyPayload())) {
      return;
    }
    connection.reportedViaVersionProxy = true;
    logError.accept("VIAVERSION PROXY CONFIGURATION: " + user.name() + "'s connection reported ViaVersion on the proxy.");
    logError.accept(PROXY_FIX);
    Synchronizer.synchronize(user, () -> {
      Player player = user.player();
      if (player.isOnline()) {
        player.kickPlayer(canSeeProxyDetails(player)
          ? "Intave disconnected you because your connection reported ViaVersion on the proxy. " + PROXY_FIX
          : "Connection closed.");
      }
    });
  }

  private static boolean canSeeProxyDetails(Player player) {
    return player.isOp() || player.hasPermission("intave.command") || player.getEffectivePermissions().stream()
      .anyMatch(permission -> permission.getValue() && permission.getPermission().startsWith("intave."));
  }

  private static boolean isPlayerDetails(byte[] payload) {
    try (JsonReader reader = new JsonReader(new InputStreamReader(new ByteArrayInputStream(payload), StandardCharsets.UTF_8.newDecoder()))) {
      boolean supportedSpec = false;
      boolean hasPlatform = false;
      boolean hasProtocol = false;
      reader.beginObject();
      while (reader.hasNext()) {
        switch (reader.nextName()) {
          case "specVersion":
            if (reader.peek() != JsonToken.NUMBER) return false;
            supportedSpec = reader.nextInt() == 1;
            break;
          case "platformName":
            if (reader.peek() != JsonToken.STRING) return false;
            hasPlatform = !reader.nextString().trim().isEmpty();
            break;
          case "version":
            if (reader.peek() != JsonToken.NUMBER) return false;
            reader.nextInt();
            hasProtocol = true;
            break;
          default:
            reader.skipValue();
        }
      }
      reader.endObject();
      return supportedSpec && hasPlatform && hasProtocol && reader.peek() == JsonToken.END_DOCUMENT;
    } catch (IOException | IllegalStateException | NumberFormatException malformedReport) {
      return false;
    }
  }
}

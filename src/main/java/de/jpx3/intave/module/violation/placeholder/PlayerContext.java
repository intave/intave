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

package de.jpx3.intave.module.violation.placeholder;

import com.google.common.collect.ImmutableMap;
import org.bukkit.entity.Player;

import java.net.InetAddress;
import java.util.Map;
import java.util.UUID;

public final class PlayerContext implements PlaceholderContext {
  private final String playerName;
  private final UUID uuid;
  private final InetAddress address;

  public PlayerContext(String playerName, UUID uuid, InetAddress address) {
    this.playerName = playerName;
    this.uuid = uuid;
    this.address = address;
  }

  @Override
  public Map<String, String> replacements() {
    String name = String.valueOf(playerName);
    String ip = address.getHostAddress();
    return ImmutableMap.<String, String>builder()
      .put("name", name)
      .put("player", name)
      .put("playername", name)
      .put("uuid", String.valueOf(uuid))
      .put("ip", ip)
      .put("address", ip)
      .build();
  }

  public static PlayerContext empty() {
    return new PlayerContext("", new UUID(0, 0), InetAddress.getLoopbackAddress());
  }

  public static PlayerContext of(Player player) {
    return new PlayerContext(player.getName(), player.getUniqueId(), player.getAddress().getAddress());
  }
}

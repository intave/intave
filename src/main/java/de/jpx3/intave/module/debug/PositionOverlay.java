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

package de.jpx3.intave.module.debug;

import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityPositionWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.player.ActionBar;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.ChatColor;

import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.math.MathHelper.formatDouble;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_19_4;

final class PositionOverlay implements DebugOverlay.Ticking {
  private Position pendingIntave;
  private Position sampledServer;
  private volatile boolean readingServer;
  private int ticksUntilSample;
  private int entityId;
  private Position anchor;
  private String displayedText;

  @Override
  public IntStream entityIds() {
    return anchor == null ? IntStream.empty() : IntStream.of(entityId);
  }

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    int protocol = user.protocolVersion();
    MovementMetadata movement = user.meta().movement();
    Position tracked = movement.position();
    boolean panel = protocol >= VER_1_19_4;
    Position eyes = panel ? tracked.add(0, movement.eyeHeight(), 0) : null;
    if (anchor != null && !anchor.equals(eyes)) {
      PacketSender.sendSilently(user, EntityPositionWirePacket.teleport(protocol, entityId, eyes));
      anchor = eyes;
    }

    if (--ticksUntilSample <= 0 && pendingIntave == null) {
      ticksUntilSample = panel ? 4 : 8;
      sample(user, tracked);
    }
    if (readingServer || pendingIntave == null) return;
    Position intave = pendingIntave;
    pendingIntave = null;
    Position server = sampledServer;
    if (server == null) return;

    String gap = formatDouble(intave.distance(server), 3) + " blocks";
    if (!panel) {
      ActionBar.sendActionBar(user, ChatColor.AQUA + "Intave Y " + ChatColor.WHITE + formatDouble(intave.getY(), 3)
        + ChatColor.GOLD + "   Server Y " + ChatColor.WHITE + formatDouble(server.getY(), 3)
        + ChatColor.GRAY + "   Gap " + ChatColor.WHITE + gap);
      return;
    }
    InspectionText text = new InspectionText(protocol);
    text.line(null, "Position", "white");
    text.append("    X / Y / Z", "gray");
    text.line(null, "Intave   ", "aqua");
    text.append(intave.format(3), "white");
    text.line(null, "Server   ", "gold");
    text.append(server.format(3), "white");
    Position offset = intave.add(-server.getX(), -server.getY(), -server.getZ());
    text.reading("Offset", offset.format(3));
    text.reading("Gap", gap);
    ChatComponent content = text.component();
    if (anchor == null) {
      entityId = allocate.applyAsInt(1);
      anchor = eyes;
      PacketSender.sendSilently(user, EntitySpawnWirePacket.textDisplay(protocol, entityId, UUID.randomUUID(), eyes));
      PacketSender.sendSilently(user, EntityMetadataWirePacket.billboardPanel(protocol, entityId, content,
        0f, 0.6f, -PANEL_DEPTH, 0.25f, true));
    } else if (!content.json().equals(displayedText)) {
      PacketSender.sendSilently(user, EntityMetadataWirePacket.textDisplayContent(protocol, entityId, content));
    }
    displayedText = content.json();
  }

  private void sample(User user, Position tracked) {
    pendingIntave = tracked;
    sampledServer = null;
    readingServer = true;
    Synchronizer.synchronize(user, () -> {
      try {
        sampledServer = Position.of(user.player().getLocation());
      } finally {
        // Publish the matching Bukkit reading to the connection's event loop.
        readingServer = false;
      }
    });
  }
}

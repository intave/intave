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

import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityPositionWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import de.jpx3.intave.user.meta.ConnectionMetadata.ClientChunkState;
import de.jpx3.intave.user.meta.MovementMetadata;

import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_19_4;

final class ChunkMapOverlay implements DebugOverlay.Ticking {
  private static final int RADIUS = 16, SIDE = 2 * RADIUS + 1;
  private static final int CENTER = RADIUS * SIDE + RADIUS;

  // These four glyphs have the same advance in the vanilla font, so mixed rows stay aligned.
  private enum Tile {
    LOADED('█', "Loaded", "#59D8AA"),
    PENDING('▄', "Pending", "#FFBC55"),
    UNLOADED('▐', "Unloaded", "#627488"),
    PLAYER('┼', "You", "white");

    final char glyph;
    final String label, color;

    Tile(char glyph, String label, String color) {
      this.glyph = glyph;
      this.label = label;
      this.color = color;
    }

    static Tile of(ClientChunkState state) {
      switch (state) {
        case LOADED: return LOADED;
        case PENDING: return PENDING;
        case UNLOADED: return UNLOADED;
        default: throw new AssertionError(state);
      }
    }
  }

  private final Tile[] cells = new Tile[SIDE * SIDE];
  private final ChunkBorders borders = new ChunkBorders();
  private Position anchor;
  private int mapId;
  private String location;

  @Override
  public IntStream entityIds() {
    return IntStream.concat(panelIds(), borders.entityIds());
  }

  private IntStream panelIds() {
    return anchor == null ? IntStream.empty() : IntStream.of(mapId, mapId + 1);
  }

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    int protocol = user.protocolVersion();
    if (protocol < VER_1_19_4) return;
    MovementMetadata movement = user.meta().movement();
    Position position = movement.position();
    Position eyes = position.add(0, movement.eyeHeight(), 0);
    boolean first = anchor == null;
    if (first) {
      mapId = allocate.applyAsInt(2);
      anchor = eyes;
    } else if (!eyes.equals(anchor)) {
      anchor = eyes;
      panelIds().forEach(id -> PacketSender.sendSilently(user, EntityPositionWirePacket.teleport(protocol, id, eyes)));
    }

    int chunkX = position.chunkX(), chunkZ = position.chunkZ();
    if (sample(user.meta().connection(), chunkX, chunkZ)) {
      panel(user, mapId, grid(protocol), -0.225f, 0.15f, first);
    }
    String nextLocation = "Chunk " + chunkX + ", " + chunkZ + "   " + cells[CENTER].label
      + "\nLocal " + (position.getBlockX() & 15) + ", " + (position.getBlockZ() & 15)
      + "   Facing " + Direction.fromAngle(movement.rotationYaw()).getName();
    if (!nextLocation.equals(location)) {
      location = nextLocation;
      InspectionText legend = new InspectionText(protocol);
      legend.line(null, location, "white");
      legend.line(null, Tile.PLAYER.glyph + " " + Tile.PLAYER.label, Tile.PLAYER.color);
      for (Tile tile : new Tile[]{Tile.LOADED, Tile.PENDING, Tile.UNLOADED}) {
        legend.append("   " + tile.glyph + " " + tile.label, tile.color);
      }
      panel(user, mapId + 1, legend.component(), -0.425f, 0.2375f, first);
    }
    borders.update(user, position, allocate, destroy);
  }

  private boolean sample(ConnectionMetadata connection, int chunkX, int chunkZ) {
    boolean changed = false;
    int i = 0;
    for (int z = -RADIUS; z <= RADIUS; z++) {
      for (int x = -RADIUS; x <= RADIUS; x++, i++) {
        Tile tile = Tile.of(connection.clientChunkState(chunkX + x, chunkZ + z));
        if (tile != cells[i]) {
          cells[i] = tile;
          changed = true;
        }
      }
    }
    return changed;
  }

  private ChatComponent grid(int protocol) {
    InspectionText text = new InspectionText(protocol);
    text.line(null, "Client chunks    ↑ North", "white");
    // Adjacent cells share a text component. A solid region costs one color span.
    StringBuilder run = new StringBuilder("\n");
    Tile previous = Tile.PLAYER;
    for (int i = 0; i < cells.length; i++) {
      Tile tile = i == CENTER ? Tile.PLAYER : cells[i];
      if (i > 0 && i % SIDE == 0) run.append('\n');
      if (tile != previous) {
        text.append(run.toString(), previous.color);
        run.setLength(0);
        previous = tile;
      }
      run.append(tile.glyph);
    }
    text.append(run.toString(), previous.color);
    return text.component();
  }

  private void panel(User user, int id, ChatComponent text, float bottom, float scale, boolean first) {
    int protocol = user.protocolVersion();
    if (first) {
      PacketSender.sendSilently(user, EntitySpawnWirePacket.textDisplay(protocol, id, UUID.randomUUID(), anchor));
      PacketSender.sendSilently(user, EntityMetadataWirePacket.billboardPanel(protocol, id, text,
        0.85f, bottom, -PANEL_DEPTH, scale));
    } else {
      PacketSender.sendSilently(user, EntityMetadataWirePacket.textDisplayContent(protocol, id, text));
    }
  }
}

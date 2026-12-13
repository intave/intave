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

import de.jpx3.intave.block.state.BlockStates;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.WorldHeight;

import java.util.Collections;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

final class ChunkBorders implements DebugOverlay {
  private static final MinecraftKey CHUNK_MATERIAL = MinecraftKey.withDefaultNamespace("cyan_concrete");
  private static final MinecraftKey SECTION_MATERIAL = MinecraftKey.withDefaultNamespace("gold_block");
  private DebugWireframe chunk;
  private DebugWireframe section;
  private Position center;
  private WorldHeight.Bounds bounds;

  @Override
  public IntStream entityIds() {
    return IntStream.concat(chunk == null ? IntStream.empty() : chunk.entityIds(),
      section == null ? IntStream.empty() : section.entityIds());
  }

  void update(User user, Position position, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    int blockY = position.getBlockY();
    Position next = Position.of((position.chunkX() << 4) + 8, (blockY & ~15) + 8, (position.chunkZ() << 4) + 8);
    WorldHeight.Bounds height = WorldHeight.bounds(user.player().getWorld());
    boolean inside = height.contains(blockY);
    if (next.equals(center) && bounds == height && inside == (section != null)) return;
    center = next;
    bounds = height;

    int protocol = user.protocolVersion();
    Consumer<Packet> send = packet -> PacketSender.sendSilently(user, packet);
    double bottom = height.minimum - center.getY(), top = height.maximumExclusive - center.getY();
    if (chunk == null) chunk = new DebugWireframe(allocate.applyAsInt(DebugWireframe.EDGE_COUNT), false, 1f / 16);
    int cyan = BlockStates.stateOf(protocol, CHUNK_MATERIAL, Collections.emptyMap()).id();
    chunk.updateAt(protocol, cyan, center, new BoundingBox(-8, bottom, -8, 8, top, 8), send);

    if (inside) {
      // The wider section edges cover the chunk edges where the two outlines coincide.
      if (section == null) section = new DebugWireframe(allocate.applyAsInt(DebugWireframe.EDGE_COUNT), false, 1f / 8);
      int gold = BlockStates.stateOf(protocol, SECTION_MATERIAL, Collections.emptyMap()).id();
      section.updateAt(protocol, gold, center, new BoundingBox(-8, Math.max(bottom, -8), -8, 8, Math.min(top, 8), 8), send);
    } else if (section != null) {
      destroy.accept(section.entityIds().toArray());
      section = null;
    }
  }
}

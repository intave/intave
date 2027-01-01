/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.module.debug;

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;
import de.jpx3.intave.world.WorldBounds;
import de.jpx3.intave.world.section.Section;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.module.debug.NearbyBlocksOverlay.RADIUS;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_19_4;

final class PrivateBlocksOverlay implements DebugOverlay.Ticking {
  private static final double HALF_WIDTH = 1.0 / 128;
  private final Map<BoundingBox, Integer> displays = new HashMap<>();
  private BlockPosition previousCenter;
  private long previousRevision;
  private int ticksUntilParticles;

  @Override
  public IntStream entityIds() {
    return displays.values().stream().mapToInt(Integer::intValue);
  }

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    int protocol = user.protocolVersion();
    World.Client world = user.world();
    BlockPosition center = user.meta().movement().position().toBlockPosition();
    if (protocol < VER_1_19_4) {
      if (ticksUntilParticles-- > 0) {
        return;
      }
      ticksUntilParticles = 3;
    } else if (center.equals(previousCenter) && previousRevision == world.terrainRevision()) {
      return;
    }
    previousCenter = center;
    previousRevision = world.terrainRevision();

    Set<BlockPosition> xEdges = new HashSet<>();
    Set<BlockPosition> yEdges = new HashSet<>();
    Set<BlockPosition> zEdges = new HashSet<>();
    WorldBounds height = world.heightBounds();
    int minY = Math.max(center.getY() - RADIUS, height.minimum);
    int maxY = Math.min(center.getY() + RADIUS, height.maximumExclusive - 1);
    for (int x = center.getX() - RADIUS; x <= center.getX() + RADIUS; x++) {
      for (int y = minY; y <= maxY; y++) {
        for (int z = center.getZ() - RADIUS; z <= center.getZ() + RADIUS; z++) {
          Section section = world.sectionAt(x >> 4, y >> 4, z >> 4);
          if (section == null || !section.hasPrivateLayer(y & 15)) {
            continue;
          }
          if (protocol < VER_1_19_4) {
            DebugBoxRenderer.particles(user, new BoundingBox(x, y, z, x + 1, y + 1, z + 1));
            continue;
          }
          for (int a = 0; a <= 1; a++) {
            for (int b = 0; b <= 1; b++) {
              xEdges.add(new BlockPosition(x, y + a, z + b));
              yEdges.add(new BlockPosition(x + a, y, z + b));
              zEdges.add(new BlockPosition(x + a, y + b, z));
            }
          }
        }
      }
    }
    if (protocol < VER_1_19_4) {
      return;
    }

    Set<BoundingBox> lines = new HashSet<>();
    addLines(lines, xEdges, Direction.EAST);
    addLines(lines, yEdges, Direction.UP);
    addLines(lines, zEdges, Direction.SOUTH);
    IntStream.Builder retired = IntStream.builder();
    displays.entrySet().removeIf(entry -> {
      if (lines.remove(entry.getKey())) {
        return false;
      }
      retired.add(entry.getValue());
      return true;
    });
    destroy.accept(retired.build().toArray());
    int stateId = Blocks.forProtocol(protocol).defaultStateId(Material.MAGENTA_CONCRETE);
    for (BoundingBox line : lines) {
      int id = allocate.applyAsInt(1);
      displays.put(line, id);
      Position origin = Position.of(line.minX, line.minY, line.minZ);
      PacketSender.sendSilently(user, EntitySpawnWirePacket.blockDisplay(protocol, id, UUID.randomUUID(), origin));
      PacketSender.sendSilently(user, EntityMetadataWirePacket.blockDisplay(protocol, id, stateId,
        (float) line.sizeX(), (float) line.sizeY(), (float) line.sizeZ()));
    }
  }

  // A continuous row needs one display. The perpendicular lines still mark every block boundary.
  private void addLines(Set<BoundingBox> lines, Set<BlockPosition> edges, Direction direction) {
    for (BlockPosition start : edges) {
      if (edges.contains(start.offset(direction.getOpposite()))) {
        continue;
      }
      BlockPosition end = start.offset(direction);
      while (edges.contains(end)) {
        end = end.offset(direction);
      }
      lines.add(new BoundingBox(start.x(), start.y(), start.z(), end.x(), end.y(), end.z()).grow(HALF_WIDTH));
    }
  }
}

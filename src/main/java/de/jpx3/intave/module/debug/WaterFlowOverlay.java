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

import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.fluid.FluidFlow;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.state.BlockStates;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.WorldHeight;
import org.bukkit.World;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_19_4;

/** One viewer's markers, accessed on the connection event loop. */
final class WaterFlowOverlay implements DebugOverlay.Ticking {
  private static final MinecraftKey MATERIAL = MinecraftKey.withDefaultNamespace("cyan_concrete");
  private static final int RADIUS = 4;
  private static final int MAX_MARKERS = 32;
  private static final long REFRESH_INTERVAL = TimeUnit.MILLISECONDS.toNanos(200);
  private static final List<BlockPosition> OFFSETS = nearbyOffsets();

  private final Map<BlockPosition, WaterFlowMarker> markers = new HashMap<>();
  private long lastRefresh = System.nanoTime() - REFRESH_INTERVAL;

  private static List<BlockPosition> nearbyOffsets() {
    List<BlockPosition> offsets = new ArrayList<>();
    for (int x = -RADIUS; x <= RADIUS; x++) {
      for (int y = -2; y <= 2; y++) {
        for (int z = -RADIUS; z <= RADIUS; z++) {
          if (x * x + y * y + z * z <= RADIUS * RADIUS) offsets.add(new BlockPosition(x, y, z));
        }
      }
    }
    offsets.sort(Comparator.comparingDouble(RawVector3d::lengthSqr));
    return offsets;
  }

  @Override
  public IntStream entityIds() {
    return markers.values().stream().flatMapToInt(WaterFlowMarker::entityIds);
  }

  @Override
  public void update(User user, IntUnaryOperator allocateIds, Consumer<int[]> destroy) {
    long now = System.nanoTime();
    if (now - lastRefresh < REFRESH_INTERVAL) return;
    lastRefresh = now;
    World world = user.player().getWorld();
    BlockPosition center = user.meta().movement().position().toBlockPosition();
    FluidFlow flow = Fluids.suitableFluidflowFor(user);
    boolean displays = user.protocolVersion() >= VER_1_19_4;
    int stateId = displays ? BlockStates.stateOf(user.protocolVersion(), MATERIAL, Collections.emptyMap()).id() : 0;
    Set<BlockPosition> stale = new HashSet<>(markers.keySet());
    IntStream.Builder removed = IntStream.builder();
    int count = 0;
    for (BlockPosition offset : OFFSETS) {
      BlockPosition pos = center.add(offset);
      int x = pos.getX(), y = pos.getY(), z = pos.getZ();
      if (!WorldHeight.contains(world, y) || !VolatileBlockAccess.isInLoadedChunk(world, x, z)) continue;
      Fluid fluid = VolatileBlockAccess.fluidAccess(user, world, x, y, z);
      if (!fluid.isOfWater()) continue;
      stale.remove(pos);
      WaterFlowMarker marker = markers.computeIfAbsent(pos, key -> new WaterFlowMarker(key, displays ? allocateIds.applyAsInt(WaterFlowMarker.MAX_PARTS) : 0));
      marker.update(user, stateId, fluid.height(), flow.pushMotionAt(user, x, y, z), removed);
      if (++count == MAX_MARKERS) break;
    }
    for (BlockPosition pos : stale) markers.remove(pos).entityIds().forEach(removed);
    destroy.accept(removed.build().toArray());
  }
}

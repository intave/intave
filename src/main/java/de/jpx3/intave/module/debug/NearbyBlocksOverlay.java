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
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.WorldBounds;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.version.ProtocolVersions.VER_1_19_4;

final class NearbyBlocksOverlay implements DebugOverlay.Ticking {
  static final int RADIUS = 3;
  private final WireframeOverlay frames = new WireframeOverlay(true);
  private List<BoundingBox> previous = Collections.emptyList();
  private Map<BoundingBox, BoundingBox> merged = Collections.emptyMap();
  private int ticksUntilSample;

  @Override
  public IntStream entityIds() {
    return frames.entityIds();
  }

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    if (ticksUntilSample-- > 0) {
      return;
    }
    boolean displays = user.protocolVersion() >= VER_1_19_4;
    ticksUntilSample = displays ? 1 : 3;
    BlockPosition center = user.meta().movement().position().toBlockPosition();
    BlockView blocks = user.blocks();
    WorldBounds height = blocks.heightBounds();
    int minY = Math.max(center.getY() - RADIUS, height.minimum);
    int maxY = Math.min(center.getY() + RADIUS, height.maximumExclusive - 1);
    List<BoundingBox> boxes = new ArrayList<>();
    for (int x = center.getX() - RADIUS; x <= center.getX() + RADIUS; x++) {
      for (int y = minY; y <= maxY; y++) {
        for (int z = center.getZ() - RADIUS; z <= center.getZ() + RADIUS; z++) {
          BlockState state = blocks.stateAt(x, y, z);
          if (state.isAir()) {
            continue;
          }
          BlockShape shape = blocks.playerCollisionShapeAt(state, x, y, z);
          if (!shape.isEmpty()) {
            boxes.addAll(shape.elementaryBoxes());
          }
        }
      }
    }

    if (!boxes.equals(previous)) {
      merged = DebugBoxRenderer.mergedCollisionBoxes(boxes);
      previous = boxes;
      if (displays) {
        int stateId = Blocks.forProtocol(user.protocolVersion()).defaultStateId(DebugBoxRenderer.COLLISION);
        frames.update(user, stateId, merged, allocate, destroy);
      }
    }
    if (!displays) {
      merged.values().forEach(box -> DebugBoxRenderer.particles(user, box));
    }
  }
}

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

import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.wire.payload.WorldParticlesWirePacket;
import de.jpx3.intave.player.ActionBar;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.world.ClientChunkState;
import de.jpx3.intave.world.World;
import de.jpx3.intave.world.section.Section;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.version.ProtocolVersions.VER_1_17;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_19_4;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;

final class BlockCheck implements DebugOverlay {
  private static final int PARTICLE_REFRESH_TICKS = 5;
  private final ShapeLayer collisions = new ShapeLayer(Material.ORANGE_CONCRETE, 1f / 64);
  private final ShapeLayer outlines = new ShapeLayer(Material.CYAN_CONCRETE, 1f / 96);
  private final BlockRegistry registry;
  private final BlockPosition anchor;
  private final long epoch;
  private final Position labelPosition;
  private InspectionLabel label;
  private Set<Position> particleCorners;
  private String readout;
  private int ticksUntilRefresh;
  private final int interval;
  private final int variantInterval;
  private Material previousMaterial;
  private int nextStateId;
  private int ticksRemaining;

  BlockCheck(User user, int startId, int interval) {
    registry = Blocks.forProtocol(user.protocolVersion());
    epoch = user.world().epoch();
    nextStateId = startId;
    this.interval = interval;
    variantInterval = Math.max(1, interval / 5);
    MovementMetadata viewer = user.meta().movement();
    Position eyes = viewer.position().add(0, viewer.eyeHeight(), 0);
    BlockPosition target = eyes.add(viewer.lookVector().scale(3)).toBlockPosition();
    // Older clients have a fixed build height and 1.7 encodes Y as an unsigned byte.
    if (user.protocolVersion() < VER_1_17) {
      target = new BlockPosition(target.getX(), Math.max(0, Math.min(255, target.getY())), target.getZ());
    }
    anchor = target;
    labelPosition = anchor.toPosition().add(0.5, 1.6, 0.5);
  }

  void clear(User user) {
    if (user.world().epoch() == epoch) {
      int id = user.world().confirmedBlockStateIdAt(anchor.getX(), anchor.getY(), anchor.getZ());
      if (id >= 0) {
        DebugBoxRenderer.sendPreviewBlock(user, anchor, id);
      } else if (user.world().chunkLoadState(anchor.getX() >> 4, anchor.getZ() >> 4) == ClientChunkState.UNLOADED) {
        DebugBoxRenderer.sendPreviewBlock(user, anchor, registry.defaultStateId(Material.AIR));
      }
    }
    if (readout != null && user.protocolVersion() >= VER_1_8) {
      ActionBar.sendActionBar(user, "");
    }
  }

  boolean tick(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    if (user.world().epoch() != epoch) {
      return false;
    }
    if (ticksRemaining > 0) {
      ticksRemaining--;
      if (particleCorners != null) {
        tickParticles(user, false);
      }
      return true;
    }
    int stateId = registry.stateIdAtOrAfter(nextStateId);
    if (stateId < 0) {
      return false;
    }

    nextStateId = stateId + 1;
    BlockState state = registry.stateById(stateId);
    int delay = state.material() == previousMaterial ? variantInterval : interval;
    ticksRemaining = delay - 1;
    previousMaterial = state.material();

    World world = new PreviewWorld(anchor, state, registry.get(Material.AIR).defaultBlockState());
    Set<BoundingBox> solid = boxes(state.collisionShape(user, world, anchor));
    Set<BoundingBox> outline = boxes(state.outlineShape(user, world, anchor));
    int outlineCount = outline.size();
    outline.removeAll(solid);

    DebugBoxRenderer.sendPreviewBlock(user, anchor, stateId);
    BlockInspectionText text = new BlockInspectionText(user.protocolVersion(), stateId, state);
    text.shapes(solid.size(), outlineCount, outline.size());
    if (user.protocolVersion() < VER_1_19_4) {
      solid.addAll(outline);
      Set<Position> corners = new LinkedHashSet<>();
      solid.forEach(box -> corners.addAll(box.vertices()));
      if (!corners.equals(particleCorners)) {
        particleCorners = corners;
        ticksUntilRefresh = 0;
      }
      readout = text.chat().replace("\n", "   ");
      tickParticles(user, true);
      return true;
    }

    if (label == null) {
      label = new InspectionLabel(allocate.applyAsInt(1));
    }
    IntStream.Builder retired = IntStream.builder();
    collisions.update(user, solid, allocate, retired);
    outlines.update(user, outline, allocate, retired);
    destroy.accept(retired.build().toArray());

    label.update(user, labelPosition, text.component());
    return true;
  }

  private void tickParticles(User user, boolean stateChanged) {
    boolean refresh = --ticksUntilRefresh <= 0;
    if (refresh) {
      ticksUntilRefresh = PARTICLE_REFRESH_TICKS;
      for (Position corner : particleCorners) {
        PacketSender.sendSilently(user, WorldParticlesWirePacket.stationaryMarker(user.protocolVersion(), corner));
      }
    }
    if (user.protocolVersion() < VER_1_8) {
      if (stateChanged) {
        user.sendMessage(readout);
      }
    } else if (stateChanged || refresh) {
      ActionBar.sendActionBar(user, readout);
    }
  }

  private Set<BoundingBox> boxes(BlockShape shape) {
    return new LinkedHashSet<>(shape.toWorldSpace(anchor).elementaryBoxes());
  }

  @Override
  public IntStream entityIds() {
    if (label == null) {
      return IntStream.empty();
    }
    IntStream shapes = IntStream.concat(collisions.entityIds(), outlines.entityIds());
    return IntStream.concat(IntStream.of(label.entityId), shapes);
  }

  private static final class PreviewWorld implements World {
    private final BlockPosition anchor;
    private final BlockState state;
    private final BlockState air;

    PreviewWorld(BlockPosition anchor, BlockState state, BlockState air) {
      this.anchor = anchor;
      this.state = state;
      this.air = air;
    }

    @Override
    public BlockState knownStateAt(int x, int y, int z) {
      return x == anchor.getX() && y == anchor.getY() && z == anchor.getZ() ? state : air;
    }

    @Override
    public Section sectionAt(int x, int y, int z) {
      throw new UnsupportedOperationException("The block preview has no chunk sections");
    }
  }
}

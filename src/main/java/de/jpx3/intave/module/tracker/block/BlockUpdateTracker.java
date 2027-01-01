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

package de.jpx3.intave.module.tracker.block;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.world.ChunkColumn;
import de.jpx3.intave.world.World;
import de.jpx3.intave.world.WorldBounds;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import static de.jpx3.intave.check.movement.environment.MoveMetric.NEARBY_COLLISION_INACCURACY;
import static de.jpx3.intave.module.feedback.FeedbackOptions.*;
import static de.jpx3.intave.packet.ListenerPriority.FIRST;
import static de.jpx3.intave.packet.ListenerPriority.LATER;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.share.PlayerDigAction.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_17;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;

public final class BlockUpdateTracker extends Module {
  private final Set<Integer> warnedChunkProtocols = ConcurrentHashMap.newKeySet();
  private final Consumer<String> chunkWarning;

  public BlockUpdateTracker() {
    this(message -> {
      IntaveLogger logger = IntaveLogger.logger();
      if (logger != null) {
        logger.warn(message);
      } else {
        System.err.println("[Intave] " + message);
      }
    });
  }

  BlockUpdateTracker(Consumer<String> chunkWarning) {
    this.chunkWarning = chunkWarning;
  }

  @OnSend(stage = AFTER)
  public void dimensionChange(User user, DimensionChange packet) {
    Binding binding = user.binding();
    WorldBounds bounds = packet.readDimension(binding.protocolVersion(), binding.registries().dimensionTypes());
    if (bounds == null || bounds.maximumExclusive <= bounds.minimum || bounds.sectionCount() > ChunkColumn.MAX_SECTIONS) {
      user.world().resetWorldState();
      return;
    }
    String dimension = packet.isWorldKeyAvailable() ? packet.worldKey().fullKey() : Integer.toString(packet.legacyDimensionId());
    World.Client world = user.world();
    world.enterDimension(dimension, bounds, packet instanceof JoinGamePacket);
    if (packet instanceof JoinGamePacket) {
      JoinGamePacket join = (JoinGamePacket) packet;
      if (join.isViewDistanceAvailable()) {
        world.updateViewDistance(join.viewDistance());
      }
    }
  }

  @OnSend(stage = AFTER)
  public void viewCenter(User user, ViewCenterPacket packet) {
    user.world().updateViewCenter(packet.chunkX(), packet.chunkZ());
  }

  @OnSend(stage = AFTER)
  public void viewDistance(User user, ViewDistancePacket packet) {
    user.world().updateViewDistance(packet.viewDistance());
  }

  @OnReceive
  public void leavePlay(User user, ConfigurationAckPacket packet) {
    user.world().resetWorldState();
  }

  @OnSend(stage = BEFORE, priority = FIRST)
  public void readChunkSections(User user, MapChunkPacket packet) {
    WorldBounds dimension = user.world().knownDimensionBounds();
    if (dimension == null) {
      return;
    }
    int discarded = packet.readSections(dimension);
    if (discarded == 0) {
      return;
    }
    int protocol = user.protocolVersion();
    if (warnedChunkProtocols.add(protocol)) {
      chunkWarning.accept("Discarded " + discarded + " trailing " + (discarded == 1 ? "byte" : "bytes") + " after " + dimension.sectionCount()
        + " sections in MAP_CHUNK (" + packet.chunkX(0) + ", " + packet.chunkZ(0)
        + ", protocol=" + protocol + "). Further warnings for this protocol will be suppressed.");
    }
  }

  @OnSend(stage = AFTER, priority = LATER)
  public void chunkUpdate(User user, ChunkLoad packet, PacketSendEvent event) {
    if (!packet.hasChunks()) {
      return;
    }
    int protocol = user.protocolVersion();
    World.Client world = user.world();
    if (!Blocks.supportedProtocolVersions().contains(protocol) || (protocol >= VER_1_17 && world.knownDimensionBounds() == null)) {
      return;
    }
    boolean full = !(packet instanceof MapChunkPacket) || ((MapChunkPacket) packet).fullChunk();
    if (protocol < VER_1_9 && packet instanceof MapChunkPacket && full && packet.chunkData(0).sections().isEmpty()) {
      world.unloadChunk(packet.chunkX(0), packet.chunkZ(0));
      return;
    }
    BlockRegistry registry = Blocks.forProtocol(protocol);
    Runnable[] confirmations = new Runnable[packet.chunkCount()];
    for (int i = 0; i < confirmations.length; i++) {
      confirmations[i] = world.stageChunkUpdate(packet.chunkX(i), packet.chunkZ(i), registry, packet.chunkData(i), full);
    }
    int options = APPEND_ON_OVERFLOW | SELF_SYNCHRONIZATION;
    if (confirmations.length == 1) {
      Position position = user.meta().movement().position();
      double dx = (double) position.chunkX() - packet.chunkX(0);
      double dz = (double) position.chunkZ() - packet.chunkZ(0);
      if (dx * dx + dz * dz > 16) {
        options = APPEND | SELF_SYNCHRONIZATION;
      }
    }
    Modules.feedback().synchronize(user, event, () -> {
      for (Runnable confirmation : confirmations) {
        confirmation.run();
      }
    }, null, options);
  }

  @OnSend(stage = AFTER, priority = LATER)
  public void chunkUnload(User user, UnloadChunkPacket packet) {
    user.world().unloadChunk(packet.chunkX(0), packet.chunkZ(0));
  }

  @OnReceive(priority = FIRST)
  public void checkDigTarget(User user, BlockDigPacket packet, Cancellable cancellable) {
    PlayerDigAction action = packet.action();
    if (action == START_DESTROY_BLOCK || action == STOP_DESTROY_BLOCK || action == ABORT_DESTROY_BLOCK) {
      checkInteractionTarget(user, packet.blockPosition(), cancellable);
    }
  }

  @OnReceive(priority = FIRST)
  public void checkPlaceTarget(User user, ItemUseRequest packet, Cancellable cancellable) {
    if (!packet.isDirectItemUseRequest() && !cancellable.isCancelled()) {
      checkInteractionTarget(user, packet.blockPosition(), cancellable);
    }
  }

  private void checkInteractionTarget(User user, @Nullable BlockPosition position, Cancellable cancellable) {
    if (position == null) {
      return;
    }
    SimulationEnvironment movement = user.meta().movement();
    double distanceSquared = MathHelper.square(movement.lastPositionX() - position.getX())
      + MathHelper.square(movement.lastPositionY() - position.getY())
      + MathHelper.square(movement.lastPositionZ() - position.getZ());
    if (distanceSquared > 16 * 16) {
      cancellable.setCancelled(true);
    }
  }

  @OnSend(stage = AFTER, priority = LATER)
  public void sentBlockUpdate(User user, BlockUpdates packet, PacketSendEvent event) {
    if (packet instanceof BlockBreakAckPacket) {
      BlockBreakAckPacket ack = (BlockBreakAckPacket) packet;
      if (ack.successful() && ack.action() == START_DESTROY_BLOCK) {
        return;
      }
    }
    applyUpdates(user, event, packet.blockUpdates());
  }

  @OnSend(stage = AFTER, priority = LATER)
  public void explosion(User user, ExplosionPacket packet, PacketSendEvent event) {
    applyUpdates(user, event, packet.destroyedBlocks(user.protocolVersion()));
  }

  private void applyUpdates(User user, PacketSendEvent event, List<BlockUpdate> updates) {
    if (updates.isEmpty()) {
      return;
    }
    if (user.receives(MessageChannel.DEBUG_BLOCK_CACHE)) {
      for (BlockUpdate update : updates) {
        user.debugBlock(update.position(), "Block update " + update.stateId());
      }
    }
    World.Changes changes = user.world().stageBlockUpdates(updates);
    Modules.feedback().synchronize(user, event, () -> {
      MovementMetadata movement = user.meta().movement();
      if (changes.applyAndReportNearbyUpdates(movement.verifiedPosition().toBlockPosition())) {
        movement.activeTick(NEARBY_COLLISION_INACCURACY);
      }
    }, user.meta().connection().pendingBlockUpdates, 0);
  }

  @OnSend(stage = AFTER, priority = LATER)
  public void blockChangedAck(User user, BlockChangedAckPacket packet, PacketSendEvent event) {
    int sequenceNumber = packet.sequenceNumber().getAsInt();
    World.Client world = user.world();
    long epoch = world.epoch();
    debugBlockAck(user, "BLOCK_ACK_SENT", sequenceNumber);
    Modules.feedback().synchronize(user, event, () -> {
      debugBlockAck(user, "BLOCK_ACK_CONFIRMED", sequenceNumber);
      world.acknowledgeBlockPredictions(epoch, sequenceNumber);
    });
  }

  private static void debugBlockAck(User user, String phase, int sequenceNumber) {
    if (IntaveControl.BLOCK_UPDATE_DEBUG || user.receives(MessageChannel.DEBUG_BLOCK_CACHE)) {
      user.sendMessage(phase + " sequence=" + sequenceNumber);
    }
  }
}

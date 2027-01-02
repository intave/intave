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

package de.jpx3.intave.check.interaction;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.annotate.DispatchTarget;
import de.jpx3.intave.check.MetaCheck;
import de.jpx3.intave.check.interaction.interaction.BlockBreakCheck;
import de.jpx3.intave.check.interaction.interaction.BlockInteraction;
import de.jpx3.intave.check.interaction.interaction.BlockPlacementCheck;
import de.jpx3.intave.check.interaction.interaction.BlockRaytraceCheck;
import de.jpx3.intave.check.interaction.interaction.BlockRaytraceCheck.Decision;
import de.jpx3.intave.check.interaction.interaction.BlockRaytraceCheck.PreprocessResult;
import de.jpx3.intave.check.interaction.interaction.BlockTrustChain;
import de.jpx3.intave.check.interaction.interaction.CompletionDurationCheck;
import de.jpx3.intave.check.interaction.interaction.EntityInteractionCheck;
import de.jpx3.intave.check.interaction.interaction.FastStab;
import de.jpx3.intave.check.interaction.interaction.InteractionEmulator;
import de.jpx3.intave.check.interaction.interaction.MultiActions;
import de.jpx3.intave.check.interaction.interaction.RestartCheck;
import de.jpx3.intave.executor.RateLimiter;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.feedback.key.KeyGenerators;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.ListenerStage;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.contract.mutable.MutableBlockBreakAnimationPacket;
import de.jpx3.intave.packet.contract.mutable.MutableBlockChangedAckPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.event.PacketEvent;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.AttackMetadata;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockPlaceEvent;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static de.jpx3.intave.check.interaction.interaction.InteractionType.*;
import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerPriority.LAST;
import static de.jpx3.intave.packet.ListenerStage.MUTABLE;
import static de.jpx3.intave.packet.PacketSender.send;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.BLOCK_CHANGED_ACK;
import static de.jpx3.intave.share.PlayerDigAction.*;

public final class Interaction extends MetaCheck<Interaction.InteractionMeta> {
  private final InteractionEmulator interactionEmulator;
  private final boolean raytraceEnabled;
  private final MultiActions multiActions;
  private final BlockPlacementCheck placement;
  private final BlockBreakCheck breaking;
  private final CompletionDurationCheck completion;
  private final BlockRaytraceCheck raytrace;

  public Interaction(IntavePlugin plugin) {
    super("Interaction", "interaction", InteractionMeta.class);
    this.interactionEmulator = new InteractionEmulator(plugin);
    this.raytraceEnabled = configuration().settings().boolBy("raytrace.enabled", true);
    this.multiActions = new MultiActions(this);
    this.placement = new BlockPlacementCheck(this);
    this.breaking = new BlockBreakCheck(this);
    this.raytrace = new BlockRaytraceCheck(this, breaking, placement);
    this.completion = new CompletionDurationCheck(this);
    appendCheckParts(multiActions, new FastStab(this), placement, breaking, raytrace, completion, new RestartCheck(this, completion));
    appendPlayerCheckPart(EntityInteractionCheck.class);
  }

  public InteractionEmulator emulator() {
    return interactionEmulator;
  }

  public boolean raytraceEnabled() {
    return raytraceEnabled;
  }

  public void refreshAfterCancelledBreak(User user, BlockPosition position) {
    Player player = user.player();
    boolean refreshTarget = user.canInspectBlockTarget(position);
    Location location = refreshTarget ? position.toLocation(player.getWorld()) : null;
    Synchronizer.synchronize(user, () -> {
      player.updateInventory();
      if (location != null) {
        user.sendBlockUpdate(location);
      }
    });
  }

  @OnReceive(priority = LAST)
  public void receiveInteractionAndPlace(User user, Cancellable cancellable, ItemUseRequest packet, PacketEvent event) {
    InteractionMeta meta = currentInteractions(user);
    BlockInteraction interaction = placement.prepare(user, cancellable, packet, meta);
    if (interaction == null || multiActions.cancelInvalidPlacement(user, cancellable, interaction)) return;

    if (interaction.type() == PLACE && user.meta().protocol().aquaticUpdate()) {
      meta.speculativeInteraction = interaction;
    }

    PreprocessResult result = preprocess(user, meta, interaction);
    switch (result) {
      case FAILED_MINOR:
        meta.interactionList.add(interaction);
        interaction.doNotSendPacket();
        // Fall through: emulate now and recheck after movement.
      case OK:
        placement.checkEmulation(user, cancellable, interaction);
        break;
      case FAILED_CRITICAL:
      case ENFORCE_ROUTING:
        if (interaction.immediateItemUse()) {
          interaction.doNotSendPacket();
        } else {
          interaction.holdPlacement(user.binding(), event.packet());
          cancellable.setCancelled(true);
        }
        meta.interactionList.add(interaction);
        if (interaction.type() == PLACE) {
          meta.remainingBlockStart = 0;
        }
        break;
    }
    debugPacketHold(user, cancellable, interaction, result);
  }

  public boolean cancelPlacement(User user, Cancellable cancellable, BlockInteraction interaction, Correction correction) {
    if (cancellable.isCancelled() || !Modules.correctionProcessor().apply(user, correction, () -> cancellable.setCancelled(true))) {
      return false;
    }
    if (interaction.sequenceNumber() >= 0) {
      acknowledgeBlockChange(user, interaction.sequenceNumber());
    }
    refreshBlocksAround(user, interaction.targetBlock().toLocation(interaction.world()));
    return true;
  }

  public void acknowledgeBlockChange(User user, int sequence) {
    MutableBlockChangedAckPacket ack = WirePackets.createPlayPacket(BLOCK_CHANGED_ACK, user.protocolVersion());
    ack.setSequenceNumber(sequence);
    send(user, ack);
  }

  @OnReceive(priority = LAST, cancellationPolicy = RECEIVE_CANCELLED)
  public void receiveBreak(User user, Cancellable cancellable, BlockDigPacket packet) {
    PlayerDigAction action = packet.action();
    if (cancellable.isCancelled() && !breaking.isBlockAction(action)) return;
    receivedAnyTickContextPacket(user, false, BLOCK_DIG.name());

    InteractionMeta meta = currentInteractions(user);
    AttackMetadata attack = user.meta().attack();
    if (packet.blockPosition() == null || cancellable.isCancelled()) {
      clearBreak(meta, attack);
      return;
    }

    BlockInteraction interaction = breaking.prepare(user, cancellable, packet, meta);
    if (interaction == null) {
      return;
    }
    // Capture the decision before clearing the active target. Raytrace may defer emulation.
    if (action == STOP_DESTROY_BLOCK && meta.isBreakingBlock
      && interaction.targetBlock().equals(meta.breakingTarget)
      && completion.completedBreak(user, interaction.targetBlock())) {
      interaction.allowBreakPrediction();
    }
    if (meta.interactionList.isEmpty()) {
      meta.remainingBlockStart = 0;
    }

    PreprocessResult result = preprocess(user, meta, interaction);
    if (IntaveControl.DEBUG_INTERACTION) {
      user.sendMessage("receiveBreak " + result + " " + meta.remainingBlockStart);
    }
    switch (result) {
      case OK:
        interactionEmulator.emulate(interaction);
        break;
      case FAILED_MINOR:
        interactionEmulator.emulate(interaction);
        interaction.doNotSendPacket();
        meta.interactionList.add(interaction);
        break;
      case FAILED_CRITICAL:
      case ENFORCE_ROUTING:
        interaction.holdBreak(user.binding(), packet);
        meta.interactionList.add(interaction);
        cancellable.setCancelled(true);
        if (interaction.type() == START_BREAK) {
          meta.remainingBlockStart++;
        }
        break;
    }
    debugPacketHold(user, cancellable, interaction, result);
    if (interaction.type() == BREAK || action == ABORT_DESTROY_BLOCK) {
      meta.isBreakingBlock = attack.inBreakProcess = false;
      meta.breakingTarget = null;
      attack.lastBreak = System.currentTimeMillis();
    } else if (action == START_DESTROY_BLOCK) {
      meta.isBreakingBlock = attack.inBreakProcess = true;
      meta.breakingTarget = interaction.targetBlock();
    }
  }

  private PreprocessResult preprocess(User user, InteractionMeta meta, BlockInteraction interaction) {
    interaction.capturePositionUncertainty(user);
    return meta.remainingBlockStart > 0 ? PreprocessResult.ENFORCE_ROUTING : raytrace.preprocess(user, interaction);
  }

  private void debugPacketHold(User user, Cancellable cancellable, BlockInteraction interaction, PreprocessResult result) {
    if (user.receives(MessageChannel.DEBUG_PACKET_HOLD)) {
      if (!cancellable.isCancelled()) {
        user.sendMessage("%PH " + ChatColor.GREEN + "Allowing " + interaction.type().name() + " without hold at " + (System.currentTimeMillis() % 1000));
      } else {
        user.sendMessage("%PH " + ChatColor.RED + "Awaiting " + interaction.type().name() + " packet at " + (System.currentTimeMillis() % 1000) + ": prelim->"+ result);
      }
    }
  }

  @DispatchTarget
  public boolean receiveMovement(User user) {
    MovementMetadata movementData = user.meta().movement();
    InteractionMeta interactionMeta = currentInteractions(user);
    List<BlockInteraction> interactionList = interactionMeta.interactionList;
    if (interactionList.isEmpty()) {
      return false;
    }
    PositionAndRotation current = new PositionAndRotation(movementData.lastInteractionPosition(), movementData.rotation());
    PositionAndRotation previousYaw = current.withYaw(movementData.lastRotationYaw);
    for (BlockInteraction interaction : interactionList) {
      processInteraction(user, interactionMeta, interaction, current, previousYaw);
      // An acknowledgement ends the client's prediction. Replays keep their sequence so
      // the server can send the block update first. Only dropped packets need our reply.
      interaction.discardHeldPacket().ifPresent(sequence -> acknowledgeBlockChange(user, sequence));
    }
    interactionList.clear();
    return true;
  }

  @OnReceive(stage = ListenerStage.BEFORE)
  public void receivePlacementContext(User user, ItemUseRequest packet, PacketReceiveEvent event) {
    if (!event.isCancelled()) {
      receivedAnyTickContextPacket(user, false, event.packetId().name());
    }
  }

  @OnReceive(stage = ListenerStage.BEFORE)
  public void leavePlay(User user, ConfigurationAckPacket packet) {
    discardInteractions(user, metaOf(user));
  }

  @OnSend(stage = ListenerStage.AFTER)
  public void sentRespawn(User user, RespawnPacket packet) {
    discardInteractions(user, metaOf(user));
  }

  public MultiActions.Vetoes vetoes(User user) {
    return metaOf(user).vetoes;
  }

  private InteractionMeta currentInteractions(User user) {
    InteractionMeta meta = metaOf(user);
    if (meta.acknowledgedRespawns != user.meta().movement().acknowledgedRespawns) {
      discardInteractions(user, meta);
    }
    return meta;
  }

  private void discardInteractions(User user, InteractionMeta meta) {
    meta.acknowledgedRespawns = user.meta().movement().acknowledgedRespawns;
    for (BlockInteraction interaction : meta.interactionList) {
      interaction.discardHeldPacket();
    }
    meta.interactionList.clear();
    meta.vetoes.clear();
    meta.speculativeInteraction = null;
    meta.remainingBlockStart = 0;
    clearBreak(meta, user.meta().attack());
  }

  @OnReceive(stage = ListenerStage.BEFORE)
  public void receiveSwingContext(User user, ArmSwing packet, PacketReceiveEvent event) {
    if (!event.isCancelled()) {
      receivedAnyTickContextPacket(user, event.packetId() == ARM_ANIMATION, event.packetId().name());
    }
  }

  @OnReceive(stage = ListenerStage.BEFORE)
  public void receiveEntityUseContext(User user, EntityInteraction packet, PacketReceiveEvent event) {
    if (!event.isCancelled() && event.packetId() == USE_ENTITY) {
      receivedAnyTickContextPacket(user, false, USE_ENTITY.name());
    }
  }

  @OnReceive(stage = MUTABLE, priority = EARLY)
  public void receiveMovementContext(User user, MutablePlayerMovement packet) {
    if (packet.isVehicleMove() || user.meta().movement().ignoresMovement(packet)) {
      return;
    }
    receivedAnyTickContextPacket(user, false, "MOVEMENT");
  }

  public boolean isBreakingBlock(User user) {
    InteractionMeta interaction = currentInteractions(user);
    if (interaction.isBreakingBlock && interaction.breakingTarget != null
      && breaking.targetDisappeared(user, interaction.breakingTarget)) {
      clearBreak(interaction, user.meta().attack());
    }
    return interaction.isBreakingBlock;
  }

  private void clearBreak(InteractionMeta interaction, AttackMetadata attack) {
    if (attack.inBreakProcess) {
      attack.lastBreak = System.currentTimeMillis();
    }
    interaction.isBreakingBlock = attack.inBreakProcess = false;
    interaction.breakingTarget = null;
  }

  @OnReceive(stage = ListenerStage.BEFORE)
  public void receiveTransaction(User user, WindowTransaction packet) {
    receivedAnyTickContextPacket(user, false, TRANSACTION_IN.lookupName());
  }

  @OnReceive(stage = ListenerStage.BEFORE)
  public void receivePong(User user, PongPacket packet) {
    receivedAnyTickContextPacket(user, false, PONG.lookupName());
  }

  @OnReceive(stage = ListenerStage.BEFORE)
  public void receiveCookie(User user, CookieResponsePacket packet) {
    receivedAnyTickContextPacket(user, false, COOKIE_RESPONSE.lookupName());
  }

  @OnReceive(stage = ListenerStage.BEFORE)
  public void receiveResourcePack(User user, ResourcePackStatusPacket packet) {
    if (KeyGenerators.RESOURCE_PACK.keyFromPacket(packet) != null) {
      receivedAnyTickContextPacket(user, false, RESOURCE_PACK_STATUS.lookupName());
    }
  }

  private void receivedAnyTickContextPacket(
    User user, boolean isAnimation, String debugMessage
  ) {
    InteractionMeta interactionMeta = currentInteractions(user);
    if (interactionMeta.speculativeInteraction != null) {
      BlockInteraction speculativeInteraction = interactionMeta.speculativeInteraction;
      interactionMeta.speculativeInteraction = null;
      // Since 26.3, a successful placement no longer sends a separate swing.
      // Leave its prediction for block updates and acknowledgement to reconcile.
      if (!user.meta().protocol().sendsPlacementSwingPackets()) {
        return;
      }
      if (isAnimation) {
        if (IntaveControl.DEBUG_INTERACTION) {
          user.sendMessage(ChatColor.GREEN + "Speculative interaction succeeded, emulated: " + speculativeInteraction.hasBeenEmulated() + "/" + speculativeInteraction.wasPlacementEmulated());
        }
        // all ok, nothing to do
      } else {
        // placement but no animation, undo
        if (IntaveControl.DEBUG_INTERACTION) {
          user.sendMessage(ChatColor.RED + "Speculative interaction failed was: " + debugMessage + ", emulated: " + speculativeInteraction.hasBeenEmulated() + "/" + speculativeInteraction.wasPlacementEmulated());
        }
        if (speculativeInteraction.hasBeenEmulated()) {
          interactionEmulator.undo(speculativeInteraction);
        } else {
          speculativeInteraction.overrideType(INTERACT);
        }
      }
    }
  }

  private void processInteraction(
    User user, InteractionMeta meta, BlockInteraction interaction, PositionAndRotation current, PositionAndRotation previousYaw
  ) {
    if (interaction.entered()) return;
    interaction.enter();
    if (IntaveControl.DEBUG_INTERACTION_DISCREET && IntaveControl.INTERACTION_DEBUG_NAMES.contains(user.name())) {
      System.out.println("[Intave/DID] PROC/" + interaction.type() + " " + interaction.itemTypeInHand() + " " + interaction.digType());
    }
    if (interaction.digType() == STOP_DESTROY_BLOCK || interaction.digType() == ABORT_DESTROY_BLOCK) {
      meta.remainingBlockStart--;
    }
    if (!interaction.hasTargetBlock()) {
      interactionEmulator.emulate(interaction);
      if (interaction.shouldSendPacket()) {
        forwardInteractionToServer(user, interaction, Decision.ALLOW);
      }
      return;
    }
    if (!user.canInspectBlockTarget(interaction.targetBlock())) {
      return;
    }

    if (interaction.shouldSendPacket() && user.receives(MessageChannel.DEBUG_PACKET_HOLD)) {
      user.sendMessage("%PH " + ChatColor.YELLOW + "Processing " + interaction.type().name() + " packet at " + (System.currentTimeMillis() % 1000));
    }
    Decision decision = raytrace.check(user, interaction, current, previousYaw);
    if (decision == Decision.OUT_OF_RANGE) {
      preventHeldInteraction(user, interaction, "out_of_range");
    } else if (decision != Decision.DISCARD) {
      forwardInteractionToServer(user, interaction, decision);
    }
  }

  private void forwardInteractionToServer(User user, BlockInteraction interaction, Decision decision) {
    boolean abort = interaction.digType() == ABORT_DESTROY_BLOCK;
    boolean correct = decision != Decision.ALLOW || user.meta().movement().awaitTeleport;
    boolean refresh = interaction.type() != INTERACT && interaction.hasTargetBlock();
    BlockPosition target = interaction.targetBlock();

    if (decision == Decision.CANCEL || interaction.type().response() == ResponseType.CANCEL) {
      if (!correct || abort) {
        interaction.replay();
      } else {
        String reason = decision == Decision.CANCEL ? "emulation_failed" : "raytrace_mismatch";
        if (preventHeldInteraction(user, interaction, reason) && refresh) {
          refreshBlocksAround(user, target.toLocation(interaction.world()));
        }
      }
      return;
    }

    MovingObjectPosition hit = interaction.raytraceResult();
    if (hit == null || hit.hitVec == RawVector3d.ZERO) {
      if (abort) {
        interaction.replay();
      } else if (preventHeldInteraction(user, interaction, "missing_raytrace_hit") && refresh) {
        restoreTarget(user, interaction);
      }
      return;
    }
    if (correct && !abort) {
      if (placement.collidesAtRaycast(user, hit, interaction.itemTypeInHand())) {
        if (preventHeldInteraction(user, interaction, "placement_collision")) {
          restoreTarget(user, interaction);
        }
        return;
      }
      if (interaction.hasHeldPacket() && !interaction.redirect(user, hit)) {
        return;
      }
    } else {
      interaction.replay();
    }
    if (refresh && correct) {
      refreshBlocksAround(user, target.toLocation(interaction.world()));
    }
  }

  private boolean preventHeldInteraction(User user, BlockInteraction interaction, String reason) {
    if (!interaction.hasHeldPacket()) {
      return true;
    }
    Correction correction = Correction.builderFor(Interaction.class)
      .withType(interaction.type().preventionType())
      .withReason(reason)
      .build();
    boolean prevented = Modules.correctionProcessor().apply(user, correction, () ->
      interaction.discardHeldPacket().ifPresent(sequence -> acknowledgeBlockChange(user, sequence)));
    if (!prevented) {
      interaction.replay();
    }
    return prevented;
  }

  private void restoreTarget(User user, BlockInteraction interaction) {
    BlockPosition target = interaction.targetBlock();
    refreshBlocksAround(user, target.toLocation(interaction.world()));
    user.blockCache().invalidateOverride(target.getBlockX(), target.getBlockY(), target.getBlockZ());
  }

  private void refreshBlocksAround(User user, Location targetLocation) {
    if (!user.canInspectBlockTarget(new BlockPosition(targetLocation))) {
      return;
    }
    ConnectionMetadata connection = user.meta().connection();
    RateLimiter refreshBlockRatelimit = connection.refreshBlockRatelimit;
    if (refreshBlockRatelimit.tryAcquire()) {
      Synchronizer.synchronize(user, () -> {
        if (IntaveControl.DEBUG_INTERACTION_REFRESHES) {
          user.sendMessage("Refreshed blocks around " + targetLocation);
        }
        user.player().updateInventory();
        refreshBlock(user, targetLocation);
        for (Direction direction : Direction.values()) {
          Location placedBlock = targetLocation.clone().add(direction.normalX(), direction.normalY(), direction.normalZ());
          refreshBlock(user, placedBlock);
        }
      });
    }
  }

  @OnSend
  public void clearInvalidBreakingUpdates(User viewer, MutableBlockBreakAnimationPacket packet) {
    User breakingUser = UserRepository.findByEntityId(viewer, packet.entityId());
    if (breakingUser == null) {
      return;
    }
    // The viewer's packet thread must not discard the other player's queued interactions.
    InteractionMeta meta = metaOf(breakingUser);
    if (!meta.isBreakingBlock || meta.acknowledgedRespawns != breakingUser.meta().movement().acknowledgedRespawns) {
      packet.setProgress(11);
    }
  }

  @BukkitEventSubscription(
    priority = EventPriority.MONITOR
  )
  public void onBlockPlace(BlockPlaceEvent event) {
    Player player = event.getPlayer();
    User user = userOf(player);
    BlockTrustChain trustChain = user.meta().movement().placementTrustChain;
    BlockPosition blockPosition = new BlockPosition(event.getBlockPlaced().getLocation());
    // keep invalidated anchors until next tick, then remove them
    // this avoids problems when a player places a block multiple times in a single tick
    boolean requireFeedbackTimedRemoval = trustChain.collapseState(blockPosition, !event.isCancelled());
    if (requireFeedbackTimedRemoval) {
      // next tick
      Synchronizer.synchronize(user, () ->
        user.tickFeedback(() -> trustChain.removeCollapsedState(blockPosition)));
    }
  }

  private void refreshBlock(User user, Location location) {
    if (user.sendBlockUpdate(location) && IntaveControl.DEBUG_INTERACTION_PACKET_ROUTING) {
      System.out.println("[Intave/DIPR] REFRESHED BLOCK " + location);
    }
  }

  @Override
  public boolean performLinkage() {
    return true;
  }

  public enum ResponseType {
    RAYTRACE_CAST,
    CANCEL
  }

  public static class InteractionMeta extends CheckCustomMetadata {
    private int acknowledgedRespawns;
    private final MultiActions.Vetoes vetoes = new MultiActions.Vetoes();
    final List<BlockInteraction> interactionList = new CopyOnWriteArrayList<>();
    public volatile boolean isBreakingBlock;
    private BlockPosition breakingTarget;
    public long remainingBlockStart;
    public long nextInteractionId;
    public BlockInteraction speculativeInteraction;
  }
}

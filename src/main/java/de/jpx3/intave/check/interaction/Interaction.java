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
import de.jpx3.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.annotate.DispatchTarget;
import de.jpx3.intave.block.access.BlockInteractionAccess;
import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.type.BlockTypeAccess;
import de.jpx3.intave.block.variant.BlockVariant;
import de.jpx3.intave.block.variant.BlockVariantRegister;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.MetaCheck;
import de.jpx3.intave.check.interaction.breakspeed.CompletionDurationCheck;
import de.jpx3.intave.check.interaction.breakspeed.RestartCheck;
import de.jpx3.intave.check.interaction.raytrace.*;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.executor.RateLimiter;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.feedback.key.KeyGenerators;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationContext;
import de.jpx3.intave.packet.ListenerStage;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.contract.mutable.MutableBlockBreakAnimationPacket;
import de.jpx3.intave.packet.contract.mutable.MutableBlockChangedAckPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.event.PacketEvent;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.*;
import de.jpx3.intave.world.raytrace.Raytracing;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import static de.jpx3.intave.check.interaction.raytrace.InteractionType.*;
import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerPriority.LAST;
import static de.jpx3.intave.packet.ListenerStage.MUTABLE;
import static de.jpx3.intave.packet.PacketSender.send;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.BLOCK_CHANGED_ACK;
import static de.jpx3.intave.share.GameMode.CREATIVE;
import static de.jpx3.intave.share.PlayerDigAction.*;

public final class Interaction extends MetaCheck<Interaction.InteractionMeta> {
	private final CheckViolationLevelDecrementer decrementer;
  private final InteractionEmulator interactionEmulator;
  private final boolean raytraceEnabled;

  public Interaction(IntavePlugin plugin) {
    super("Interaction", "interaction", InteractionMeta.class);
	  this.decrementer = new CheckViolationLevelDecrementer(this, 1);
    this.interactionEmulator = new InteractionEmulator(plugin);
    raytraceEnabled = configuration().settings().boolBy("raytrace.enabled", true);
    if (configuration().settings().boolBy("break-speed.enabled", true)) {
      setupBreakSpeedChecks();
    }
  }

  private void setupBreakSpeedChecks() {
    CompletionDurationCheck completion = new CompletionDurationCheck(this);
    appendCheckParts(completion, new RestartCheck(this, completion));
    CheckViolationLevelDecrementer decrementer = new CheckViolationLevelDecrementer(this, "break-speed.thresholds", 0.15);
    Tasks.periodicNamed(
      "Interaction.break-speed.decrement",
      () -> UserRepository.applyOnOnlineUsers(user -> decrementer.decrement(user, 0.05)),
      40, 40
    ).startAsync();
  }

  public void refreshAfterCancelledBreak(User user, BlockPosition position) {
    Player player = user.player();
    Location location = position.toLocation(player.getWorld());
    Synchronizer.synchronize(user, () -> {
      player.updateInventory();
      user.sendBlockUpdate(location);
    });
  }

  @OnReceive(priority = LAST)
  public void receiveInteractionAndPlace(User user, Cancellable cancellable, ItemUseRequest packet, PacketEvent event) {
    Player player = user.player();
    InteractionMeta interactionMeta = metaOf(user);
    MetadataBundle meta = user.meta();
    MovementMetadata movementData = meta.movement();
    AbilityMetadata abilityMetadata = meta.abilities();
    InventoryMetadata inventory = meta.inventory();
    OptionalInt wireSequence = packet.sequenceNumber();
    inventory.lastBlockSequenceNumber = wireSequence.orElseGet(() -> meta.connection().simulatedBlockAckNum++);

    BlockPosition blockPosition = packet.blockPosition();
    if (blockPosition == null || movementData.isInVehicle()) {
	    return;
    }
    int enumDirection = packet.directionId();
    RawVector3d hit = meta.protocol().sendsFacings() ? packet.hitPosition() : null;
    float facingX = hit == null ? -1 : (float) hit.x();
    float facingY = hit == null ? -1 : (float) hit.y();
    float facingZ = hit == null ? -1 : (float) hit.z();
    if (Float.isNaN(facingX) || Float.isNaN(facingY) || Float.isNaN(facingZ)) {
      wireSequence.ifPresent(value -> acknowledgeBlockChange(user, value));
      cancellable.setCancelled(true);
      return;
    }

    World world = player.getWorld();
    Material clickedType = VolatileBlockAccess.typeAccess(user, blockPosition);
    boolean clickedIsInteractable = BlockInteractionAccess.isClickable(clickedType);

    if (clickedType == Material.WHEAT || clickedType == BlockTypeAccess.FARMLAND) {
      // not important
      return;
    }

    PlayerHand handSlot = packet.hand();
    handSlot = handSlot == null ? PlayerHand.MAIN_HAND : handSlot;

    ItemStack heldItem = inventory.heldItem();
    Material heldItemType = heldItem == null ? Material.AIR : heldItem.getType();
    Material offHandItemType = inventory.offhandItemType();
    Material typeUsedInHand = handSlot == PlayerHand.MAIN_HAND ? heldItemType : offHandItemType;
    if (typeUsedInHand == null) {
      typeUsedInHand = Material.AIR;
    }

    Location placementLocation = interactionEmulator.placementLocation(
      world, player, user.blockCache(),
      typeUsedInHand, Direction.getFront(enumDirection),
      blockPosition.toLocation(world)
    );
    int blockX = placementLocation.getBlockX();
    int blockY = placementLocation.getBlockY();
    int blockZ = placementLocation.getBlockZ();

//      Material placedBlockType = VolatileBlockAccess.typeAccess(user, placementLocation);
    int variant = VolatileBlockAccess.variantIndexAccess(user, placementLocation);

    boolean raytraceCollidesWithPosition = typeUsedInHand.isBlock() && Collision.playerInImaginaryBlock(
      user, user.meta().movement(), world,
      blockX, blockY, blockZ,
      typeUsedInHand, 0
    );

//      player.sendMessage(raytraceCollidesWithPosition + " " + blockX + " " + blockY + " " + blockZ + " " + typeUsedInHand + " " + variant);

    Material presentType = user.blockCache().typeAt(blockX, blockY, blockZ);

    boolean interactionIsPlacement = typeUsedInHand != Material.AIR
      && typeUsedInHand.isBlock()
      && !clickedIsInteractable
      && !raytraceCollidesWithPosition
      && typeUsedInHand != presentType
      && !abilityMetadata.inGameMode(GameMode.ADVENTURE);

//      if (lockedBlocks.get(user).contains(
//        new BlockPosition(blockX, blockY, blockZ)
//      )) {
//        interactionIsPlacement = false;
//      }

    InteractionType type = enumDirection == 255 ? EMPTY_INTERACT : (interactionIsPlacement ? InteractionType.PLACE : InteractionType.INTERACT);

    if (IntaveControl.DEBUG_INTERACTION) {
      user.sendMessage(type + " " + typeUsedInHand + " " + enumDirection + " " + presentType + "/" + typeUsedInHand);
    }

    BlockInteraction interaction =
      new BlockInteraction(
        interactionMeta.nextInteractionId++,
        null,
        world, player,
        blockPosition, enumDirection, type,
        typeUsedInHand,
        handSlot == PlayerHand.MAIN_HAND
          ? heldItem
          : inventory.offhandItem(),
        handSlot, null, facingX, facingY, facingZ,
        wireSequence.orElse(-1)
      );

    boolean placementIs113Speculative = type == PLACE && meta.protocol().aquaticUpdate();

    if (placementIs113Speculative) {
      interactionMeta.speculativeInteraction = interaction;
    }

    boolean mustPostValidate = interactionMeta.remainingBlockStart > 0;// || !interactionMeta.interactionList.isEmpty();
    PreprocessResult result = mustPostValidate ? PreprocessResult.ENFORCE_ROUTING : preprocessInteraction(interaction);

    switch (result) {
      case FAILED_MINOR:
        interactionMeta.interactionList.add(interaction);
        interaction.doNotSendPacket();
      case OK:
        InteractionEmulator.EmulationResult emulate = interactionEmulator.emulate(interaction);
        if (emulate.denyForward()) {
          wireSequence.ifPresent(value -> acknowledgeBlockChange(user, value));
          refreshBlocksAround(user, blockPosition.toLocation(world));
          cancellable.setCancelled(true);
          if (IntaveControl.DEBUG_INTERACTION_DISCREET && IntaveControl.INTERACTION_DEBUG_NAMES.contains(player.getName())) {
            System.out.println("[Intave/DID] PLACE/INITIAL/PREPRO/EMU_FAILED " + type + " " + typeUsedInHand + " " + enumDirection + " " + blockPosition.getY());
          }
          if (raytraceEnabled) {
            Violation violation = Violation.builderFor(Interaction.class)
              .forPlayer(player)
              .withVL(0)
              //            .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
              .withTranslatedMessage("violation.placementError")
              .withDetails("emulation failed for " + type + " with " + typeUsedInHand + " in hand, direction " + enumDirection + " at y " + blockPosition.getY())
              .build();
            Modules.violationProcessor().processViolation(violation);
          }
        } else {
          if (IntaveControl.DEBUG_INTERACTION_DISCREET && IntaveControl.INTERACTION_DEBUG_NAMES.contains(player.getName())) {
            System.out.println("[Intave/DID] PLACE/INITIAL/PREPRO/EMU_SUCCESS " + type + " " + typeUsedInHand + " " + enumDirection + " " + blockPosition.getY());
          }
        }
        break;
      case FAILED_CRITICAL:
      case ENFORCE_ROUTING:
        boolean usable = ItemProperties.canItemBeUsed(user, heldItem)
          && !ItemProperties.isPotion(interaction.itemTypeInHand());
        if (!usable || type == EMPTY_INTERACT) {
          interaction.holdPlacement(user.binding(), event.packet());
          cancellable.setCancelled(true);
        } else {
          interaction.doNotSendPacket();
        }
        interactionMeta.interactionList.add(interaction);
        if (interaction.type() == InteractionType.PLACE) {
          interactionMeta.remainingBlockStart = 0;
        }
        break;
      default:
        break;
    }
    //       if (user.receives(MessageChannel.DEBUG_PACKET_HOLD)) {
    //        if (resendLater) {
    //          Synchronizer.synchronize(() -> {
    //            player.sendMessage("%PH " + ChatColor.RED + "Await attack at " + (System.currentTimeMillis() % 1000) + " since prelim ray failed");
    //          });
    //        } else {
    //          Synchronizer.synchronize(() -> {
    //            player.sendMessage("%PH " + ChatColor.GREEN + "Allowing attack without hold at " + (System.currentTimeMillis() % 1000));
    //          });
    //        }
    //      }
    if (user.receives(MessageChannel.DEBUG_PACKET_HOLD)) {
      if (!cancellable.isCancelled()) {
        user.sendMessage("%PH " + ChatColor.GREEN + "Allowing " + interaction.type().name() + " without hold at " + (System.currentTimeMillis() % 1000));
      } else {
        user.sendMessage("%PH " + ChatColor.RED + "Awaiting " + interaction.type().name() + " packet at " + (System.currentTimeMillis() % 1000) + ": prelim->"+ result);
      }
    }
  }

  private void acknowledgeBlockChange(User user, int sequence) {
    MutableBlockChangedAckPacket ack = WirePackets.createPlayPacket(BLOCK_CHANGED_ACK, user.protocolVersion());
    ack.setSequenceNumber(sequence);
    send(user, ack);
  }

  @OnReceive(priority = LAST, cancellationPolicy = RECEIVE_CANCELLED)
  public void receiveBreak(User user, Cancellable cancellable, BlockDigPacket packet) {
    Player player = user.player();
    InteractionMeta interactionMeta = metaOf(user);
    MetadataBundle meta = user.meta();
    AttackMetadata attack = meta.attack();
    AbilityMetadata abilityData = meta.abilities();
    InventoryMetadata inventoryData = meta.inventory();
    ProtocolMetadata protocol = meta.protocol();

    PlayerDigAction playerDigType = packet.action();
    boolean blockInteraction = playerDigType == START_DESTROY_BLOCK || playerDigType == STOP_DESTROY_BLOCK || playerDigType == ABORT_DESTROY_BLOCK;
    if (cancellable.isCancelled() && !blockInteraction) {
	    return;
    }
    receivedAnyTickContextPacket(user, false, BLOCK_DIG.name());

    BlockPosition blockPosition = packet.blockPosition();
    if (blockPosition == null || cancellable.isCancelled()) {
      clearCancelledBreak(interactionMeta, attack);
      return;
    }

    if (playerDigType == null) {
	    return;
    }
    ItemStack heldItemStack = inventoryData.heldItem();
    Material heldItemType = inventoryData.heldItemType();
    if (blockInteraction && ItemProperties.isSwordItem(heldItemStack) && user.meta().abilities().inGameMode(GameMode.CREATIVE)) {
      if (raytraceEnabled) {
        Violation violation = Violation.builderFor(Interaction.class)
          .forPlayer(player)
          .withVL(0)
          .withTranslatedMessage("violation.blockBreak")
          .withDetails("sword in creative mode")
          .build();
        Modules.violationProcessor().processViolation(violation);
      }
      cancellable.setCancelled(true);
      return;
    }

    Direction direction = packet.direction();
    int enumDirection = direction == null ? 0 : direction.getIndex();
    boolean nullBlock = blockPosition.getX() == 0 && blockPosition.getY() == 0 && blockPosition.getZ() == 0;

    if (nullBlock && enumDirection == 0) {
      return;
    }

    if (protocol.isPreMinecraft8() &&
      nullBlock &&
      direction == Direction.SOUTH &&
      playerDigType == RELEASE_USE_ITEM
    ) {
      return;
    }

    float blockDamage = BlockInteractionAccess.blockDamage(player, heldItemStack, blockPosition);
    boolean instantBreak = blockDamage >= 1.0f || abilityData.inGameMode(CREATIVE);
    boolean breakBlock = instantBreak || playerDigType == STOP_DESTROY_BLOCK;
    InteractionType type = breakBlock ? InteractionType.BREAK : InteractionType.START_BREAK;
    if (IntaveControl.DEBUG_INTERACTION) {
      user.sendMessage(type + "@" + user.blockCache().typeAt(blockPosition.getX(), blockPosition.getY(), blockPosition.getZ()) + "/" + blockDamage + " " + heldItemType + " " + playerDigType);
    }

    OptionalInt sequence = packet.sequenceNumber();
    BlockInteraction interaction = new BlockInteraction(
      interactionMeta.nextInteractionId++,
      null, player.getWorld(), player,
      blockPosition, enumDirection, type,
      heldItemType, heldItemStack, PlayerHand.MAIN_HAND, playerDigType,
      Float.NaN, Float.NaN, Float.NaN, sequence.orElse(-1)
    );

    if (interactionMeta.interactionList.isEmpty()) {
      interactionMeta.remainingBlockStart = 0;
    }

    boolean enforceRouting = interactionMeta.remainingBlockStart > 0;// || !interactionMeta.interactionList.isEmpty();
    PreprocessResult preprocess = enforceRouting ? PreprocessResult.ENFORCE_ROUTING : preprocessInteraction(interaction);

    if (IntaveControl.DEBUG_INTERACTION) {
      user.sendMessage("receiveBreak " + preprocess + " " + interactionMeta.remainingBlockStart);
    }

    switch (preprocess) {
      case OK:
        interactionEmulator.emulate(interaction);
        break;
      case FAILED_MINOR:
        interactionEmulator.emulate(interaction);
        interaction.doNotSendPacket();
        interactionMeta.interactionList.add(interaction);
        break;
      case FAILED_CRITICAL:
      case ENFORCE_ROUTING:
        interaction.holdBreak(user.binding(), packet);
        interactionMeta.interactionList.add(interaction);
        cancellable.setCancelled(true);
        if (type == START_BREAK) {
          interactionMeta.remainingBlockStart++;
        }
        break;
    }
    if (user.receives(MessageChannel.DEBUG_PACKET_HOLD)) {
      if (!cancellable.isCancelled()) {
        user.sendMessage("%PH " + ChatColor.GREEN + "Allowing " + interaction.type().name() + " without hold at " + (System.currentTimeMillis() % 1000));
      } else {
        user.sendMessage("%PH " + ChatColor.RED + "Awaiting " + interaction.type().name() + " packet at " + (System.currentTimeMillis() % 1000) + ": prelim->"+ preprocess);
      }
    }
    if (breakBlock || playerDigType == ABORT_DESTROY_BLOCK) {
      interactionMeta.isBreakingBlock = attack.inBreakProcess = false;
      attack.lastBreak = System.currentTimeMillis();
    } else if (playerDigType == START_DESTROY_BLOCK) {
      interactionMeta.isBreakingBlock = attack.inBreakProcess = true;
    }
  }

  @DispatchTarget
  public boolean receiveMovement(User user) {
    Player player = user.player();
    World world = player.getWorld();
    MovementMetadata movementData = user.meta().movement();
    InteractionMeta interactionMeta = metaOf(user);
    List<BlockInteraction> interactionList = interactionMeta.interactionList;
    if (interactionList.isEmpty()) {
      return false;
    }
    Location playerLocation = movementData.lastInteractionPosition().toLocation(world);
    playerLocation.setYaw(movementData.rotationYaw);
    playerLocation.setPitch(movementData.rotationPitch);
    Location playerLocationmdf = playerLocation.clone();
    playerLocationmdf.setYaw(movementData.lastRotationYaw);
    for (BlockInteraction interaction : interactionList) {
      processInteraction(interaction, playerLocation.clone(), playerLocationmdf.clone());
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
    InteractionMeta meta = metaOf(user);
    meta.interactionList.clear();
    meta.speculativeInteraction = null;
    meta.remainingBlockStart = 0;
    clearCancelledBreak(meta, user.meta().attack());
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

  private void clearCancelledBreak(InteractionMeta interaction, AttackMetadata attack) {
    if (attack.inBreakProcess) {
      attack.lastBreak = System.currentTimeMillis();
    }
    interaction.isBreakingBlock = attack.inBreakProcess = false;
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
    InteractionMeta interactionMeta = metaOf(user);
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

  private PreprocessResult preprocessInteraction(BlockInteraction interaction) {
    Player player = interaction.player();
    User user = userOf(player);
    MovementMetadata movementData = user.meta().movement();
    InteractionMeta interactionMeta = metaOf(user);

    if (interaction.type() == START_BREAK && interaction.digType() == ABORT_DESTROY_BLOCK) {
      // the block will be invalid regardless
      return PreprocessResult.OK;
    }

    if (interaction.hasTargetBlock()) {
      List<RaytraceEvaluation> evaluations = new CopyOnWriteArrayList<>();

      Location lastPlayerLocation = movementData.lastInteractionPosition().toLocation(player.getWorld());
      Location currentLocation = movementData.interactionPosition().toLocation(player.getWorld());
      boolean highRisk = movementData.lastPosition().distance(movementData.position()) > 1;

      for (int i = 0; i < (highRisk ? 1 : 2); i++) {
        Location playerLocation;
        switch (i) {
          case 0:
            playerLocation = lastPlayerLocation;
            break;
          case 1:
            playerLocation = currentLocation;
            break;
          default:
            throw new IllegalStateException("Unexpected value: " + i);
        }

        Rotation facing = movementData.interactionFacing();
        playerLocation.setYaw(facing.yaw());
        playerLocation.setPitch(facing.pitch());
        Location playerLocationmdf = playerLocation.clone();
        playerLocationmdf.setYaw(movementData.lastRotationYaw);

        double[] possibleXDisplacements = new double[]{0, 0.01, -0.01, 0.02, -0.02, 0.03, -0.03};
        double[] possibleZDisplacements = new double[]{0, 0.01, -0.01, 0.02, -0.02, 0.03, -0.03};
        int numChecks = possibleXDisplacements.length * possibleZDisplacements.length;

        boolean estimateMouseDelayFix = interactionMeta.estimateMouseDelayFix;
        int index = 0;
        do {
          double xDisplacement = possibleXDisplacements[index / possibleZDisplacements.length];
          double zDisplacement = possibleZDisplacements[index % possibleZDisplacements.length];
          Location shiftedPlayerLocation = playerLocation.clone();
          Location shiftedPlayerLocationmdf = playerLocationmdf.clone();
          if (xDisplacement != 0 || zDisplacement != 0) {
            shiftedPlayerLocation.add(xDisplacement, 0, zDisplacement);
            shiftedPlayerLocationmdf.add(xDisplacement, 0, zDisplacement);
          }
          RaytraceEvaluation evaluation = singleRaytrace(user, interaction, estimateMouseDelayFix ? shiftedPlayerLocationmdf : shiftedPlayerLocation);
          if (evaluation == null) {
            return PreprocessResult.OK;
          }
          evaluations.add(evaluation);
          if (evaluation.isInvalid()) {
            // try again with mouse delay fix toggled differently
            estimateMouseDelayFix = !estimateMouseDelayFix;
            evaluation = singleRaytrace(user, interaction, estimateMouseDelayFix ? shiftedPlayerLocationmdf : shiftedPlayerLocation);
            if (evaluation == null) {
              // critical error, ignore the detection
              return PreprocessResult.OK;
            }
            evaluations.add(evaluation);
            if (evaluation.isValid()) {
//            interactionMeta.estimateMouseDelayFix = estimateMouseDelayFix;
              break;
            }
          } else {
            break;
          }
          index++;
          // Limit the amount of shifted locations granted when they are used excessively
          if (index > 8 && interactionMeta.speculativePositionsUsed > 8) {
            break;
          }
          if (index > 16 && interactionMeta.speculativePositionsUsed > 4) {
            break;
          }
        } while (index < numChecks);
      }

      RaytraceEvaluation bestRaytrace = evaluations.stream().filter(e -> !e.isInvalid()).findFirst().orElse(/* find random, is never empty and result is never null */ evaluations.get(0));
      boolean raytraceFailed = bestRaytrace.isInvalid();

      if (IntaveControl.DEBUG_INTERACTION) {
        if (raytraceFailed) {
          // check if target block appears in any raytrace
          boolean targetBlockAppears = evaluations.stream().anyMatch(e -> e.raycastResult() != null && e.raycastResult().getBlockPos().distanceTo(interaction.targetBlock()) < 0.1);
          boolean reverseRaytrace = reverseRaytrace(user, movementData.interactionPosition().add(0, movementData.eyeHeight(), 0), interaction);
          boolean incorrectButNotBadBlockFace = placementWasBehindTargetedBlock(user, interaction.targetBlock(), interaction.targetDirection().getIndex());
          boolean recentlyFlagged = System.currentTimeMillis() - metaOf(user).lastInteractionFlag < 10_000;

//          player.sendMessage(ChatColor.GRAY + "Preprocess failed " + (targetBlockAppears ? "but target block appears" : "and target block does not appear") + (reverseRaytrace ? " and reverse raytrace succeeded" : " and reverse raytrace failed"));

          if ((targetBlockAppears || reverseRaytrace || incorrectButNotBadBlockFace) && !recentlyFlagged) {
//            player.sendMessage(ChatColor.YELLOW + "Preprocess succeeded partially");
            return PreprocessResult.FAILED_MINOR;
          }

//          player.sendMessage(ChatColor.RED + "Preprocess failed");
        } else {
//          player.sendMessage(ChatColor.GREEN + "Preprocess succeeded");
        }
      }
      return raytraceFailed ? PreprocessResult.FAILED_CRITICAL : PreprocessResult.OK;
    }
    if (IntaveControl.DEBUG_INTERACTION) {
      user.sendMessage(ChatColor.GREEN + "No target block, preprocess succeeded");
    }
    return PreprocessResult.OK;
  }

  private enum PreprocessResult {
    OK,
    FAILED_MINOR,
    FAILED_CRITICAL,
    ENFORCE_ROUTING;

    public boolean checkPacketAfter() {
      return this == FAILED_MINOR || this == FAILED_CRITICAL || this == ENFORCE_ROUTING;
    }

    public boolean awaitMovement() {
      return this == FAILED_CRITICAL || this == ENFORCE_ROUTING;
    }
  }

  private boolean reverseRaytrace(User user, Position playerEyes, BlockInteraction interaction) {
    if (!interaction.hasTargetBlock()) {
      return false;
    }
//    user.player().sendMessage(interaction.targetBlock() + " ");
    RawVector3d playerEyesNativeVec = playerEyes.toNativeVec();
    List<Position> edges = edgesOf(interaction.targetBlock());
    Player player = user.player();
    World world = player.getWorld();
    for (Position from : edges) {
      double naturalDistance = from.distance(playerEyes);
      MovingObjectPosition mop = Raytracing.blockRayTrace(world, player, from.toNativeVec(), playerEyesNativeVec);
      double raytraceDistance = mop == null ? Double.MAX_VALUE : mop.hitVec.distanceTo(from.toNativeVec());
      if (raytraceDistance > naturalDistance) {
        return true;
      }
    }
    return false;
  }

  private List<Position> edgesOf(BlockPosition block) {
    List<Position> edges = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      edges.add(new Position(
        block.getX() + (i & 1),
        block.getY() + (i >> 1 & 1),
        block.getZ() + (i >> 2 & 1)
      ));
    }
    return edges;
  }

  private void processInteraction(
    BlockInteraction interaction,
    Location playerLocation,
    Location playerLocationmdf
  ) {
    if (interaction.entered()) {
      return;
    }
    interaction.enter();

    if (IntaveControl.DEBUG_INTERACTION_DISCREET && IntaveControl.INTERACTION_DEBUG_NAMES.contains(interaction.player().getName())) {
      System.out.println("[Intave/DID] PROC/" + interaction.type() + " " + interaction.itemTypeInHand() + " " + interaction.digType());
    }

    World world = interaction.world();
    Player player = interaction.player();

//    Synchronizer.synchronize(() -> {
//      player.sendMessage(ChatColor.GRAY + "Post processing " + interaction.type());
//    });

    User user = userOf(player);
    MetadataBundle meta = user.meta();
    ViolationMetadata violationMetadata = meta.violationLevel();
    InteractionMeta interactionMeta = metaOf(player);
    boolean usableItemInHand = ItemProperties.canItemBeUsed(user, interaction.itemInHand())
      && !ItemProperties.isPotion(interaction.itemTypeInHand());
    Location targetLocation = interaction.targetBlock().toLocation(world);

    if (interaction.digType() == STOP_DESTROY_BLOCK || interaction.digType() == ABORT_DESTROY_BLOCK) {
      interactionMeta.remainingBlockStart--;
    }
    if (!interaction.hasTargetBlock()) {
      interactionEmulator.emulate(interaction);
      if (interaction.shouldSendPacket()) {
        forwardInteractionToServer(interaction, null, null, null, false, false, false);
      }
      return;
    }

    if (interaction.shouldSendPacket() && user.receives(MessageChannel.DEBUG_PACKET_HOLD)) {
      user.sendMessage("%PH " + ChatColor.YELLOW + "Processing " + interaction.type().name() + " packet at " + (System.currentTimeMillis() % 1000));
    }

    Pose currentPose = user.meta().movement().pose();
    boolean sneakUncertainty = user.meta().protocol().delayedSneak() && (currentPose == Pose.STANDING || currentPose == Pose.CROUCHING);
    List<RaytraceEvaluation> evaluations = new CopyOnWriteArrayList<>();
    double[] possibleXDisplacements = new double[]{0, 0.005, -0.005, 0.01, -0.01, 0.03, -0.03, 0.06, -0.06};
    double[] possibleZDisplacements = new double[]{0, 0.005, -0.005, 0.01, -0.01, 0.03, -0.03, 0.06, -0.06};
    boolean ratelimited = false;
    int numChecks = possibleXDisplacements.length * possibleZDisplacements.length;

    int index = 0;
    boolean estimateMouseDelayFix = interactionMeta.estimateMouseDelayFix;
    for (int poses = 0; poses < (sneakUncertainty ? 2 : 1); poses++) {
	    POSE:{
	      Pose selectedPose = sneakUncertainty ? (poses == 0 ? Pose.STANDING : Pose.CROUCHING) : currentPose;
	      estimateMouseDelayFix = interactionMeta.estimateMouseDelayFix;
	      index = 0;
	      do {
	        double xDisplacement = possibleXDisplacements[index / possibleZDisplacements.length];
	        double zDisplacement = possibleZDisplacements[index % possibleZDisplacements.length];
	        Location shiftedPlayerLocation = playerLocation.clone();
	        Location shiftedPlayerLocationmdf = playerLocationmdf.clone();
	        if (xDisplacement != 0 || zDisplacement != 0) {
	          shiftedPlayerLocation.add(xDisplacement, 0, zDisplacement);
	          shiftedPlayerLocationmdf.add(xDisplacement, 0, zDisplacement);
	        }
	        RaytraceEvaluation evaluation = singleRaytrace(user, interaction, estimateMouseDelayFix ? shiftedPlayerLocationmdf : shiftedPlayerLocation, selectedPose);
	        if (evaluation == null) {
	          // critical error, ignore detection
	          if (interaction.targetBlock().toLocation(world).distance(player.getLocation()) < 6) {
	            forwardInteractionToServer(interaction, null, interaction.targetBlock().toLocation(world), interaction.targetBlock().toLocation(world), false, false, false);
	          }
	//          player.sendMessage(ChatColor.RED + "Critical error, interaction ignored");
	          return;
	        }
	        evaluations.add(evaluation);
	        if (evaluation.isInvalid()) {
	          // try again with mouse delay fix toggled differently
	          estimateMouseDelayFix = !estimateMouseDelayFix;
	          evaluation = singleRaytrace(user, interaction, estimateMouseDelayFix ? shiftedPlayerLocationmdf : shiftedPlayerLocation, selectedPose);
	          if (evaluation == null) {
	            // critical error, ignore the detection
	            if (interaction.targetBlock().toLocation(world).distance(player.getLocation()) < 6) {
	              forwardInteractionToServer(interaction, null, interaction.targetBlock().toLocation(world), interaction.targetBlock().toLocation(world), false, false, false);
	            }
	//            player.sendMessage(ChatColor.RED + "Critical error, interaction ignored");
	            return;
	          }
	          evaluations.add(evaluation);
	          if (evaluation.isValid()) {
	            interactionMeta.estimateMouseDelayFix = estimateMouseDelayFix;
	            break POSE;
	          }
	        } else {
	          break POSE;
	        }
	        index++;
	        // Limit the amount of shifted locations granted when they are used excessively
	        if (index > 8 && interactionMeta.speculativePositionsUsed > 8) {
	          ratelimited = true;
	          break;
	        }
	        if (index > 16 && interactionMeta.speculativePositionsUsed > 4) {
	          ratelimited = true;
	          break;
	        }
	      } while (index < numChecks);
	    }
    }

    if (index > 1) {
      // used a shifted location
      interactionMeta.speculativePositionsUsed += ratelimited || index == numChecks ? 0.005 : 1;
      if (System.currentTimeMillis() - interactionMeta.lastSpeculativePositionReset > 60_000) {
        interactionMeta.speculativePositionsUsed /= 2;
        interactionMeta.lastSpeculativePositionReset = System.currentTimeMillis();
      }
    }

    RaytraceEvaluation bestRaytrace = evaluations.stream().filter(e -> !e.isInvalid()).findFirst().orElse(/* find random, is never empty and result is never null */ evaluations.get(0));
    int bestIndex = evaluations.indexOf(bestRaytrace);
    interaction.setRaytraceResult(bestRaytrace.raycastResult());
    // this is bogus
    if (bestRaytrace.isValid() && bestRaytrace.facingCheckFailed() && !user.meta().abilities().inGameModeIncludePending(CREATIVE)) {
      violationMetadata.facingFailedCounter++;
    } else {
      violationMetadata.facingFailedCounter = 0;
    }

//    float yaw = playerLocation.getYaw();
//    float pitch = playerLocation.getPitch();

    boolean flag, mustCancelPacket;
    if (bestRaytrace.isValid()) {
      if (IntaveControl.DEBUG_INTERACTION_DISCREET && IntaveControl.INTERACTION_DEBUG_NAMES.contains(interaction.player().getName())) {
        System.out.println("[Intave/DID] PROC/" + interaction.type() + "/RAYTRACE_SUCCESS " + interaction.itemTypeInHand() + " " + interaction.digType());
      }
      // everything is fine
      decrementer.decrement(user, 0.25);
      boolean emulationFailed = interactionEmulator.emulate(interaction).denyForward();
      flag = mustCancelPacket = emulationFailed;
//      mustCancelPacket = emulationFailed;
//      Synchronizer.synchronize(() -> {
//        player.sendMessage(ChatColor.GREEN + "" + interaction.type() + "@"+user.blockStates().typeAt(targetLocation.getBlockX(), targetLocation.getBlockY(), targetLocation.getBlockZ())+ "   RAYCAST:" + formatPosition(bestRaytrace.raycastLocation) + " TOLD" + formatPosition(targetLocation) + " " +yaw + " " +pitch );
//      });
    } else {
      // raytrace failed
      MovingObjectPosition movingObjectPosition = bestRaytrace.raycastResult();
      Location location = estimateMouseDelayFix ? playerLocationmdf : playerLocation;
      boolean atLeastLookingAtBlock = movingObjectPosition != null && atLeastLookingAtBlock(user, location, targetLocation, movingObjectPosition);
      boolean doNotFlagType = interaction.digType() == ABORT_DESTROY_BLOCK || interaction.type() == EMPTY_INTERACT;
      flag = enabled() && raytraceEnabled && !doNotFlagType && performFlag(
        interaction, movingObjectPosition, targetLocation, bestRaytrace, atLeastLookingAtBlock, index
      );
      if (flag && IntaveControl.DUMP_BLOCK_HITBOX_ON_RIGHT_CLICK) {
        Block block = interaction.targetBlock().toLocation(world).getBlock();
        BlockCache blockStateAccess = user.blockCache();
        Material type = blockStateAccess.typeAt(block.getX(), block.getY(), block.getZ());
        int variant = blockStateAccess.variantIndexAt(block.getX(), block.getY(), block.getZ());
        BlockVariant properties = BlockVariantRegister.variantOf(type, variant);
        String propertyString = "{" + properties.propertyNames().stream().map(s -> s + ": " + properties.propertyOf(s)).collect(Collectors.joining(", ")) + "}";

//      Fluid fluid = Fluids.fluidAt(userOf(player), block.getX(), block.getY(), block.getZ());
        Fluid fluid = Fluids.fluidAt(userOf(player), block.getX(), block.getY(), block.getZ());
        user.sendMessage(ChatColor.GOLD + "" + type + "/" + variant + "." + propertyString + " f" + fluid + " -> " + blockStateAccess.collisionShapeAt(block.getX(), block.getY(), block.getZ()) + "/" + blockStateAccess.outlineShapeAt(block.getX(), block.getY(), block.getZ()));
      }
      mustCancelPacket = false;
      // As the interaction was not canceled for consumables, we have to do it now as the raytrace failed
      if (usableItemInHand && interaction.type() == InteractionType.INTERACT) {
        meta.inventory().releaseItemNextTick();

        if (user.receives(MessageChannel.DEBUG_ITEM_USE)) {
          user.sendMessage(IntavePlugin.prefix() + "Requesting item usage reset as " + ChatColor.RED + "raytrace failed ");
        }
      }
//      Synchronizer.synchronize(() -> {
//        player.sendMessage(ChatColor.RED + "" + interaction.type() + "@"+user.blockStates().typeAt(targetLocation.getBlockX(), targetLocation.getBlockY(), targetLocation.getBlockZ())+ "!!"+bestIndex+"   RAYCAST:" + formatPosition(bestRaytrace.raycastLocation) + " TOLD" + formatPosition(targetLocation) + " " + bestRaytrace.wrongBlockFace() + " " + yaw + " " + pitch);
//      });
      if (IntaveControl.DEBUG_INTERACTION_DISCREET && IntaveControl.INTERACTION_DEBUG_NAMES.contains(interaction.player().getName())) {
        System.out.println("[Intave/DID] PROC/" + interaction.type() + "/RAYTRACE_FAILED " + interaction.itemTypeInHand() + " " + interaction.digType() + " flag:" + flag);
      }
    }
    if (interaction.shouldSendPacket()/*!usableItemInHand || interaction.type() != InteractionType.INTERACT*/) {
      forwardInteractionToServer(interaction, bestRaytrace.raycastResult(), targetLocation, bestRaytrace.raycastLocation(), bestRaytrace.hitMiss(), flag, mustCancelPacket);
    } else if (flag) {
      if (IntaveControl.DEBUG_INTERACTION) {
//        player.sendMessage("Failed interaction with usableItemInHand item, but not forwarding");
      }
    }
  }

  public RaytraceEvaluation singleRaytrace(User user, BlockInteraction interaction, Location playerLocation) {
    return singleRaytrace(user, interaction, playerLocation, user.meta().movement().pose());
  }

  public RaytraceEvaluation singleRaytrace(User user, BlockInteraction interaction, Location playerLocation, Pose pose) {
    World world = interaction.world();
    Player player = interaction.player();
    MovingObjectPosition raycastResult;
    try {
      double eyeHeight = user.meta().movement().eyeHeight(pose);
      raycastResult = Raytracing.blockRayTrace(player, playerLocation, playerLocation,
        Raytracing.blockReachDistanceOf(user), eyeHeight, 1.0F);
    } catch (Exception exception) {
      return null;
    }
    boolean hitMiss = (raycastResult == null || raycastResult.hitVec == RawVector3d.ZERO);
    BlockPosition raycastVector = hitMiss ? BlockPosition.ORIGIN : raycastResult.getBlockPos();
    Location raycastLocation = raycastVector.toLocation(world);
    Location targetLocation = interaction.targetBlock().toLocation(world);
    return new RaytraceEvaluation(interaction, raycastResult, hitMiss, raycastLocation, targetLocation);
  }

  private void forwardInteractionToServer(
    BlockInteraction interaction,
    MovingObjectPosition raycastResult,
    Location targetLocation,
    Location raycastLocation,
    boolean hitMiss,
    boolean flag,
    boolean enforceCancel
  ) {
    Player player = interaction.player();
    User user = userOf(player);
    ResponseType response = interaction.type().response();
    BlockCache blockStateAccess = user.blockCache();
    if (enforceCancel) {
      response = ResponseType.CANCEL;
    }
    if (user.meta().movement().awaitTeleport) {
      flag = true;
    }
    boolean refreshBlocks = interaction.type() != InteractionType.INTERACT;
    boolean canBeReceivedAsIsWithoutProblems = interaction.digType() == ABORT_DESTROY_BLOCK;

    if (response == ResponseType.RAYTRACE_CAST) {
      if (hitMiss || raycastResult == null) {
        if (refreshBlocks && (targetLocation != null)) {
          refreshBlocksAround(user, targetLocation);
          blockStateAccess.invalidateOverride(targetLocation.getBlockX(), targetLocation.getBlockY(), targetLocation.getBlockZ());
        }
        if (canBeReceivedAsIsWithoutProblems) {
          interaction.replay();
        }
      } else {
        if (flag && !canBeReceivedAsIsWithoutProblems) {
          // check if player collides with placement location
          {
            World world = player.getWorld();
            Material material = user.meta().inventory().heldItemType();
            int dat = 0;
            boolean replace = BlockInteractionAccess.replacedOnPlacement(world, player, new BlockPosition(raycastLocation));
            Location placementLocation = replace ? raycastLocation : raycastLocation.clone().add(raycastResult.sideHit.directionVector().convertToBukkitVec());
            boolean raytraceCollidesWithPosition = material.isBlock() && Collision.playerInImaginaryBlock(
              user, user.meta().movement(), world,
              placementLocation.getBlockX(), placementLocation.getBlockY(), placementLocation.getBlockZ(),
              material, dat
            );
            if (raytraceCollidesWithPosition) {
              refreshBlocksAround(user, targetLocation);
              blockStateAccess.invalidateOverride(targetLocation.getBlockX(), targetLocation.getBlockY(), targetLocation.getBlockZ());
              return;
            }
          }
          interaction.replay(new BlockPosition(raycastLocation), raycastResult.sideHit);
        } else {
          interaction.replay();
        }
        if (refreshBlocks && flag) {
          refreshBlocksAround(user, targetLocation);
        }
      }
    } else {
      if (flag && !canBeReceivedAsIsWithoutProblems) {
        if (refreshBlocks) {
          refreshBlocksAround(user, targetLocation);
        }
      } else {
        interaction.replay();
      }
    }
  }

  private void refreshBlocksAround(User user, Location targetLocation) {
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
          Location placedBlock = targetLocation.clone().add(direction.normalVec());
          refreshBlock(user, placedBlock);
        }
      });
    }
  }

  private boolean performFlag(
    BlockInteraction interaction,
    MovingObjectPosition raycastResult,
    Location targetLocation,
    RaytraceEvaluation raytraceEval,
    boolean lookingAtBlock,
    int searches
  ) {
    Player player = interaction.player();
    User user = userOf(player);
    InteractionType type = interaction.type();
    Location raycastLocation = raytraceEval.raycastLocation();
    boolean hitMiss = raytraceEval.hitMiss();
    Block targetLocationBlock = VolatileBlockAccess.blockAccess(targetLocation);
    Block raycastLocationBlock = VolatileBlockAccess.blockAccess(raycastLocation);
    Material targetLocationBlockType = BlockTypeAccess.typeAccess(targetLocationBlock);
    Material raycastLocationBlockType = BlockTypeAccess.typeAccess(raycastLocationBlock);
    if (targetLocationBlockType == Material.AIR || raycastLocationBlockType == Material.AIR) {
      return true;
    }
    double vl = 0;
    boolean mustFlag = false;
    String messageKey, details;
    if (type == InteractionType.BREAK) {
      boolean longBreakDuration = BlockInteractionAccess.blockDamage(player, user.meta().inventory().heldItem(), interaction.targetBlock()) < 0.8;
      String typeName = shortenTypeName(targetLocationBlockType);
      String append = "";
      if (hitMiss || (raycastLocation.getBlockX() == 0 && raycastLocation.getBlockY() == 0 && raycastLocation.getBlockZ() == 0)) {
        append = "looking in air";
        vl = longBreakDuration ? 20 : 5;
      } else if (raycastLocation.distance(targetLocation) > 0) {
        String blockName = shortenTypeName(raycastLocationBlockType);
        if (raycastLocationBlockType == targetLocationBlockType) {
          blockName = "a different " + blockName;
        }
        append = "but looking at " + blockName + " block";
        vl = longBreakDuration ? 20 : 5;
      } else if (raytraceEval.wrongBlockFace()) {
        append = "invalid block face";
        vl = longBreakDuration ? 20 : 15;
      }
//      float blockDamage = BlockInteractionAccess.blockDamage(player, user.meta().inventory().heldItem(), interaction.targetBlock());
//      boolean instantBreak = blockDamage >= 1.0f || user.meta().abilities().inGameMode(CREATIVE);
//      if (instantBreak) {
//        vl = 0;
//      }
      if (lookingAtBlock) {
        double multiplier = trustFactorSetting("k-multiplier", player) / 100d;
        vl *= multiplier;
      }
      messageKey = "violation.break";
      details = typeName + " block, " + append;
      mustFlag = true;
    } else if (type == InteractionType.PLACE) {
      String typeAgainstName = shortenTypeName(targetLocationBlockType);
      String typeName = shortenTypeName(user.meta().inventory().heldItemType());
      boolean impossibleFacing = placementWasBehindTargetedBlock(user, targetLocationBlock, interaction.targetDirectionIndex());
      String append = "";
      if (hitMiss || raycastResult == null || (raycastLocation.getBlockX() == 0 && raycastLocation.getBlockY() == 0 && raycastLocation.getBlockZ() == 0)) {
        append = "looking in air";
        vl = 5;
      } else if (raycastLocation.distance(targetLocation) > 0) {
        String blockName = shortenTypeName(raycastLocationBlockType);
        if (raycastLocationBlockType == targetLocationBlockType) {
          blockName = "a different " + blockName;
        }
        append = "looking at " + blockName + " block";
        vl = 2.5;
      } else if (interaction.targetDirectionIndex() != raycastResult.sideHit.getIndex()) {
        vl = impossibleFacing ? 5 : 2.5;
        append = impossibleFacing ? "impossible block face" : "invalid block face";
      }
      if (lookingAtBlock && !impossibleFacing) {
        double multiplier = trustFactorSetting("k-multiplier", player) / 100d;
        vl *= multiplier;
      }
      messageKey = "violation.placement";
      details = typeName + " block on " + typeAgainstName + " block, " + append;
    } else {
      String typeAgainstName = shortenTypeName(targetLocationBlockType);
      messageKey = "violation.interaction";
      details = typeAgainstName + " block";
      mustFlag = true;
      vl = 0;
    }
    if (user.trustFactor().atLeast(TrustFactor.BYPASS)) {
      mustFlag = false;
    }
    if (user.meta().movement().awaitTeleport) {
      mustFlag = true;
    }

    Map<String, String> granulars = new LinkedHashMap<>();
    granulars.put("type", type.name());
    granulars.put("rays", String.valueOf(searches));
    granulars.put("expected_block", MathHelper.formatPosition(targetLocation));
    granulars.put("expected_direction", interaction.targetDirection().name());
    granulars.put("actual_block", MathHelper.formatPosition(raycastLocation));
    granulars.put("actual_direction", raycastResult == null ? "null" : raycastResult.sideHit.name());

    boolean shouldCounterFlag = false;
    if (vl >= 0.1) {
      Violation violation = Violation.builderFor(Interaction.class)
        .forPlayer(player).withTranslatedMessage(messageKey).withDetails(details)
        .withVL(vl).withGranulars(granulars).build();
      ViolationContext violationContext = Modules.violationProcessor().processViolation(violation);
      shouldCounterFlag = violationContext.shouldCounterThreat();
    }
    metaOf(user).lastInteractionFlag = System.currentTimeMillis();
    return shouldCounterFlag || mustFlag;
  }

  private boolean placementWasBehindTargetedBlock(User user, Block targetBlock, int index) {
    Position playerPos = user.meta().movement().position();
    if (playerPos == null || index > 10) {
      return false;
    }
    BlockPosition targetBlockPos = new BlockPosition(targetBlock.getLocation().clone());
    return placementWasBehindTargetedBlock(user, targetBlockPos, index);
  }

  private boolean placementWasBehindTargetedBlock(User user, BlockPosition targetBlockPos, int index) {
    Position playerPos = user.meta().movement().position();
    if (playerPos == null || index > 10) {
      return false;
    }
    Direction direction = Direction.getFront(index);
    BlockPosition placedBlockPos = targetBlockPos.offset(direction);
    return horizontalDistance(placedBlockPos, playerPos) > horizontalDistance(targetBlockPos, playerPos) ||
      verticalDistance(placedBlockPos, playerPos) > verticalDistance(targetBlockPos, playerPos);
  }

  private double horizontalDistance(BlockPosition pos, Position playerPos) {
    return Math.sqrt(Math.pow(pos.getX() - playerPos.getX(), 2) + Math.pow(pos.getZ() - playerPos.getZ(), 2));
  }

  private double verticalDistance(BlockPosition pos, Position playerPos) {
    return Math.abs(pos.getY() - playerPos.getY());
  }

  @OnSend
  public void clearInvalidBreakingUpdates(User viewer, MutableBlockBreakAnimationPacket packet) {
    User breakingUser = UserRepository.findByEntityId(viewer, packet.entityId());
    if (breakingUser != null && !metaOf(breakingUser).isBreakingBlock) {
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

  private boolean atLeastLookingAtBlock(User user, Location location, Location targetBlockLocation, MovingObjectPosition movingObjectPosition) {
    RawVector3d hitVec = movingObjectPosition.hitVec;
    BoundingBox targetBlockBox = new BoundingBox(
      targetBlockLocation.getBlockX(),
      targetBlockLocation.getBlockY(),
      targetBlockLocation.getBlockZ(),
      targetBlockLocation.getBlockX() + 1,
      targetBlockLocation.getBlockY() + 1,
      targetBlockLocation.getBlockZ() + 1
    ).grow(0.1);
    RawVector3d origin = Raytracing.resolvePositionEyes(location, location, user.meta().movement().eyeHeight(), 1f);
    RawVector3d directionVector = hitVec.subtract(origin).normalize().scale(0.2);
    RawVector3d itrVector = origin.scale(1);
    if (targetBlockBox.isVecInside(hitVec)) {
      return true;
    } else {
      int i = 0;
      while (origin.distanceTo(itrVector) < 4 && i < 50) {
        itrVector = itrVector.add(directionVector);
        if (targetBlockBox.isVecInside(itrVector)) {
          return true;
        }
        i++;
      }
    }
    return false;
  }

  private String shortenTypeName(Material type) {
    return type.name().toLowerCase().replace("_", "").replace("block", "");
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
    final List<BlockInteraction> interactionList = new CopyOnWriteArrayList<>();
    public boolean estimateMouseDelayFix = false;
    public volatile boolean isBreakingBlock = false;
    public long remainingBlockStart = 0;
    public double speculativePositionsUsed = 0;
    public long lastSpeculativePositionReset = 0;

    public long nextInteractionId;
    public long lastProcessedInteractionId;

    public long lastInteractionFlag = 0;

    public BlockInteraction speculativeInteraction = null;
  }
}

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

package de.jpx3.intave.check.interaction.interaction;

import ac.intave.access.event.IntaveBucketActionPermissionEvent.BucketAction;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.state.property.BlockStateProperties;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.check.EventProcessor;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.module.nayoro.SampleTypes;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.world.permission.WorldPermission;
import org.bukkit.event.block.BlockPlaceEvent;

import static de.jpx3.intave.IntaveControl.DUMP_BLOCK_HITBOX_ON_RIGHT_CLICK;
import static de.jpx3.intave.IntaveControl.REMOVE_PLACED_BLOCKS_WITH_DELAY;
import static de.jpx3.intave.check.movement.environment.MoveMetric.BLOCK_PLACEMENT;
import static de.jpx3.intave.check.movement.environment.MoveMetric.NEARBY_COLLISION_INACCURACY;

public final class InteractionEmulator implements EventProcessor {
  public InteractionEmulator(IntavePlugin plugin) {
    plugin.eventLinker().registerEventsIn(this);
  }

  @BukkitEventSubscription(ignoreCancelled = true)
  public void onPre(BlockPlaceEvent place) {
    if (REMOVE_PLACED_BLOCKS_WITH_DELAY) {
      User user = UserRepository.userOf(place.getPlayer());
      Synchronizer.synchronizeDelayed(user, () -> place.getBlockPlaced().setType(org.bukkit.Material.AIR), 20 * 5);
    }
  }

  public EmulationResult emulate(BlockInteraction interaction) {
    if (interaction.hasBeenEmulated() || !interaction.belongsToCurrentWorld()) {
      return EmulationResult.FAILED_NON_CRITICAL;
    }
    interaction.setEmulated();
    User user = interaction.user();
    InteractionType interactionType = interaction.type();
    switch (interactionType) {
      case PLACE:
        return emulatePlacement(user, interaction);
      case INTERACT:
        return emulateInteraction(user, interaction);
      case START_BREAK:
        return EmulationResult.SUCCEEDED;
      case EMPTY_INTERACT:
        return EmulationResult.SUCCEEDED;
      case BREAK:
        return emulateBreak(user, interaction);
      default:
        return EmulationResult.FAILED_NON_CRITICAL;
    }
  }

  public void undo(BlockInteraction interaction) {
    if (interaction.belongsToCurrentWorld() && interaction.wasPlacementEmulated()) {
      interaction.user().discardBlockPrediction(interaction.emulationBlockPosition());
    }
  }

  private EmulationResult emulateBreak(User user, BlockInteraction interaction) {
    BlockPosition blockPosition = interaction.targetBlock();
    boolean access = WorldPermission.blockBreakPermission(user, blockPosition);
    if (access) {
      BlockView blockStateAccess = user.blocks();

      Position verifiedPosition = user.meta().movement().verifiedPosition();
      if (verifiedPosition.distance(blockPosition) < 2
        && blockPosition.getY() < verifiedPosition.getBlockY()) {
        user.meta().movement().activeTick(NEARBY_COLLISION_INACCURACY);
      }

      BlockState state = blockStateAccess.stateAt(blockPosition);
      Material material = state.material();
      if (material == Material.COBWEB) {
        boolean playerInsideWeb =
          Collision.playerInImaginaryBlock(
            user, user.meta().movement(), blockPosition, Blocks.forProtocol(user.protocolVersion()).get(Material.STONE).defaultBlockState());
        if (playerInsideWeb) {
          user.meta().movement().checkWebStateAgainNextTick = true;
        }
      }
      int sequence = interaction.sequenceNumber();
      boolean predicted = user.meta().protocol().clientSpeculativeBlocks() && sequence >= 0
        && (interaction.digType() == PlayerDigAction.STOP_DESTROY_BLOCK
          || interaction.digType() == PlayerDigAction.START_DESTROY_BLOCK);
      BlockState replacement = !material.isLiquid() && state.fluid().isOfWater()
        ? Blocks.forProtocol(user.protocolVersion()).get(Material.WATER).defaultBlockState() : Blocks.AIR.defaultBlockState();
      user.predictBlock(blockPosition, replacement, predicted ? sequence : -1);
    }
    return access ? EmulationResult.SUCCEEDED : EmulationResult.FAILED_CRITICAL;
  }

  private EmulationResult emulatePlacement(User user, BlockInteraction interaction) {
    BlockPosition target = interaction.targetBlock();

    if (System.currentTimeMillis() - user.meta().violationLevel().lastBlockPlaceDenyRequest < 1250) {
      return EmulationResult.FAILED_CRITICAL;
    }

    Material itemTypeInHand = interaction.itemTypeInHand();

    BlockPlacement result = BlockPlacement.resolve(user, itemTypeInHand, target, interaction.targetDirection(),
      interaction.facingY(), interaction.inside());
    if (result == null || result.intersectsPlayer(user)) {
      return EmulationResult.FAILED_NON_CRITICAL;
    }
    BlockPosition placement = result.position;
    boolean replace = placement.equals(target);
    Material placedBlockType = result.state.material();
    PlayerHand hand = interaction.hand();
    boolean access = WorldPermission.blockPlacePermission(
      user, hand == null || hand == PlayerHand.MAIN_HAND, placement, interaction.targetDirection(), result.state
    );
    if (access) {
      MovementMetadata movement = user.meta().movement();
      if (placedBlockType == Material.COBWEB) {
        movement.checkWebStateAgainNextTick = true;
      }

      if (!movement.placementTrustChain.tryAction(placement, target)) {
        return EmulationResult.FAILED_CRITICAL;
      }

      movement.activeTick(BLOCK_PLACEMENT);
      user.predictBlock(placement, result.state, predictionSequence(user, interaction));
      interaction.markPlacementEmulated();
      interaction.setEmulationPosition(placement);

      Nayoro nayoro = Modules.nayoro();
      Position eyePosition = Position.of(
        movement.positionX,
        movement.positionY + movement.eyeHeight(),
        movement.positionZ
      );
      Position endOfRaytrace = Position.mutableEmpty();
      if (interaction.hasRaytraceResult()) {
        MovingObjectPosition movingObjectPosition = interaction.raytraceResult();
        endOfRaytrace = movingObjectPosition.hitVec.toPosition();
      }
      ac.intave.samples.event.BlockPlaceEvent placeEvent = ac.intave.samples.event.BlockPlaceEvent.create(
        SampleTypes.position(placement.toPosition()),
        replace ? null : SampleTypes.position(target.toPosition()),
        SampleTypes.direction(interaction.targetDirection()),
        SampleTypes.rotation(movement.rotation()),
        SampleTypes.position(eyePosition), SampleTypes.position(endOfRaytrace),
        SampleTypes.hand(interaction.hand()),
        interaction.itemTypeInHand().name(),
        interaction.itemAmount(),
        SampleTypes.vector(new RawVector3d(interaction.facingX(), interaction.facingY(), interaction.facingZ()))
      );
      nayoro.emit(user, placeEvent);
      return EmulationResult.SUCCEEDED;
    } else {
      return EmulationResult.FAILED_CRITICAL;
    }
  }

  private int predictionSequence(User user, BlockInteraction interaction) {
    return user.meta().protocol().clientSpeculativeBlocks() ? interaction.sequenceNumber() : -1;
  }

  private EmulationResult emulateInteraction(User user, BlockInteraction interaction) {
    BlockPosition target = interaction.targetBlock();
    if (target == null) {
      return EmulationResult.SUCCEEDED;
    }
    BlockView blocks = user.blocks();
    BlockState clicked = blocks.stateAt(target);
    int sequence = predictionSequence(user, interaction);
    if (DUMP_BLOCK_HITBOX_ON_RIGHT_CLICK) {
      user.sendMessage(clicked + " fluid " + clicked.fluid() + " collision " + blocks.collisionShapeAt(target)
        + " outline " + blocks.outlineShapeAt(target));
    }
    Material item = interaction.itemTypeInHand();
    if ((item.isAir() || !user.meta().movement().isSneaking()) && clicked.block().interact(user, clicked, target, sequence)) {
      return EmulationResult.SUCCEEDED;
    }
    BlockPosition adjacent = target.offset(interaction.targetDirection());
    switch (item) {
      case BUCKET:
        BlockPosition source = target;
        BlockState drained = clicked.block().drainedState(clicked);
        if (drained == null) {
          source = adjacent;
          BlockState neighbor = blocks.stateAt(adjacent);
          drained = neighbor.block().drainedState(neighbor);
        }
        if (drained != null && WorldPermission.bucketActionPermission(user, BucketAction.FILL_BUCKET, source, item)) {
          user.predictBlock(source, drained, sequence);
        }
        break;
      case WATER_BUCKET:
      case LAVA_BUCKET:
      case POWDER_SNOW_BUCKET:
        if (!user.meta().abilities().inGameMode(GameMode.ADVENTURE)
          && WorldPermission.bucketActionPermission(user, BucketAction.EMPTY_BUCKET, target, item)) {
          if (item == Material.WATER_BUCKET && clicked.block().canWaterlog(clicked)) {
            user.predictBlock(target, clicked.withProperty(BlockStateProperties.WATERLOGGED, true), sequence);
          } else if (blocks.stateAt(adjacent).material().isReplaceable()) {
            Material contents = item == Material.POWDER_SNOW_BUCKET ? Material.POWDER_SNOW
              : item == Material.WATER_BUCKET ? Material.WATER : Material.LAVA;
            user.predictBlock(adjacent, Blocks.forProtocol(user.protocolVersion()).get(contents).defaultBlockState(), sequence);
          }
        }
        break;
      case FLINT_AND_STEEL:
        if (clicked.material() == Material.TNT) {
          user.predictBlock(target, Blocks.AIR.defaultBlockState(), sequence);
        }
        break;
      default:
        break;
    }
    return EmulationResult.SUCCEEDED;
  }
}

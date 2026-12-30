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

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.block.access.BlockInteractionAccess;
import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.type.BlockTypeAccess;
import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.ItemUseRequest;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.MovingObjectPosition;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.InventoryMetadata;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.OptionalInt;

import static de.jpx3.intave.check.interaction.interaction.InteractionType.*;

public final class BlockPlacementCheck extends CheckPart<Interaction> {
  public BlockPlacementCheck(Interaction interaction) {
    super(interaction);
  }

  public BlockInteraction prepare(User user, Cancellable cancellable, ItemUseRequest packet, Interaction.InteractionMeta meta) {
    InventoryMetadata inventory = user.meta().inventory();
    OptionalInt sequence = packet.sequenceNumber();
    inventory.lastBlockSequenceNumber = sequence.orElseGet(() -> user.meta().connection().simulatedBlockAckNum++);

    BlockPosition target = packet.blockPosition();
    if (target == null || user.meta().movement().isInVehicle()) return null;

    int face = packet.directionId();
    RawVector3d hit = packet.hitPosition();
    float x = hit == null ? -1 : (float) hit.x();
    float y = hit == null ? -1 : (float) hit.y();
    float z = hit == null ? -1 : (float) hit.z();
    if (Float.isNaN(x) || Float.isNaN(y) || Float.isNaN(z)) {
      sequence.ifPresent(value -> parentCheck().acknowledgeBlockChange(user, value));
      cancellable.setCancelled(true);
      return null;
    }

    boolean directItemUse = face == 255 || packet.isDirectItemUseRequest();
    if (!directItemUse && !user.canInspectBlockTarget(target)) {
      sequence.ifPresent(value -> parentCheck().acknowledgeBlockChange(user, value));
      cancellable.setCancelled(true);
      return null;
    }

    Player player = user.player();
    World world = player.getWorld();
    PlayerHand hand = packet.hand();
    if (hand == null) hand = PlayerHand.MAIN_HAND;
    ItemStack item = inventory.playerInventory().interactionItem(hand);
    Material itemType = item == null ? Material.AIR : item.bukkitMaterial().orElse(Material.AIR);

    InteractionType type;
    if (directItemUse) {
      type = EMPTY_INTERACT;
    } else {
      Material clicked = VolatileBlockAccess.typeAccess(user, target);
      if (clicked == Material.WHEAT || clicked == BlockTypeAccess.FARMLAND) return null;

      boolean replace = BlockInteractionAccess.replacedOnPlacement(user, world, target, itemType);
      BlockPosition placement = parentCheck().emulator().placementPosition(
        user.blockCache(), itemType, Direction.getFront(face), target, replace
      );
      Material present = user.blockCache().typeAt(placement);
      boolean placing = itemType != Material.AIR && itemType != present
        && !user.meta().abilities().inGameMode(GameMode.ADVENTURE)
        && !BlockInteractionAccess.isClickable(clicked)
        && itemType.isBlock() && !collides(user, world, placement, itemType);
      type = placing ? PLACE : INTERACT;
      if (IntaveControl.DEBUG_INTERACTION) {
        user.sendMessage(type + " " + itemType + " " + face + " " + present + "/" + itemType);
      }
    }
    BlockInteraction interaction = new BlockInteraction(
      meta.nextInteractionId++, null, world, player, target, face, type, itemType, item, hand, null,
      x, y, z, sequence.orElse(-1)
    );
    // A cooldown or slot switch can change usability before the deferred raytrace.
    if (type != EMPTY_INTERACT && !ItemProperties.isPotion(itemType) && ItemProperties.clientUseProfile(user, item) != null) {
      interaction.allowImmediateItemUse();
    }
    return interaction;
  }

  public void checkEmulation(User user, Cancellable cancellable, BlockInteraction interaction) {
    boolean denied = parentCheck().emulator().emulate(interaction).denyForward();
    if (IntaveControl.DEBUG_INTERACTION_DISCREET && IntaveControl.INTERACTION_DEBUG_NAMES.contains(user.name())) {
      System.out.println("[Intave/DID] PLACE/INITIAL/PREPRO/EMU_" + (denied ? "FAILED " : "SUCCESS ")
        + interaction.type() + " " + interaction.itemTypeInHand() + " " + interaction.targetDirectionIndex()
        + " " + interaction.targetBlock().getY());
    }
    if (!denied) return;
    Correction correction = Correction.builderFor(Interaction.class)
      .withType(interaction.type().preventionType())
      .withReason("emulation_failed")
      .withDetails(interaction.itemTypeInHand().name())
      .build();
    parentCheck().cancelPlacement(user, cancellable, interaction, correction);
    if (parentCheck().raytraceEnabled()) {
      Violation violation = Violation.builderFor(Interaction.class)
        .forUser(user)
        .withVL(0)
        .withTranslatedMessage("violation.placementError")
        .withDetails("emulation failed for " + interaction.type() + " with " + interaction.itemTypeInHand()
          + " in hand, direction " + interaction.targetDirectionIndex() + " at y " + interaction.targetBlock().getY())
        .build();
      Modules.violationProcessor().processViolation(violation);
    }
  }

  public boolean collidesAtRaycast(User user, MovingObjectPosition hit, Material material) {
    if (material == Material.AIR || !material.isBlock()) return false;
    Player player = user.player();
    World world = player.getWorld();
    BlockPosition target = hit.getBlockPos();
    BlockPosition placement = BlockInteractionAccess.replacedOnPlacement(user, world, target, material)
      ? target : target.offset(hit.sideHit);
    return collides(user, world, placement, material);
  }

  private boolean collides(User user, World world, BlockPosition placement, Material material) {
    return Collision.playerInImaginaryBlock(user, user.meta().movement(), world,
      placement.getX(), placement.getY(), placement.getZ(), material, 0);
  }

  @Nullable Violation.Builder violationForMiss(
    User user, RaytraceEvaluation trace, boolean lookingAtTarget, String placement, @Nullable String hitName
  ) {
    boolean impossibleFacing = placedBehindTarget(user, trace.origin());
    String reason;
    double vl;
    if (hitName == null) {
      reason = "looking in air";
      vl = 5;
    } else if (trace.positionMismatch()) {
      reason = "looking at " + hitName + " block";
      vl = 2.5;
    } else if (trace.wrongBlockFace()) {
      reason = impossibleFacing ? "impossible block face" : "invalid block face";
      vl = impossibleFacing ? 5 : 2.5;
    } else {
      return null;
    }
    if (lookingAtTarget && !impossibleFacing) {
      vl *= trustFactorSetting("k-multiplier", user.player()) / 100d;
    }
    if (vl < 0.1) return null;
    return Violation.builderFor(Interaction.class).forUser(user)
      .withTranslatedMessage("violation.placement")
      .withDetails(placement + ", " + reason)
      .withVL(vl);
  }

  boolean placedBehindTarget(User user, BlockInteraction interaction) {
    Position player = user.meta().movement().position();
    if (player == null || interaction.targetDirectionIndex() > 10) return false;
    BlockPosition target = interaction.targetBlock();
    BlockPosition placed = target.offset(interaction.targetDirection());
    return horizontalDistance(placed, player) > horizontalDistance(target, player)
      || verticalDistance(placed, player) > verticalDistance(target, player);
  }

  private double horizontalDistance(BlockPosition pos, Position playerPos) {
    return Math.sqrt(Math.pow(pos.getX() - playerPos.getX(), 2) + Math.pow(pos.getZ() - playerPos.getZ(), 2));
  }

  private double verticalDistance(BlockPosition pos, Position playerPos) {
    return Math.abs(pos.getY() - playerPos.getY());
  }
}

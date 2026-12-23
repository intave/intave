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
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.ItemUseRequest;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.MovingObjectPosition;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.InventoryMetadata;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.inventory.ItemStack;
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
    RawVector3d hit = user.meta().protocol().sendsFacings() ? packet.hitPosition() : null;
    float x = hit == null ? -1 : (float) hit.x();
    float y = hit == null ? -1 : (float) hit.y();
    float z = hit == null ? -1 : (float) hit.z();
    if (Float.isNaN(x) || Float.isNaN(y) || Float.isNaN(z)) {
      sequence.ifPresent(value -> parentCheck().acknowledgeBlockChange(user, value));
      cancellable.setCancelled(true);
      return null;
    }

    Material clicked = VolatileBlockAccess.typeAccess(user, target);
    if (clicked == Material.WHEAT || clicked == BlockTypeAccess.FARMLAND) return null;

    Player player = user.player();
    World world = player.getWorld();
    PlayerHand hand = packet.hand();
    if (hand == null) hand = PlayerHand.MAIN_HAND;
    ItemStack item = inventory.itemInHand(hand);
    Material itemType = item == null || (hand == PlayerHand.OFF_HAND && item.getAmount() == 0) ? Material.AIR : item.getType();
    if (itemType == null) itemType = Material.AIR;

    Location placement = parentCheck().emulator().placementLocation(
      world, player, user.blockCache(), itemType, Direction.getFront(face), target.toLocation(world)
    );
    Material present = user.blockCache().typeAt(placement.getBlockX(), placement.getBlockY(), placement.getBlockZ());
    boolean placing = itemType != Material.AIR && itemType.isBlock()
      && !BlockInteractionAccess.isClickable(clicked)
      && !collides(user, placement, itemType)
      && itemType != present
      && !user.meta().abilities().inGameMode(GameMode.ADVENTURE);
    InteractionType type = face == 255 ? EMPTY_INTERACT : (placing ? PLACE : INTERACT);
    if (IntaveControl.DEBUG_INTERACTION) {
      user.sendMessage(type + " " + itemType + " " + face + " " + present + "/" + itemType);
    }
    return new BlockInteraction(
      meta.nextInteractionId++, null, world, player, target, face, type, itemType, item, hand, null,
      x, y, z, sequence.orElse(-1)
    );
  }

  public boolean shouldHold(User user, BlockInteraction interaction) {
    // Let usable items reach the server immediately, even when the target needs a second look.
    return interaction.type() == EMPTY_INTERACT
      || !ItemProperties.canItemBeUsed(user, user.meta().inventory().heldItem())
      || ItemProperties.isPotion(interaction.itemTypeInHand());
  }

  public void checkEmulation(User user, Cancellable cancellable, BlockInteraction interaction) {
    boolean denied = parentCheck().emulator().emulate(interaction).denyForward();
    if (IntaveControl.DEBUG_INTERACTION_DISCREET && IntaveControl.INTERACTION_DEBUG_NAMES.contains(user.player().getName())) {
      System.out.println("[Intave/DID] PLACE/INITIAL/PREPRO/EMU_" + (denied ? "FAILED " : "SUCCESS ")
        + interaction.type() + " " + interaction.itemTypeInHand() + " " + interaction.targetDirectionIndex()
        + " " + interaction.targetBlock().getY());
    }
    if (!denied) return;
    parentCheck().cancelPlacement(user, cancellable, interaction);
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

  public boolean collidesAtRaycast(User user, MovingObjectPosition hit) {
    Material material = user.meta().inventory().heldItemType();
    if (!material.isBlock()) return false;
    Player player = user.player();
    World world = player.getWorld();
    BlockPosition target = hit.getBlockPos();
    Location placement = target.toLocation(world);
    if (!BlockInteractionAccess.replacedOnPlacement(world, player, target)) {
      placement.add(hit.sideHit.directionVector().convertToBukkitVec());
    }
    return collides(user, placement, material);
  }

  private boolean collides(User user, Location placement, Material material) {
    return Collision.playerInImaginaryBlock(user, user.meta().movement(), placement.getWorld(),
      placement.getBlockX(), placement.getBlockY(), placement.getBlockZ(), material, 0);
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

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
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.type.BlockTypeAccess;
import de.jpx3.intave.block.variant.BlockVariant;
import de.jpx3.intave.block.variant.BlockVariantRegister;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.user.meta.ViolationMetadata;
import de.jpx3.intave.world.raytrace.Raytracing;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static de.jpx3.intave.check.interaction.interaction.InteractionType.*;
import static de.jpx3.intave.share.GameMode.CREATIVE;
import static de.jpx3.intave.share.PlayerDigAction.ABORT_DESTROY_BLOCK;

public final class BlockRaytraceCheck extends MetaCheckPart<Interaction, BlockRaytraceCheck.RaytraceMeta> {
  private static final double[] INITIAL_OFFSETS = {0, 0.01, -0.01, 0.02, -0.02, 0.03, -0.03};
  private static final double[] FINAL_OFFSETS = {0, 0.005, -0.005, 0.01, -0.01, 0.03, -0.03, 0.06, -0.06};
  private final BlockBreakCheck breaking;
  private final BlockPlacementCheck placement;
  private final CheckViolationLevelDecrementer decrementer;

  public BlockRaytraceCheck(Interaction interaction, BlockBreakCheck breaking, BlockPlacementCheck placement) {
    super(interaction, RaytraceMeta.class);
    this.breaking = breaking;
    this.placement = placement;
    this.decrementer = new CheckViolationLevelDecrementer(interaction, 1);
  }

  public enum PreprocessResult {
    OK, FAILED_MINOR, FAILED_CRITICAL, ENFORCE_ROUTING
  }

  public enum Decision {
    ALLOW, CORRECT, CANCEL, DISCARD
  }

  public static final class RaytraceMeta extends CheckCustomMetadata {
    private boolean estimateMouseDelayFix;
    private double speculativePositionsUsed;
    private long lastSpeculativePositionReset;
    private long lastInteractionFlag;
  }

  public PreprocessResult preprocess(User user, BlockInteraction interaction) {
    if (interaction.type() == START_BREAK && interaction.digType() == ABORT_DESTROY_BLOCK) {
      return PreprocessResult.OK;
    }
    if (!interaction.hasTargetBlock()) {
      if (IntaveControl.DEBUG_INTERACTION) {
        user.sendMessage(ChatColor.GREEN + "No target block, preprocess succeeded");
      }
      return PreprocessResult.OK;
    }

    MovementMetadata movement = user.meta().movement();
    Search search = new Search(user, interaction);
    World world = interaction.world();
    Rotation facing = movement.interactionFacing();
    boolean highRisk = movement.lastPosition().distance(movement.position()) > 1;
    for (int i = 0; i < (highRisk ? 1 : 2); i++) {
      Location current = (i == 0 ? movement.lastInteractionPosition() : movement.interactionPosition()).toLocation(world);
      current.setYaw(facing.yaw());
      current.setPitch(facing.pitch());
      Location previousYaw = current.clone();
      previousYaw.setYaw(movement.lastRotationYaw);
      if (!search.trace(current, previousYaw, movement.pose(), INITIAL_OFFSETS, false)) {
        return PreprocessResult.OK;
      }
    }
    if (search.best.isValid()) return PreprocessResult.OK;
    if (IntaveControl.DEBUG_INTERACTION) {
      Position eyes = movement.interactionPosition().add(0, movement.eyeHeight(), 0);
      boolean visible = search.targetSeen || reverseRaytrace(user, eyes, interaction)
        || placement.placedBehindTarget(user, interaction);
      if (visible && System.currentTimeMillis() - search.meta.lastInteractionFlag >= 10_000) {
        return PreprocessResult.FAILED_MINOR;
      }
    }
    return PreprocessResult.FAILED_CRITICAL;
  }

  public Decision check(User user, BlockInteraction interaction, Location current, Location previousYaw) {
    Pose pose = user.meta().movement().pose();
    boolean delayedSneak = user.meta().protocol().delayedSneak() && (pose == Pose.STANDING || pose == Pose.CROUCHING);
    Search search = new Search(user, interaction);
    for (int i = 0; i < (delayedSneak ? 2 : 1); i++) {
      Pose candidate = delayedSneak ? (i == 0 ? Pose.STANDING : Pose.CROUCHING) : pose;
      if (!search.trace(current, previousYaw, candidate, FINAL_OFFSETS, true)) {
        // Preserve the short-range fallback when a block cannot be raytraced.
        Location target = interaction.targetBlock().toLocation(interaction.world());
        return target.distance(user.player().getLocation()) < 6 ? Decision.ALLOW : Decision.DISCARD;
      }
    }
    search.recordDisplacements();

    RaytraceEvaluation best = search.best;
    interaction.setRaytraceResult(best.raycastResult());
    ViolationMetadata violations = user.meta().violationLevel();
    if (best.isValid() && best.facingCheckFailed() && !user.meta().abilities().inGameModeIncludePending(CREATIVE)) {
      violations.facingFailedCounter++;
    } else {
      violations.facingFailedCounter = 0;
    }

    Decision decision;
    if (best.isValid()) {
      if (IntaveControl.DEBUG_INTERACTION_DISCREET && IntaveControl.INTERACTION_DEBUG_NAMES.contains(user.player().getName())) {
        System.out.println("[Intave/DID] PROC/" + interaction.type() + "/RAYTRACE_SUCCESS " + interaction.itemTypeInHand() + " " + interaction.digType());
      }
      decrementer.decrement(user, 0.25);
      decision = parentCheck().emulator().emulate(interaction).denyForward() ? Decision.CANCEL : Decision.ALLOW;
    } else {
      Location origin = search.previousYawFirst ? previousYaw : current;
      decision = handleMiss(user, best, origin, search.index);
    }
    return interaction.shouldSendPacket() ? decision : Decision.DISCARD;
  }

  private Decision handleMiss(User user, RaytraceEvaluation evaluation, Location origin, int searches) {
    BlockInteraction interaction = evaluation.origin();
    boolean checkable = interaction.digType() != ABORT_DESTROY_BLOCK && interaction.type() != EMPTY_INTERACT;
    boolean flag = enabled() && parentCheck().raytraceEnabled() && checkable && performFlag(user, evaluation, origin, searches);
    if (flag && IntaveControl.DUMP_BLOCK_HITBOX_ON_RIGHT_CLICK) {
      dumpHitbox(user, evaluation.targetLocation().getBlock());
    }

    if (interaction.type() == INTERACT && ItemProperties.canItemBeUsed(user, interaction.itemInHand())
      && !ItemProperties.isPotion(interaction.itemTypeInHand())) {
      // Usable items have already been forwarded while the raytrace was pending.
      user.meta().inventory().releaseItemNextTick();
      if (user.receives(MessageChannel.DEBUG_ITEM_USE)) {
        user.sendMessage(IntavePlugin.prefix() + "Requesting item usage reset as " + ChatColor.RED + "raytrace failed ");
      }
    }
    if (IntaveControl.DEBUG_INTERACTION_DISCREET && IntaveControl.INTERACTION_DEBUG_NAMES.contains(user.player().getName())) {
      System.out.println("[Intave/DID] PROC/" + interaction.type() + "/RAYTRACE_FAILED " + interaction.itemTypeInHand() + " " + interaction.digType() + " flag:" + flag);
    }
    return flag ? Decision.CORRECT : Decision.ALLOW;
  }

  private void dumpHitbox(User user, Block block) {
    BlockCache blockStateAccess = user.blockCache();
    Material type = blockStateAccess.typeAt(block.getX(), block.getY(), block.getZ());
    int variant = blockStateAccess.variantIndexAt(block.getX(), block.getY(), block.getZ());
    BlockVariant properties = BlockVariantRegister.variantOf(type, variant);
    String propertyString = "{" + properties.propertyNames().stream().map(s -> s + ": " + properties.propertyOf(s)).collect(Collectors.joining(", ")) + "}";
    Fluid fluid = Fluids.fluidAt(user, block.getX(), block.getY(), block.getZ());
    user.sendMessage(ChatColor.GOLD + "" + type + "/" + variant + "." + propertyString + " f" + fluid + " -> " + blockStateAccess.collisionShapeAt(block.getX(), block.getY(), block.getZ()) + "/" + blockStateAccess.outlineShapeAt(block.getX(), block.getY(), block.getZ()));
  }

  // Retain the first valid hit across positions or poses, or the first miss for diagnostics.
  private final class Search {
    private final User user;
    private final BlockInteraction interaction;
    private final RaytraceMeta meta;
    private RaytraceEvaluation best;
    private int index;
    private boolean previousYawFirst;
    private boolean targetSeen;
    private boolean rateLimited;

    private Search(User user, BlockInteraction interaction) {
      this.user = user;
      this.interaction = interaction;
      this.meta = metaOf(user);
    }

    private boolean trace(Location current, Location previousYaw, Pose pose, double[] offsets, boolean rememberYaw) {
      previousYawFirst = meta.estimateMouseDelayFix;
      for (index = 0; index < offsets.length * offsets.length; index++) {
        double dx = offsets[index / offsets.length];
        double dz = offsets[index % offsets.length];
        Location normal = current.clone().add(dx, 0, dz);
        Location delayed = previousYaw.clone().add(dx, 0, dz);
        RaytraceEvaluation evaluation = evaluate(previousYawFirst ? delayed : normal, pose);
        if (evaluation == null) return false;
        if (evaluation.isValid()) return true;

        previousYawFirst = !previousYawFirst;
        evaluation = evaluate(previousYawFirst ? delayed : normal, pose);
        if (evaluation == null) return false;
        if (evaluation.isValid()) {
          if (rememberYaw) meta.estimateMouseDelayFix = previousYawFirst;
          return true;
        }

        // Restrict speculative offsets after repeated use.
        if ((index >= 8 && meta.speculativePositionsUsed > 8) || (index >= 16 && meta.speculativePositionsUsed > 4)) {
          index++;
          rateLimited = true;
          break;
        }
      }
      return true;
    }

    private RaytraceEvaluation evaluate(Location location, Pose pose) {
      RaytraceEvaluation evaluation = singleRaytrace(user, interaction, location, pose);
      if (evaluation != null) {
        if (best == null || (best.isInvalid() && evaluation.isValid())) {
          best = evaluation;
        }
        if (IntaveControl.DEBUG_INTERACTION && evaluation.raycastResult() != null
          && evaluation.raycastResult().getBlockPos().distanceTo(interaction.targetBlock()) < 0.1) {
          targetSeen = true;
        }
      }
      return evaluation;
    }

    private void recordDisplacements() {
      if (index <= 1) return;
      meta.speculativePositionsUsed += rateLimited || index == FINAL_OFFSETS.length * FINAL_OFFSETS.length ? 0.005 : 1;
      long now = System.currentTimeMillis();
      if (now - meta.lastSpeculativePositionReset > 60_000) {
        meta.speculativePositionsUsed /= 2;
        meta.lastSpeculativePositionReset = now;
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

  private boolean reverseRaytrace(User user, Position playerEyes, BlockInteraction interaction) {
    if (!interaction.hasTargetBlock()) {
      return false;
    }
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

  private boolean performFlag(User user, RaytraceEvaluation trace, Location origin, int searches) {
    BlockInteraction interaction = trace.origin();
    MovingObjectPosition hit = trace.raycastResult();
    Material target = BlockTypeAccess.typeAccess(VolatileBlockAccess.blockAccess(trace.targetLocation()));
    Material actual = BlockTypeAccess.typeAccess(VolatileBlockAccess.blockAccess(trace.raycastLocation()));
    if (target == Material.AIR || actual == Material.AIR) return true;

    boolean lookingAtTarget = hit != null && atLeastLookingAtBlock(user, origin, trace.targetLocation(), hit);
    String targetName = shortenTypeName(target);
    String hitName = null;
    if (!trace.hitMiss() && !BlockPosition.ORIGIN.equals(hit.getBlockPos())) {
      hitName = (actual == target ? "a different " : "") + shortenTypeName(actual);
    }

    Violation.Builder violation = null;
    if (interaction.type() == BREAK) {
      violation = breaking.violationForMiss(user, trace, lookingAtTarget, targetName, hitName);
    } else if (interaction.type() == PLACE) {
      String block = shortenTypeName(user.meta().inventory().heldItemType());
      violation = placement.violationForMiss(user, trace, lookingAtTarget, block + " block on " + targetName + " block", hitName);
    }

    boolean mustCorrect = interaction.type() != PLACE && !user.trustFactor().atLeast(TrustFactor.BYPASS);
    if (violation != null) {
      Violation report = violation
        .addGranular("type", interaction.type().name())
        .addGranular("rays", String.valueOf(searches))
        .addGranular("expected_block", MathHelper.formatPosition(trace.targetLocation()))
        .addGranular("expected_direction", interaction.targetDirection().name())
        .addGranular("actual_block", MathHelper.formatPosition(trace.raycastLocation()))
        .addGranular("actual_direction", hit == null ? "null" : hit.sideHit.name())
        .build();
      mustCorrect |= Modules.violationProcessor().processViolation(report).shouldCounterThreat();
    }
    metaOf(user).lastInteractionFlag = System.currentTimeMillis();
    return mustCorrect || user.meta().movement().awaitTeleport;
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
}

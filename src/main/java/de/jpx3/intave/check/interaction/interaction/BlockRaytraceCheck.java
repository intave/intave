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

package de.jpx3.intave.check.interaction.interaction;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntavePlugin;
import ac.intave.access.player.trust.TrustFactor;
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
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.user.meta.ViolationMetadata;
import de.jpx3.intave.world.raytrace.Raytracing;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static de.jpx3.intave.check.interaction.interaction.InteractionType.*;
import static de.jpx3.intave.share.GameMode.CREATIVE;
import static de.jpx3.intave.share.PlayerDigAction.ABORT_DESTROY_BLOCK;

public final class BlockRaytraceCheck extends MetaCheckPart<Interaction, BlockRaytraceCheck.RaytraceMeta> {
  private static final Correction RESET_ITEM = Correction.builderFor(Interaction.class)
    .withType(CorrectionType.ITEM_USE_PREVENTION)
    .withReason("raytrace_mismatch")
    .build();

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
    ALLOW, CORRECT, CANCEL, OUT_OF_RANGE, DISCARD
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
    // A direct item use has its own facing. Placements can still be confirmed by the next movement.
    Rotation facing = interaction.type() == PLACE ? movement.rotation() : movement.interactionFacing();
    boolean highRisk = movement.lastPosition().distance(movement.position()) > 1;
    for (int i = 0; i < (highRisk ? 1 : 2); i++) {
      Position position = i == 0 ? movement.lastInteractionPosition() : movement.interactionPosition();
      PositionAndRotation current = new PositionAndRotation(position, facing);
      PositionAndRotation previousYaw = current.withYaw(movement.lastRotationYaw);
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

  public Decision check(User user, BlockInteraction interaction, PositionAndRotation current, PositionAndRotation previousYaw) {
    Pose pose = user.meta().movement().pose();
    boolean delayedSneak = user.meta().protocol().delayedSneak() && (pose == Pose.STANDING || pose == Pose.CROUCHING);
    Search search = new Search(user, interaction);
    for (int i = 0; i < (delayedSneak ? 2 : 1); i++) {
      Pose candidate = delayedSneak ? (i == 0 ? Pose.STANDING : Pose.CROUCHING) : pose;
      if (!search.trace(current, previousYaw, candidate, FINAL_OFFSETS, true)) {
        // Preserve the short-range fallback when a block cannot be raytraced.
        Player player = user.player();
        if (player.getWorld() != interaction.world()) {
          return Decision.DISCARD;
        }
        Position position = Position.of(player.getLocation());
        return position.distance(interaction.targetBlock()) < 6 ? Decision.ALLOW : Decision.OUT_OF_RANGE;
      }
    }
    search.recordDisplacements();

    RaytraceEvaluation best = search.best;
    interaction.setRaytraceResult(best.raycastResult());
    ViolationMetadata violations = user.meta().violationLevel();
    // Modern hits still determine slab placement, but the facing comparison assumes byte-encoded coordinates.
    if (best.isValid() && user.meta().protocol().sendsFacings() && best.facingCheckFailed()
      && !user.meta().abilities().inGameModeIncludePending(CREATIVE)) {
      violations.facingFailedCounter++;
    } else {
      violations.facingFailedCounter = 0;
    }

    Decision decision;
    if (best.isValid()) {
      if (IntaveControl.DEBUG_INTERACTION_DISCREET && IntaveControl.INTERACTION_DEBUG_NAMES.contains(user.name())) {
        System.out.println("[Intave/DID] PROC/" + interaction.type() + "/RAYTRACE_SUCCESS " + interaction.itemTypeInHand() + " " + interaction.digType());
      }
      decrementer.decrement(user, 0.25);
      decision = parentCheck().emulator().emulate(interaction).denyForward() ? Decision.CANCEL : Decision.ALLOW;
    } else {
      PositionAndRotation origin = search.previousYawFirst ? previousYaw : current;
      decision = handleMiss(user, best, origin, search.index);
    }
    return interaction.shouldSendPacket() ? decision : Decision.DISCARD;
  }

  private Decision handleMiss(User user, RaytraceEvaluation evaluation, PositionAndRotation origin, int searches) {
    BlockInteraction interaction = evaluation.origin();
    boolean checkable = interaction.digType() != ABORT_DESTROY_BLOCK && interaction.type() != EMPTY_INTERACT;
    boolean flag = enabled() && parentCheck().raytraceEnabled() && checkable && performFlag(user, evaluation, origin, searches);
    if (flag && IntaveControl.DUMP_BLOCK_HITBOX_ON_RIGHT_CLICK) {
      dumpHitbox(user, evaluation.targetBlock());
    }

    if (interaction.type() == INTERACT && interaction.immediateItemUse()) {
      // Usable items have already been forwarded while the raytrace was pending.
      user.meta().inventory().releaseItemNextTick(RESET_ITEM);
      if (user.receives(MessageChannel.DEBUG_ITEM_USE)) {
        user.sendMessage(IntavePlugin.prefix() + "Requesting item usage reset as " + ChatColor.RED + "raytrace failed ");
      }
    }
    if (IntaveControl.DEBUG_INTERACTION_DISCREET && IntaveControl.INTERACTION_DEBUG_NAMES.contains(user.name())) {
      System.out.println("[Intave/DID] PROC/" + interaction.type() + "/RAYTRACE_FAILED " + interaction.itemTypeInHand() + " " + interaction.digType() + " flag:" + flag);
    }
    return flag ? Decision.CORRECT : Decision.ALLOW;
  }

  private void dumpHitbox(User user, BlockPosition block) {
    BlockCache blockStateAccess = user.blockCache();
    Material type = blockStateAccess.typeAt(block);
    int variant = blockStateAccess.variantIndexAt(block);
    BlockVariant properties = BlockVariantRegister.variantOf(type, variant);
    String propertyString = "{" + properties.propertyNames().stream().map(s -> s + ": " + properties.propertyOf(s)).collect(Collectors.joining(", ")) + "}";
    Fluid fluid = Fluids.fluidAt(user, block);
    user.sendMessage(ChatColor.GOLD + "" + type + "/" + variant + "." + propertyString + " f" + fluid + " -> " + blockStateAccess.collisionShapeAt(block) + "/" + blockStateAccess.outlineShapeAt(block));
  }

  // Retain the first valid hit across positions or poses, or the first miss for diagnostics.
  private final class Search {
    private final User user;
    private final BlockInteraction interaction;
    private final RaytraceMeta meta;
    private final double reachSquared;
    private RaytraceEvaluation best;
    private int index;
    private boolean previousYawFirst;
    private boolean targetSeen;
    private boolean rateLimited;

    private Search(User user, BlockInteraction interaction) {
      this.user = user;
      this.interaction = interaction;
      this.meta = metaOf(user);
      double reach = Raytracing.blockReachDistanceOf(user) + interaction.positionUncertainty();
      this.reachSquared = reach * reach;
    }

    private boolean trace(PositionAndRotation current, PositionAndRotation previousYaw, Pose pose, double[] offsets, boolean rememberYaw) {
      previousYawFirst = meta.estimateMouseDelayFix;
      RawVector3d eyes = Raytracing.resolvePositionEyes(current, current, user.meta().movement().eyeHeight(pose), 1f);
      for (index = 0; index < offsets.length * offsets.length; index++) {
        double dx = offsets[index / offsets.length];
        double dz = offsets[index % offsets.length];
        PositionAndRotation normal = current.offset(dx, 0, dz);
        PositionAndRotation delayed = previousYaw.offset(dx, 0, dz);
        RaytraceEvaluation evaluation = evaluate(previousYawFirst ? delayed : normal, pose, eyes);
        if (evaluation == null) {
          return false;
        }
        if (evaluation.isValid()) {
          return true;
        }

        previousYawFirst = !previousYawFirst;
        evaluation = evaluate(previousYawFirst ? delayed : normal, pose, eyes);
        if (evaluation == null) {
          return false;
        }
        if (evaluation.isValid()) {
          if (rememberYaw) {
            meta.estimateMouseDelayFix = previousYawFirst;
          }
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

    private RaytraceEvaluation evaluate(PositionAndRotation origin, Pose pose, RawVector3d eyes) {
      RaytraceEvaluation evaluation = singleRaytrace(user, interaction, origin, pose);
      if (evaluation != null) {
        // Offsets can resolve an edge hit, but the outline must be reachable from the unshifted eyes.
        MovingObjectPosition hit = evaluation.raycastResult();
        if (index != 0 && hit != null && eyes.squareDistanceTo(hit.hitVec) > reachSquared) {
          return new RaytraceEvaluation(interaction, null);
        }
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

  public RaytraceEvaluation singleRaytrace(User user, BlockInteraction interaction, PositionAndRotation origin) {
    return singleRaytrace(user, interaction, origin, user.meta().movement().pose());
  }

  public RaytraceEvaluation singleRaytrace(User user, BlockInteraction interaction, PositionAndRotation origin, Pose pose) {
    MovingObjectPosition result;
    try {
      result = Raytracing.blockRayTrace(user, origin, pose);
    } catch (Exception exception) {
      return null;
    }
    return new RaytraceEvaluation(interaction, result);
  }

  private boolean reverseRaytrace(User user, Position playerEyes, BlockInteraction interaction) {
    if (!interaction.hasTargetBlock()) {
      return false;
    }
    RawVector3d playerEyesNativeVec = playerEyes.toNativeVec();
    List<Position> edges = edgesOf(interaction.targetBlock());
    for (Position from : edges) {
      double naturalDistance = from.distance(playerEyes);
      MovingObjectPosition mop = Raytracing.blockRayTrace(user, from.toNativeVec(), playerEyesNativeVec);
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

  private boolean performFlag(User user, RaytraceEvaluation trace, PositionAndRotation origin, int searches) {
    BlockInteraction interaction = trace.origin();
    MovingObjectPosition hit = trace.raycastResult();
    Material target = BlockTypeAccess.typeAccess(VolatileBlockAccess.blockAccess(interaction.world(), trace.targetBlock()));
    if (target == Material.AIR) {
      return true;
    }

    boolean hitBlock = !trace.hitMiss();
    String targetName = shortenTypeName(target);
    String hitName = null;
    // On a miss raycastBlock() is a placeholder. A placement only needs its support checked.
    if (hitBlock || interaction.type() != PLACE) {
      Material actual = BlockTypeAccess.typeAccess(VolatileBlockAccess.blockAccess(interaction.world(), trace.raycastBlock()));
      if (actual == Material.AIR) {
        return true;
      }
      if (hitBlock) {
        hitName = (actual == target ? "a different " : "") + shortenTypeName(actual);
      }
    }

    boolean lookingAtTarget = hitBlock && atLeastLookingAtBlock(user, origin, trace.targetBlock(), hit);
    Violation.Builder violation = null;
    if (interaction.type() == BREAK) {
      violation = breaking.violationForMiss(user, trace, lookingAtTarget, targetName, hitName);
    } else if (interaction.type() == PLACE) {
      String block = shortenTypeName(interaction.itemTypeInHand());
      violation = placement.violationForMiss(user, trace, lookingAtTarget, block + " block on " + targetName + " block", hitName);
    }

    boolean mustCorrect = interaction.type() != PLACE && !user.trustFactor().atLeast(TrustFactor.BYPASS);
    if (violation != null) {
      Violation report = violation
        .addGranular("type", interaction.type().name())
        .addGranular("rays", String.valueOf(searches))
        .addGranular("expected_block", MathHelper.formatPosition(trace.targetBlock()))
        .addGranular("expected_direction", interaction.targetDirection().name())
        .addGranular("actual_block", hitBlock ? MathHelper.formatPosition(trace.raycastBlock()) : "null")
        .addGranular("actual_direction", hitBlock ? hit.sideHit.name() : "null")
        .build();
      mustCorrect |= Modules.violationProcessor().processViolation(report).shouldCounterThreat();
    }
    metaOf(user).lastInteractionFlag = System.currentTimeMillis();
    return mustCorrect || user.meta().movement().awaitTeleport;
  }

  private boolean atLeastLookingAtBlock(User user, PositionAndRotation location, BlockPosition target, MovingObjectPosition movingObjectPosition) {
    RawVector3d hitVec = movingObjectPosition.hitVec;
    BoundingBox targetBlockBox = new BoundingBox(
      target.getX(),
      target.getY(),
      target.getZ(),
      target.getX() + 1,
      target.getY() + 1,
      target.getZ() + 1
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

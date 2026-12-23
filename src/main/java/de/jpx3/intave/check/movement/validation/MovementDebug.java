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

package de.jpx3.intave.check.movement.validation;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.evaluation.EvaluationTag;
import de.jpx3.intave.check.movement.validation.MovementValidation.Validator;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.user.meta.ViolationMetadata;
import org.bukkit.ChatColor;

import java.util.HashSet;
import java.util.Set;
import java.util.StringJoiner;

import static de.jpx3.intave.check.movement.environment.MoveMetric.*;
import static de.jpx3.intave.math.MathHelper.decimalPlacesOf;
import static de.jpx3.intave.math.MathHelper.formatDouble;

final class MovementDebug {
  private final Validator validation;
  private final User user;
  private final MovementMetadata movementData;
  private final ViolationMetadata violationLevelData;

  MovementDebug(Validator validation) {
    this.validation = validation;
    user = validation.user;
    movementData = validation.movementData;
    violationLevelData = validation.violationLevelData;
  }

  void display(Pose pose, boolean setback) {
    if (IntaveControl.DEBUG_MOVEMENT || user.receives(MessageChannel.DEBUG_MOVEMENT)) {
      user.sendMessage(movementMessage(pose, setback));
    }

    if (user.receives(MessageChannel.DEBUG_MOTION)) {
      user.sendMessage(motionMessage(setback));
    }
  }

  private String movementMessage(Pose pose, boolean setback) {
    ChatColor chatColor = ChatColor.GRAY;
    String symbol = "";

    if (setback) {
      chatColor = ChatColor.DARK_RED;
      symbol = "!! ";
    } else if (validation.violationLevelIncrease() > 0) {
      chatColor = ChatColor.RED;
      symbol = "! ";
    }

    String debug = chatColor + symbol;

    boolean fly = movementData.receivedFlyingPacketIn(0);
    double distance = validation.distance;
    if (fly && distance >= 0.001) {
      debug += ChatColor.STRIKETHROUGH;
    }

    String distanceOutput = formatDouble(distance, 6);
    if (movementData.receivedFlyingPacketIn(1)) {
      distanceOutput = distanceOutput.substring(0, distanceOutput.length() - 1) + ChatColor.ITALIC + "f" + chatColor;
    } else if (distance >= 0.01 && validation.violationLevelIncrease() == 0) {
      distanceOutput = ChatColor.STRIKETHROUGH + distanceOutput + chatColor;
    }
    debug += distanceOutput + " ";
    debug += resolveKeysFromInput(validation.keyForward, validation.keyStrafe);
    if (fly) {
      debug += chatColor;
    }
    if (pose != Pose.STANDING || movementData.sprinting) {
      debug += ChatColor.BOLD + poseName(pose) + chatColor;
    }

    debug += " y:" + formatDouble(movementData.offsetMotionY(), 4) + "@" + decimalPlacesOf(validation.receivedPosition.getY(), 4);

    if (validation.verticalViolationIncrease() > 0) {
      debug += "r" + formatDouble(validation.simulation.offsetMotion().motionY, 4);
    }
    if (!validation.simulation.blueDetails().isEmpty()) {
      debug += ChatColor.AQUA + " " + ChatColor.ITALIC + " " + validation.simulation.blueDetails() + chatColor;
    }
    if (!validation.simulation.purpleDetails().isEmpty()) {
      debug += ChatColor.LIGHT_PURPLE + " " + ChatColor.ITALIC + " " + validation.simulation.purpleDetails() + chatColor;
    }

    if (validation.simulation.resultsInFlyingPacket(movementData, validation.protocol.flyingPacketUncertaintyRadius())) {
      debug += " nwbf";
    }

    user.sendExperienceLevel(movementData.simulationRateLimiter.counter());
    debug += movementDetails(chatColor);
    debug += violationDetails(chatColor);
    return debug.startsWith(" ") ? debug.substring(1) : debug;
  }

  private String poseName(Pose pose) {
    switch (pose) {
      case SLEEPING:
        return "L";
      case FALL_FLYING:
        return "E";
      case SPIN_ATTACK:
        return "Spin";
      case SWIMMING:
        return "U";
      case CROUCHING:
        return movementData.sprinting ? "CR" : "C";
      case STANDING:
        return "R";
      default:
        return "";
    }
  }

  private String movementDetails(ChatColor chatColor) {
    String debug = "";
    if (movementData.ticksPast(FIREWORK_ROCKETS) < 100) {
      debug += ChatColor.ITALIC + " frt:" + movementData.ticksPast(FIREWORK_ROCKETS) + " frp: " + movementData.fireworkRocketsPower + chatColor;
    }
    if (movementData.shulkerXToleranceRemaining + movementData.shulkerYToleranceRemaining + movementData.shulkerZToleranceRemaining > 0) {
      debug += ChatColor.ITALIC + " slk:" + movementData.shulkerXToleranceRemaining + "," + movementData.shulkerYToleranceRemaining + "," + movementData.shulkerZToleranceRemaining + chatColor;
    }
    if (movementData.ticksPast(EDGE_SNEAKING) < 4) {
      debug += ChatColor.ITALIC + " esk:" + movementData.ticksPast(EDGE_SNEAKING) + chatColor;
    }
    if (movementData.ticksPast(RIPTIDE_SPIN) < 4) {
      debug += ChatColor.ITALIC + " rt:" + movementData.ticksPast(RIPTIDE_SPIN) + "@" + movementData.highestLocalRiptideLevel + chatColor;
    }
    if (validation.simulation.offsetMotionDiffersFromActualMotionInXZ()) {
      debug += ChatColor.ITALIC + " om.xz!=am.xz" + chatColor;
    }
    if (validation.inventory.handActive()) {
      debug += ChatColor.ITALIC + " hnd:" + validation.inventory.handActiveTicks + chatColor;
    }
    if (movementData.isSleeping()) {
      debug += ChatColor.ITALIC + " slp" + chatColor;
    }
    if (validation.velocityDetected()) {
      // velocity low tolerance
      debug += ChatColor.ITALIC + " vlt:" + movementData.ticksPast(EXTERNAL_VELOCITY) + chatColor;
    }
    if (movementData.artificialFallDistance > 2) {
      debug += ChatColor.ITALIC + " fd:" + formatDouble(movementData.artificialFallDistance, 2) + chatColor;
    }
    if (validation.flyingJump()) {
      debug += ChatColor.ITALIC + " fjp" + chatColor;
    }
    if (!Double.isNaN(movementData.endMotionXOverride)) {
      debug += ChatColor.ITALIC + " emx:" + formatDouble(movementData.endMotionXOverride, 4) + chatColor;
    }
    if (!Double.isNaN(movementData.endMotionYOverride)) {
      debug += ChatColor.ITALIC + " emy:" + formatDouble(movementData.endMotionYOverride, 4) + chatColor;
    }
    if (!Double.isNaN(movementData.endMotionZOverride)) {
      debug += ChatColor.ITALIC + " emz:" + formatDouble(movementData.endMotionZOverride, 4) + chatColor;
    }
    if (movementData.step) {
      debug += ChatColor.ITALIC + " stp:" + formatDouble(movementData.stepHeightThisMove, 5) + chatColor;
    }
    if (movementData.inWeb) {
      debug += ChatColor.ITALIC + " web" + chatColor;
    }
    if (movementData.ticksPast(ENTITY_USE) < 5) {
      debug += ChatColor.ITALIC + " eu" + movementData.ticksPast(ENTITY_USE) + chatColor;
    }
    if (movementData.inWater()) {
      Fluid fluid = Fluids.fluidAt(user, validation.previousPosition.getX(),
        validation.previousPosition.getY(), validation.previousPosition.getZ());
      debug += ChatColor.ITALIC + " " + (fluid.falling() ? "falling" : "") + "water@" + formatDouble(fluid.height(), 2) + "/" + fluid.level() + chatColor;
    }
    if (movementData.ticksPast(FLYING_PACKET_ACCURATE) < 5) {
      debug += ChatColor.ITALIC + " fpa:" + movementData.ticksPast(FLYING_PACKET_ACCURATE) + chatColor;
    }
    if (movementData.physicsJumped) {
      debug += ChatColor.ITALIC + " jmp" + chatColor;
    }
    return debug;
  }

  private String violationDetails(ChatColor chatColor) {
    String debug = "";
    if (violationLevelData.physicsInvalidMovementsInRow > 0.1) {
      debug += ChatColor.ITALIC + " ivm:" + formatDouble(violationLevelData.physicsInvalidMovementsInRow, 2) + chatColor;
    }
    if (violationLevelData.physicsOffset > 0.5) {
      debug += " off:" + ChatColor.YELLOW + formatDouble(violationLevelData.physicsOffset, 2) + chatColor;
    } else if (violationLevelData.physicsOffset > 0.1) {
      debug += " off:" + formatDouble(violationLevelData.physicsOffset, 2);
    }

    if (!validation.verticalTags.isEmpty()) {
      debug += "; V" + formatTags(validation.verticalTags);
    }
    if (!validation.horizontalTags.isEmpty()) {
      debug += "; H" + formatTags(validation.horizontalTags);
    }

    String displayPhysicsVL = formatDouble(violationLevelData.physicsVL, 1);
    String displayHorizontalVL = formatDouble(validation.horizontalViolationIncrease(), 1);
    String displayVerticalVL = formatDouble(validation.verticalViolationIncrease(), 1);
    String displayViolationIncrease = formatDouble(validation.internalViolationIncrease(), 1);

    if (validation.violationLevelIncrease() > 0) {
      debug += " g:" + displayPhysicsVL + "+" + displayViolationIncrease + "(H" + displayHorizontalVL + "V" + displayVerticalVL + ")";
    } else if (violationLevelData.physicsVL > 25) {
      debug += " g:" + ChatColor.YELLOW + displayPhysicsVL + chatColor;
    } else if (violationLevelData.physicsVL > 5) {
      debug += " g:" + displayPhysicsVL;
    }
    return debug;
  }

  private String motionMessage(boolean setback) {
    ChatColor chatColor = ChatColor.GRAY;
    String symbol = "";

    double motionDistance = movementData.sentOffsetMotion().distance(validation.simulation.offsetMotion());
    if (setback) {
      chatColor = ChatColor.DARK_RED;
      symbol = "!! ";
    } else if (validation.violationLevelIncrease() > 0) {
      chatColor = ChatColor.RED;
      symbol = "! ";
    } else if (motionDistance > 0.1) {
      chatColor = ChatColor.YELLOW;
      symbol = "? ";
    }

    String string = chatColor + symbol + " rom:" + movementData.sentOffsetMotion().shortString()
      + " som:" + validation.simulation.offsetMotion().shortString()
      + " sam:" + validation.simulation.actualMotion().shortString();
    return string + " " + formatDouble(motionDistance, 6);
  }

  static String formatTags(Set<EvaluationTag> tags) {
    StringJoiner result = new StringJoiner(",");
    Set<String> seen = new HashSet<>();
    for (EvaluationTag tag : tags) {
      String upperCase = tag.toString().toUpperCase();
      if (seen.add(upperCase)) {
        result.add(upperCase);
      }
    }
    return result.toString();
  }

  private String resolveKeysFromInput(int forward, int strafe) {
    String key = "";
    if (forward == 1) {
      key += "W";
    } else if (forward == -1) {
      key += "S";
    } else {
      key += " ";
    }
    if (strafe == 1) {
      key += "A";
    } else if (strafe == -1) {
      key += "D";
    } else {
      key += " ";
    }
    return key;
  }
}

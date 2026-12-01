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

package de.jpx3.intave.check.combat.heuristics.combatpatterns.accuracy;

import com.google.common.collect.Lists;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.combat.Heuristics;
import de.jpx3.intave.check.combat.heuristics.ClassicHeuristic;
import de.jpx3.intave.check.combat.heuristics.HeuristicsClassicType;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.ArmAnimationPacket;
import de.jpx3.intave.packet.contract.immutable.EntityUsePacket;
import de.jpx3.intave.packet.contract.immutable.PlayerRotation;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AttackMetadata;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;

import java.util.List;

import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.share.EntityUseAction.ATTACK;

public final class AccuracyHitboxCornerHeuristic extends ClassicHeuristic<AccuracyHitboxCornerHeuristic.PerfectAttackMeta> {
  public AccuracyHitboxCornerHeuristic(Heuristics parentCheck) {
    super(parentCheck, HeuristicsClassicType.ATTACK_ACCURACY, PerfectAttackMeta.class);
  }

  @OnReceive(stage = BEFORE)
  public void evaluateFightAccuracy(User user, EntityUsePacket packet) {
    if (packet.action() != ATTACK) return;
    Entity target = user.player().isDead() ? null : user.meta().connection().entityBy(packet.entityId());
    if (canSample(user.meta().attack(), target)) {
      PerfectAttackMeta meta = metaOf(user);
      meta.attacks++;
      meta.swings--;
    }
  }

  @OnReceive(stage = BEFORE)
  public void evaluateSwingAccuracy(User user, ArmAnimationPacket packet) {
    if (canSample(user.meta().attack(), null)) {
      metaOf(user).swings++;
    }
  }

  private boolean canSample(AttackMetadata attack, @Nullable Entity incomingTarget) {
    Entity previousTarget = attack.lastAttackedEntity();
    return attack.recentlyAttackedSameTarget(incomingTarget, 500, 1000)
      && (previousTarget == null || previousTarget.moving(0.05));
  }

  @OnReceive(stage = AFTER, priority = EARLY)
  public void receiveRotation(User user, PlayerRotation packet) {
    if (user.meta().movement().ignoresMovement(packet) || !user.meta().protocol().sendsAttackSwingPackets()) return;
    AttackMetadata attackData = user.meta().attack();
    MovementMetadata movementData = user.meta().movement();
    PerfectAttackMeta heuristicMeta = metaOf(user);

    if (!attackData.recentlyAttacked(1000) || attackData.recentlySwitchedEntity(500) || attackData.lastReach() < 1.0) {
      return;
    }

    if (heuristicMeta.distanceToPerfectYawList.size() > 20) {
      double distanceAverage = averageOf(heuristicMeta.distanceToPerfectYawList);
      double yawSpeedAverage = averageOf(heuristicMeta.yawSpeedList);
      double failRate = (heuristicMeta.swings / heuristicMeta.attacks) * 100.0;

      if (failRate < 5 && (yawSpeedAverage > 10 || distanceAverage > 10)) {
        heuristicMeta.vl++;
        String details = "fail: " + MathHelper.formatDouble(failRate, 2)
          + "%, rotation: " + MathHelper.formatDouble(yawSpeedAverage, 2)
          + ", distance: " + MathHelper.formatDouble(distanceAverage, 2)
          + ", vl: " + MathHelper.formatDouble(heuristicMeta.vl, 2);
        flag(user, "maintains high attack accuracy whilst aiming at hitbox corners", details);
        if (heuristicMeta.vl >= 2) {
          user.nerf(AttackNerfStrategy.DMG_MEDIUM, "13");
        }
      } else if (heuristicMeta.vl > 0) {
        heuristicMeta.vl -= 0.2;
      }

      heuristicMeta.attacks = 0;
      heuristicMeta.swings = 0;
      heuristicMeta.distanceToPerfectYawList.clear();
      heuristicMeta.yawSpeedList.clear();
    }

    Rotation rotation = packet.rotation();
    float yaw = rotation.yaw();
    float yawSpeed = MathHelper.distanceInDegrees(yaw, movementData.lastRotationYaw);
    if (yawSpeed > 5 && attackData.recentlyAttacked(60)) {
      Position position = packet.position();
      double x = position == null ? movementData.positionX : position.getX();
      double z = position == null ? movementData.positionZ : position.getZ();
      float pitchSpeed = MathHelper.distanceInDegrees(rotation.pitch(), movementData.lastRotationPitch);
      heuristicMeta.distanceToPerfectYawList.add(MathHelper.distanceInDegrees(attackData.perfectYawFrom(x, z), yaw));
      heuristicMeta.yawSpeedList.add(yawSpeed + pitchSpeed);
    }
  }

  private double averageOf(List<? extends Number> data) {
    double sum = 0;
    for (Number element : data) {
      sum += element.doubleValue();
    }
    if (sum == 0) {
      return 0;
    }
    return sum / data.size();
  }

  public static final class PerfectAttackMeta extends CheckCustomMetadata {
    public double vl;
    public double attacks;
    public double swings;
    public final List<Float> distanceToPerfectYawList = Lists.newArrayList();
    public final List<Float> yawSpeedList = Lists.newArrayList();
  }
}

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

package de.jpx3.intave.check.combat.killaura.accuracy;

import com.google.common.collect.Lists;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.check.combat.killaura.ClassicHeuristic;
import de.jpx3.intave.check.combat.killaura.HeuristicsClassicType;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.ArmSwing;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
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
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;

public final class AccuracyHitboxCornerHeuristic extends ClassicHeuristic<AccuracyHitboxCornerHeuristic.PerfectAttackMeta> {
  public AccuracyHitboxCornerHeuristic(Killaura parentCheck) {
    super(parentCheck, HeuristicsClassicType.ATTACK_ACCURACY, PerfectAttackMeta.class);
  }

  @OnReceive(stage = BEFORE)
  public void evaluateFightAccuracy(User user, EntityInteraction packet) {
    if (packet.action() != ATTACK) {
      return;
    }
    Entity target = user.isDead() ? null : user.meta().connection().clientEntityById(packet.entityId());
    PerfectAttackMeta meta = metaOf(user);
    if (target != null && user.meta().protocol().sendsClientTickEnd()) {
      // Minecraft picks and attacks before LocalPlayer moves and sends the tick's look.
      MovementMetadata movement = user.meta().movement();
      meta.targetYawAtAttack = AttackMetadata.resolveYawRotation(target.position, movement.positionX, movement.positionZ);
      meta.attackedThisTick = true;
    }
    if (canSample(user, user.meta().attack(), target)) {
      meta.attacks++;
      // 1.8 swings first. After a pause that swing can fall outside the sampling window.
      // Newer clients send the matching swing after the attack.
      if (user.protocolVersion() > VER_1_8 || meta.countedLegacySwing) {
        meta.swings--;
      }
    }
    meta.countedLegacySwing = false;
  }

  @OnReceive
  public void receiveTickEnd(User user, ClientTickEndPacket packet) {
    metaOf(user).attackedThisTick = false;
  }

  @OnReceive(stage = BEFORE)
  public void evaluateSwingAccuracy(User user, ArmSwing packet) {
    PerfectAttackMeta meta = metaOf(user);
    boolean sampled = canSample(user, user.meta().attack(), null);
    if (user.protocolVersion() <= VER_1_8) {
      meta.countedLegacySwing = sampled;
    }
    if (sampled) meta.swings++;
  }

  private boolean canSample(User user, AttackMetadata attack, @Nullable Entity incomingTarget) {
    Entity previousTarget = attack.lastAttackedEntity();
    long attackWindowMillis = user.meta().protocol().combatUpdate() ? 2000 : 500;
    return attack.recentlyAttackedSameTarget(incomingTarget, attackWindowMillis, 1000)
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
        flag(user, "violation.cornerAccuracy", details);
        if (heuristicMeta.vl >= 2) {
          user.nerf(AttackNerfStrategy.DMG_MEDIUM, Killaura.class, "13");
        }
      } else if (heuristicMeta.vl > 0) {
        heuristicMeta.vl -= 0.2;
      }

      heuristicMeta.attacks = 0;
      heuristicMeta.swings = 0;
      heuristicMeta.countedLegacySwing = false;
      heuristicMeta.distanceToPerfectYawList.clear();
      heuristicMeta.yawSpeedList.clear();
    }

    Rotation rotation = packet.rotation();
    float yaw = rotation.yaw();
    float yawSpeed = MathHelper.distanceInDegrees(yaw, movementData.lastRotationYaw);
    // The client attacks before sending its rotation. The next tick can arrive within 60 ms.
    boolean tickEnd = user.meta().protocol().sendsClientTickEnd();
    boolean attackRotation = tickEnd ? heuristicMeta.attackedThisTick : attackData.recentlyAttacked(60);
    if (yawSpeed > 5 && attackRotation) {
      float targetYaw = heuristicMeta.targetYawAtAttack;
      if (!tickEnd) {
        Position position = packet.position();
        double x = position == null ? movementData.positionX : position.getX();
        double z = position == null ? movementData.positionZ : position.getZ();
        targetYaw = attackData.perfectYawFrom(x, z);
      }
      float pitchSpeed = MathHelper.distanceInDegrees(rotation.pitch(), movementData.lastRotationPitch);
      heuristicMeta.distanceToPerfectYawList.add(MathHelper.distanceInDegrees(targetYaw, yaw));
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
    private boolean countedLegacySwing;
    private boolean attackedThisTick;
    private float targetYawAtAttack;
    public final List<Float> distanceToPerfectYawList = Lists.newArrayList();
    public final List<Float> yawSpeedList = Lists.newArrayList();
  }
}

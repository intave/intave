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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.combat.Heuristics;
import de.jpx3.intave.check.combat.heuristics.ClassicHeuristic;
import de.jpx3.intave.check.combat.heuristics.HeuristicsClassicType;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.ArmAnimationPacket;
import de.jpx3.intave.packet.contract.immutable.EntityUsePacket;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AttackMetadata;
import de.jpx3.intave.user.meta.CheckCustomMetadata;

import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.share.EntityUseAction.ATTACK;

public final class AccuracyLongTermHeuristic extends ClassicHeuristic<AccuracyLongTermHeuristic.ClickAccuracyMeta> {
  public AccuracyLongTermHeuristic(Heuristics parentCheck) {
    super(parentCheck, HeuristicsClassicType.ATTACK_ACCURACY, ClickAccuracyMeta.class);
  }

  @OnReceive(stage = BEFORE)
  public void evaluateFightAccuracy(User user, EntityUsePacket packet) {
    if (packet.action() != ATTACK
      || !user.meta().protocol().sendsAttackSwingPackets()) return;
    Entity target = user.player().isDead() ? null : user.meta().connection().entityBy(packet.entityId());
    if (!canSample(user.meta().attack(), target)) return;

    ClickAccuracyMeta meta = metaOf(user);
    meta.attacks++;
    meta.swings--;
    if (meta.attacks > 80) {
      double failRate = (meta.swings / meta.attacks) * 100.0;
      if (failRate >= 0 && failRate < 3) {
        flag(user, "maintains high attack accuracy", "fail rate: " + MathHelper.formatDouble(failRate, 2) + "%");
      }
      meta.attacks = 0;
      meta.swings = 0;
    }
  }

  @OnReceive(stage = BEFORE)
  public void evaluateSwingAccuracy(User user, ArmAnimationPacket packet) {
    if (!user.meta().protocol().sendsAttackSwingPackets()) return;
    if (canSample(user.meta().attack(), null)) metaOf(user).swings++;
  }

  private boolean canSample(AttackMetadata attack, @Nullable Entity incomingTarget) {
    Entity entity = attack.lastAttackedEntity();
    return entity != null && entity.ticksAlive >= 200 && entity.moving(0.05)
      && attack.recentlyAttackedSameTarget(incomingTarget, 500, 1000);
  }

  public static class ClickAccuracyMeta extends CheckCustomMetadata {
    public double attacks;
    public double swings;
  }
}

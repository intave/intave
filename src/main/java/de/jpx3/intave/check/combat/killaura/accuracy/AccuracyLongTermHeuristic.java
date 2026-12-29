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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.check.combat.killaura.ClassicHeuristic;
import de.jpx3.intave.check.combat.killaura.HeuristicsClassicType;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.ArmSwing;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AttackMetadata;
import de.jpx3.intave.user.meta.CheckCustomMetadata;

import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.share.EntityUseAction.ATTACK;

public final class AccuracyLongTermHeuristic extends ClassicHeuristic<AccuracyLongTermHeuristic.ClickAccuracyMeta> {
  public AccuracyLongTermHeuristic(Killaura parentCheck) {
    super(parentCheck, HeuristicsClassicType.ATTACK_ACCURACY, ClickAccuracyMeta.class);
  }

  @OnReceive(stage = BEFORE)
  public void evaluateFightAccuracy(User user, EntityInteraction packet) {
    if (packet.action() != ATTACK || !user.meta().protocol().sendsAttackSwingPackets()) {
      return;
    }
    Entity target = user.isDead() ? null : user.meta().connection().clientEntityById(packet.entityId());
    if (!canSample(user, target)) {
      return;
    }

    ClickAccuracyMeta meta = metaOf(user);
    meta.attacks++;
    meta.swings--;
    // Minecraft.clickMouse swings first in 1.8. Since 1.9 the swing completes the pair.
    if (!user.meta().protocol().combatUpdate()) {
      scoreCompletedAttacks(user, meta);
    }
  }

  @OnReceive(stage = BEFORE)
  public void evaluateSwingAccuracy(User user, ArmSwing packet) {
    if (!user.meta().protocol().sendsAttackSwingPackets() || !canSample(user, null)) {
      return;
    }
    ClickAccuracyMeta meta = metaOf(user);
    meta.swings++;
    if (user.meta().protocol().combatUpdate()) {
      scoreCompletedAttacks(user, meta);
    }
  }

  private void scoreCompletedAttacks(User user, ClickAccuracyMeta meta) {
    if (meta.attacks <= 80) {
      return;
    }
    double failRate = (meta.swings / meta.attacks) * 100.0;
    if (failRate >= 0 && failRate < 3) {
      flag(user, "violation.accuracy", "fail rate: " + MathHelper.formatDouble(failRate, 2) + "%");
    }
    meta.attacks = 0;
    meta.swings = 0;
  }

  private boolean canSample(User user, @Nullable Entity incomingTarget) {
    AttackMetadata attack = user.meta().attack();
    Entity entity = attack.lastAttackedEntity();
    long attackWindowMillis = user.meta().protocol().combatUpdate() ? 2000 : 500;
    return entity != null && entity.ticksAlive >= 200 && entity.moving(0.05)
      && attack.recentlyAttackedSameTarget(incomingTarget, attackWindowMillis, 1000);
  }

  public static class ClickAccuracyMeta extends CheckCustomMetadata {
    public double attacks;
    public double swings;
  }
}

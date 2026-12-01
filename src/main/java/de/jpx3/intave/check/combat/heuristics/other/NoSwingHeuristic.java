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

package de.jpx3.intave.check.combat.heuristics.other;

import de.jpx3.intave.check.combat.Heuristics;
import de.jpx3.intave.check.combat.heuristics.ClassicHeuristic;
import de.jpx3.intave.check.combat.heuristics.HeuristicsClassicType;
import de.jpx3.intave.check.movement.physics.environment.SimulationEnvironment;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.packet.contract.immutable.ArmAnimationPacket;
import de.jpx3.intave.packet.contract.immutable.EntityUsePacket;
import de.jpx3.intave.packet.contract.immutable.OncePerTick;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;

import static de.jpx3.intave.check.movement.physics.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.share.EntityUseAction.ATTACK;

public final class NoSwingHeuristic extends ClassicHeuristic<NoSwingHeuristic.NoSwingMeta> {

  public NoSwingHeuristic(Heuristics parentCheck) {
    super(parentCheck, HeuristicsClassicType.NO_SWING, NoSwingMeta.class);
  }

  @OnReceive(stage = BEFORE)
  public void entityHit(User user, EntityUsePacket packet) {
    if (packet.action() == ATTACK) {
      metaOf(user).attacksThisTick++;
    }
  }

  @OnReceive(stage = BEFORE)
  public void swing(User user, ArmAnimationPacket packet) {
    metaOf(user).swingsThisTick++;
  }

  @OnReceive(stage = BEFORE, priority = NORMAL)
  public void clientTickUpdate(User user, OncePerTick packet, PacketReceiveEvent event) {
    if (event.isCancelled() || !user.meta().movement().countsAsClientTick(packet)) return;
    SimulationEnvironment movementData = user.meta().movement();
    NoSwingMeta meta = metaOf(user);

    boolean missingSwing = meta.attacksThisTick > 0 && meta.swingsThisTick == 0;
    meta.swingsThisTick = 0;
    meta.attacksThisTick = 0;
    if (missingSwing && movementData.ticksPast(TELEPORT) != 0
      && user.meta().protocol().sendsAttackSwingPackets() && !user.meta().protocol().outdatedClient()) {
      String checkName = "swing:miss";
      flag(user, "missing swing packet on attack", "");
      user.nerf(AttackNerfStrategy.CANCEL, checkName);
    }
  }

  public static class NoSwingMeta extends CheckCustomMetadata {
    public int swingsThisTick;
    public int attacksThisTick;
  }
}

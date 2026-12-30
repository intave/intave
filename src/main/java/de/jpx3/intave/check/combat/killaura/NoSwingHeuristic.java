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

package de.jpx3.intave.check.combat.killaura;

import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.packet.contract.immutable.ArmSwing;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.packet.contract.immutable.OncePerTick;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.version.ProtocolVersions;

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.share.EntityUseAction.ATTACK;

public final class NoSwingHeuristic extends ClassicHeuristic<NoSwingHeuristic.NoSwingMeta> {

  public NoSwingHeuristic(Killaura parentCheck) {
    super(parentCheck, HeuristicsClassicType.NO_SWING, NoSwingMeta.class);
  }

  @OnReceive(stage = BEFORE)
  public void entityHit(User user, EntityInteraction packet) {
    if (packet.action() != ATTACK) return;
    // 1.21.11 sends ATTACK for camera selection but skips the spectator swing in startAttack.
    if (user.protocolVersion() == ProtocolVersions.VER_1_21_11
      && user.meta().abilities().inGameModeIncludePending(GameMode.SPECTATOR)) return;
    metaOf(user).attacksThisTick++;
  }

  @OnReceive(stage = BEFORE)
  public void swing(User user, ArmSwing packet) {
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
      && user.meta().protocol().sendsAttackSwingPackets()) {
      String checkName = "swing:miss";
      flag(user, "violation.missingSwing", "");
      user.nerf(AttackNerfStrategy.CANCEL, Killaura.class, checkName);
    }
  }

  public static class NoSwingMeta extends CheckCustomMetadata {
    public int swingsThisTick;
    public int attacksThisTick;
  }
}

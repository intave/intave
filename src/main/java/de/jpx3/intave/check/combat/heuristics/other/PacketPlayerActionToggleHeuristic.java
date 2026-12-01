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
import de.jpx3.intave.packet.contract.immutable.OncePerTick;
import de.jpx3.intave.packet.contract.immutable.PlayerActionPacket;
import de.jpx3.intave.share.PlayerAction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.*;

import static de.jpx3.intave.check.movement.physics.environment.MoveMetric.FLYING_PACKET_ACCURATE;
import static de.jpx3.intave.check.movement.physics.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;

public final class PacketPlayerActionToggleHeuristic extends ClassicHeuristic<PacketPlayerActionToggleHeuristic.PacketSprintToggleHeuristicMeta> {
  public PacketPlayerActionToggleHeuristic(Heuristics parentCheck) {
    super(parentCheck, HeuristicsClassicType.SPRINT_TOGGLES, PacketSprintToggleHeuristicMeta.class);
  }

  @OnReceive(stage = AFTER, priority = NORMAL)
  public void clientTickUpdate(User user, OncePerTick packet) {
    if (user.meta().movement().countsAsClientTick(packet)) {
      metaOf(user).reset();
    }
  }

  @OnReceive(stage = BEFORE)
  public void receiveEntityAction(User user, PlayerActionPacket packet) {
    MetadataBundle meta = user.meta();
    SimulationEnvironment movementData = meta.movement();
    AbilityMetadata abilityData = meta.abilities();
    ProtocolMetadata clientData = meta.protocol();
    PunishmentMetadata punishmentData = user.meta().punishment();
    PacketSprintToggleHeuristicMeta heuristicMeta = metaOf(user);

    PlayerAction action = packet.playerAction();

    boolean sprint = action == PlayerAction.START_SPRINTING || action == PlayerAction.STOP_SPRINTING;
    boolean sneak = action.isSneakRelated();
    if (!sprint && !sneak) {
      return;
    }

    if (abilityData.ignoringMovementPackets()) {
      heuristicMeta.reset();
      return;
    }

    if (movementData.ticksPast(TELEPORT) < 10) {
      return;
    }

    boolean flag = sprint
      ? heuristicMeta.sprintTogglesInTick++ >= 1
      : heuristicMeta.sneakTogglesInTick++ >= 1;

    if (flag) {
      boolean flyingPacketStream = clientData.emptyFlyingPacketsAreExplicitlySentCLIENTSIDE();
      boolean checkable = flyingPacketStream || !movementData.receivedFlyingPacketIn(20);
      if (checkable) {
        String message = sprint
          ? "sent too many sprint toggles per tick"
          : "sent too many sneak toggles per tick";
        int toggleCount = sprint
          ? heuristicMeta.sprintTogglesInTick
          : heuristicMeta.sneakTogglesInTick;
        String details = "toggles: " + toggleCount;
        if (!flyingPacketStream) {
          details += ", last flying: " + movementData.ticksPast(FLYING_PACKET_ACCURATE) + " ticks ago";
        }
//        flag(user, message, details);
//
//        boolean cancel = (flyingPacketStream || Hypot.fast(movementData.offsetMotionX(), movementData.offsetMotionZ()) > 0.2) && heuristicMeta.threshold++ > 3;
//        if (cancel) {
//          if (sprint) {
//            //dmc12
//            user.nerf(AttackNerfStrategy.CANCEL, "sprint:toggles");
//          } else {
//            punishmentData.timeLastSneakToggleCancel = System.currentTimeMillis();
//            Synchronizer.synchronize(() -> DataWatcherAccess.setDataWatcherFlag(player, WATCHER_SNEAK_ID, false));
//          }
//        }
      }
    } else if (heuristicMeta.threshold > 0) {
      heuristicMeta.threshold -= 0.01;
    }
  }

  public static final class PacketSprintToggleHeuristicMeta extends CheckCustomMetadata {
    public int sprintTogglesInTick;
    public int sneakTogglesInTick;
    public double threshold;

    public void reset() {
      sprintTogglesInTick = 0;
      sneakTogglesInTick = 0;
    }
  }
}

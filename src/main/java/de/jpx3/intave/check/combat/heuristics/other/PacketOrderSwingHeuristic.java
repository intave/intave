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

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.combat.Heuristics;
import de.jpx3.intave.check.combat.heuristics.ClassicHeuristic;
import de.jpx3.intave.check.combat.heuristics.HeuristicsClassicType;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.packet.contract.immutable.ArmAnimationPacket;
import de.jpx3.intave.packet.contract.immutable.EntityUsePacket;
import de.jpx3.intave.packet.contract.immutable.OncePerTick;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;

import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.share.EntityUseAction.ATTACK;

public final class PacketOrderSwingHeuristic extends ClassicHeuristic<PacketOrderSwingHeuristic.PacketOrderSwingHeuristicMeta> {
  private final IntavePlugin plugin;

  public PacketOrderSwingHeuristic(Heuristics parentCheck) {
    super(parentCheck, HeuristicsClassicType.SWING_ORDER, PacketOrderSwingHeuristicMeta.class);
    this.plugin = IntavePlugin.singletonInstance();
  }

  @OnReceive(stage = AFTER, priority = NORMAL)
  public void clientTickUpdate(User user, OncePerTick packet) {
    if (user.meta().movement().countsAsClientTick(packet)) {
      metaOf(user).swingTick = false;
    }
  }

  @OnReceive(stage = BEFORE)
  public void receiveSwing(User user, ArmAnimationPacket packet) {
    metaOf(user).swingTick = true;
  }

  @OnReceive(stage = BEFORE)
  public void receiveUseEntity(User user, EntityUsePacket packet) {
    ProtocolMetadata protocol = user.meta().protocol();
    PacketOrderSwingHeuristicMeta heuristicMeta = metaOf(user);
    if (user.meta().abilities().ignoringMovementPackets()) {
      return;
    }
    if (packet.action() == ATTACK && protocol.emptyFlyingPacketsAreExplicitlySentCLIENTSIDE() && !heuristicMeta.swingTick) {
      flag(user, "swing not correlated with attack", "version: " + protocol.versionString());
      //dmc11
      user.nerf(AttackNerfStrategy.DMG_LIGHT, "11");
    }
  }

  public static final class PacketOrderSwingHeuristicMeta extends CheckCustomMetadata {
    private boolean swingTick;
  }
}

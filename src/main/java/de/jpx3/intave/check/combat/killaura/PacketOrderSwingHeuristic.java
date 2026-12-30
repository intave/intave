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
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.packet.contract.immutable.ArmSwing;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.packet.contract.immutable.OncePerTick;
import de.jpx3.intave.packet.contract.immutable.RespawnPacket;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;

import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.share.EntityUseAction.ATTACK;

public final class PacketOrderSwingHeuristic extends ClassicHeuristic<PacketOrderSwingHeuristic.PacketOrderSwingHeuristicMeta> {
  private static final Correction MISSING_SWING = Correction.builderFor(Killaura.class)
    .withType(CorrectionType.ATTACK_PREVENTION)
    .withReason("missing_swing")
    .build();

  public PacketOrderSwingHeuristic(Killaura parentCheck) {
    super(parentCheck, HeuristicsClassicType.SWING_ORDER, PacketOrderSwingHeuristicMeta.class);
  }

  @OnSend(stage = AFTER)
  public void sentRespawn(User user, RespawnPacket packet) {
    metaOf(user).swingTick = false;
  }

  @OnReceive(stage = AFTER, priority = NORMAL)
  public void clientTickUpdate(User user, OncePerTick packet) {
    if (user.meta().movement().countsAsClientTick(packet)) {
      metaOf(user).swingTick = false;
    }
  }

  @OnReceive(stage = BEFORE)
  public void receiveSwing(User user, ArmSwing packet) {
    PacketOrderSwingHeuristicMeta meta = metaOf(user);
    meta.swingTick = true;
    meta.acknowledgedRespawns = user.meta().movement().acknowledgedRespawns;
  }

  @OnReceive(priority = EARLY)
  public void receiveUseEntity(User user, Cancellable cancellable, EntityInteraction packet) {
    ProtocolMetadata protocol = user.meta().protocol();
    if (packet.action() != ATTACK || !protocol.emptyFlyingPacketsAreExplicitlySent()
      || user.meta().abilities().ignoringMovementPackets()) {
      return;
    }
    // Legacy clients swing before each attack, even for multiple clicks in one tick.
    PacketOrderSwingHeuristicMeta meta = metaOf(user);
    if (!meta.swingTick || meta.acknowledgedRespawns != user.meta().movement().acknowledgedRespawns) {
      Modules.correctionProcessor().apply(user, MISSING_SWING, () -> cancellable.setCancelled(true));
      flag(user, "violation.swingOrder", "version: " + protocol.versionString());
      user.nerf(AttackNerfStrategy.DMG_LIGHT, Killaura.class, "11");
    }
    meta.swingTick = false;
  }

  public static final class PacketOrderSwingHeuristicMeta extends CheckCustomMetadata {
    private boolean swingTick;
    private int acknowledgedRespawns;
  }
}

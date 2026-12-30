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

import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.packet.contract.immutable.RespawnPacket;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.version.ProtocolVersions;

import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;
import static de.jpx3.intave.packet.ListenerPriority.LATER;
import static de.jpx3.intave.packet.ListenerStage.AFTER;

public final class CivbreakHeuristic extends MetaCheckPart<Killaura, CivbreakHeuristic.CivbreakMeta> {
  private static final Correction MISSING_START = Correction.builderFor(Killaura.class)
    .withType(CorrectionType.BLOCK_BREAK_PREVENTION)
    .withReason("stop_without_start")
    .build();


  public CivbreakHeuristic(Killaura parentCheck) {
    super(parentCheck, CivbreakMeta.class);
  }

  @OnSend(stage = AFTER)
  public void sentRespawn(User user, RespawnPacket packet) {
    metaOf(user).isMining = false;
  }

  @OnReceive(priority = LATER, cancellationPolicy = RECEIVE_CANCELLED)
  public void receiveDig(User user, BlockDigPacket packet, Cancellable cancellable) {
    // Record an accepted start before Interaction can hold it for replay.
    if (packet.action() == PlayerDigAction.START_DESTROY_BLOCK && !cancellable.isCancelled()) {
      CivbreakMeta meta = metaOf(user);
      meta.isMining = true;
      meta.acknowledgedRespawns = user.meta().movement().acknowledgedRespawns;
      return;
    }
    if (packet.action() != PlayerDigAction.STOP_DESTROY_BLOCK) {
      return;
    }
    CivbreakMeta meta = metaOf(user);
    // Starting in 1.14 a client can legitimately stop again without sending another start.
    boolean active = meta.isMining && meta.acknowledgedRespawns == user.meta().movement().acknowledgedRespawns;
    if (!active && !cancellable.isCancelled() && user.protocolVersion() < ProtocolVersions.VER_1_14) {
      Modules.correctionProcessor().apply(user, MISSING_START, () -> cancellable.setCancelled(true));
    }
    meta.isMining = false;
  }

  public static final class CivbreakMeta extends CheckCustomMetadata {
    private boolean isMining;
    private int acknowledgedRespawns;
  }
}

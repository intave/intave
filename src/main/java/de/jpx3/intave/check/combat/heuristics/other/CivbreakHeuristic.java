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

import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.combat.Heuristics;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import org.bukkit.event.Cancellable;

import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;
import static de.jpx3.intave.packet.ListenerPriority.LATER;

public final class CivbreakHeuristic extends MetaCheckPart<Heuristics, CivbreakHeuristic.CivbreakMeta> {

  public CivbreakHeuristic(Heuristics parentCheck) {
    super(parentCheck, CivbreakMeta.class);
  }

  @OnReceive(priority = LATER, cancellationPolicy = RECEIVE_CANCELLED)
  public void receiveDig(User user, BlockDigPacket packet, Cancellable cancellable) {
    // Record an accepted start before InteractionRaytrace can hold it for replay.
    if (packet.action() == PlayerDigAction.START_DESTROY_BLOCK && !cancellable.isCancelled()) {
      metaOf(user).isMining = true;
      return;
    }
    if (packet.action() != PlayerDigAction.STOP_DESTROY_BLOCK) return;
    CivbreakMeta meta = metaOf(user);
    // Starting in 1.14 a client can legitimately stop again without sending another start.
    if (!meta.isMining && user.protocolVersion() < ProtocolMetadata.VER_1_14) {
      cancellable.setCancelled(true);
    }
    meta.isMining = false;
  }

  public static final class CivbreakMeta extends CheckCustomMetadata {
    private boolean isMining;
  }
}

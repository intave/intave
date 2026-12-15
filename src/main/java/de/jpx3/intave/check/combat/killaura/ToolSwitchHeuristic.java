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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.packet.contract.immutable.HeldItemSlot;
import de.jpx3.intave.packet.contract.immutable.OncePerTick;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;

import static de.jpx3.intave.packet.ListenerPriority.LATER;
import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;

public class ToolSwitchHeuristic extends ClassicHeuristic<ToolSwitchHeuristic.ToolSwitchHeuristicMeta> {
  public ToolSwitchHeuristic(Killaura parentCheck) {
    super(parentCheck, HeuristicsClassicType.TOOL_SWITCH, ToolSwitchHeuristicMeta.class);
  }

  @OnReceive(stage = AFTER, priority = NORMAL)
  public void clientTickUpdate(User user, OncePerTick packet) {
    if (!user.meta().movement().countsAsClientTick(packet)) return;
    ToolSwitchHeuristicMeta meta = metaOf(user);
    meta.ticksSinceLastBreak++;
    meta.ticksSinceLastStop++;
  }

  @OnReceive(priority = LATER, stage = BEFORE)
  public void receiveBlockBreakAction(User user, BlockDigPacket packet) {
    PlayerDigAction digType = packet.action();
    if (digType == null) return;
    ToolSwitchHeuristicMeta meta = metaOf(user);

    if (digType == PlayerDigAction.START_DESTROY_BLOCK) {
      meta.breakingBlock = packet.blockPosition();
      meta.suspiciousBreakStart = false;
      meta.ticksSinceLastBreak = 0;
    } else if (digType == PlayerDigAction.ABORT_DESTROY_BLOCK) {
      meta.breakingBlock = null;
      meta.suspiciousBreakStart = false;
    } else if (digType == PlayerDigAction.STOP_DESTROY_BLOCK) {
      if (meta.breakingBlock == null || !meta.breakingBlock.equals(packet.blockPosition())) {
        meta.suspiciousBreakStart = false;
      }
      meta.breakingBlock = null;
      meta.ticksSinceLastStop = 0;
    }
  }

  // PlayerHandTracker updates handSlot at FIRST in the same stage.
  @OnReceive(priority = LATER)
  public void receiveHeldItemSlotChange(User user, HeldItemSlot packet) {
    ToolSwitchHeuristicMeta meta = metaOf(user);

    // Vanilla can start the next block and send its tool selection one tick after the previous stop.
    // That selection belongs only to the new break.
    if (meta.breakingBlock != null) {
      if (meta.ticksSinceLastBreak <= 1) {
        meta.suspiciousBreakStart = true;
        meta.lastSlot = user.meta().inventory().handSlot();
      }
      return;
    }

    if (meta.suspiciousBreakStart && meta.ticksSinceLastStop <= 1 && meta.lastSlot == packet.slot()) {
      meta.suspiciousBreakStart = false;

      // Violate if buffer is too high
      if (++meta.vl > 3) {
        flag(
          user,
          "sent suspicious slot packets while breaking blocks",
          meta.ticksSinceLastStop + " ticks since stopping"
        );

        // Apply damage cancel if this happens too often
        if (++meta.cancelVl > 1) {
          user.nerf(AttackNerfStrategy.DMG_LIGHT, "205");
        }

        meta.vl = 0;
      }
    }
  }

  public static class ToolSwitchHeuristicMeta extends CheckCustomMetadata {
    public @Nullable BlockPosition breakingBlock;
    public int ticksSinceLastBreak;
    public int ticksSinceLastStop;
    public int lastSlot;
    public boolean suspiciousBreakStart;
    public int vl;
    public int cancelVl;
  }
}

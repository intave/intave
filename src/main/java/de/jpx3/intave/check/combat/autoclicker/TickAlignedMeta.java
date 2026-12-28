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

package de.jpx3.intave.check.combat.autoclicker;

import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.user.meta.CheckCustomMetadata;

import java.util.LinkedList;
import java.util.List;

public class TickAlignedMeta extends CheckCustomMetadata {
  final int historyLength = 40;
  final List<TickAlignedHistoryBlueprint.TickAction> tickActions = new LinkedList<>();
  final List<Integer> tickIntensity = new LinkedList<>();
  final List<Boolean> inBlockBreak = new LinkedList<>();
  boolean breakingBlock;
  boolean pendingBreakState;
  long bottleUsePacketNumber;
  PlayerHand bottleHand;
  int clicks, attacks, places;
  int tickCount;

  {
    for (int i = 0; i < historyLength; i++) {
      tickActions.add(TickAlignedHistoryBlueprint.TickAction.NOTHING);
      tickIntensity.add(0);
      inBlockBreak.add(false);
//      streakLength.add(0);
    }
  }
}

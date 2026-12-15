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

import de.jpx3.intave.check.combat.Autoclicker;
import de.jpx3.intave.user.User;

import java.util.ArrayList;
import java.util.List;

public final class Bursts extends TickAlignedHistoryBlueprint<Bursts.BurstMeta> {
  public Bursts(Autoclicker parentCheck) {
    super(parentCheck, BurstMeta.class);
  }

  @Override
  public void analyzeClicks(User user, BurstMeta meta) {
    int consecutiveClicks = 0;
    boolean cancel = meta.breakingBlock;

    List<Integer> streaks = new ArrayList<>();
    List<Boolean> doubleClick = new ArrayList<>();
    boolean doubleClickOccurred = false;

    List<TickAction> tickActions = meta.tickActions;

    for (int i = 0; i < tickActions.size(); i++) {
      TickAction tickAction = tickActions.get(i);
      // An idle tick can clear breakingBlock before the client sends its abort.
      // Use the state at the time of each swing and keep explicit attacks.
      if (tickAction == TickAction.ATTACK || (tickAction == TickAction.CLICK && !meta.inBlockBreak.get(i))) {
        consecutiveClicks++;
        if (meta.tickIntensity.get(i) > 1) {
          doubleClickOccurred = true;
        }
      } else {
        if (consecutiveClicks > 5) {
          streaks.add(consecutiveClicks);
          doubleClick.add(doubleClickOccurred);
          doubleClickOccurred = false;
        }
        consecutiveClicks = 0;
      }

      if (tickAction == TickAction.PLACE) {
        cancel = true;
      }
    }

    int vl = 0;
    boolean anyDoubleClick = false;

    for (int i = 0; i < streaks.size(); i++) {
      Integer streak = streaks.get(i);
      Boolean doubleClicked = doubleClick.get(i);
      vl += streak + (doubleClicked ? -1 : 2);
      if (doubleClicked) {
        anyDoubleClick = true;
      }
    }

    // We will flag the player if the tick action is not place and reached the violation limit
    if (!cancel && vl >= 20) {
      flag(user, "exhibits click bursts" + (!anyDoubleClick ? " without double clicks" : ""), 5);
    }
  }

  public static class BurstMeta extends TickAlignedMeta {

  }
}

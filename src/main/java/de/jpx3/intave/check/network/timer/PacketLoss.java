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

package de.jpx3.intave.check.network.timer;

import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationContext;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.entity.Player;

@Deprecated
public final class PacketLoss extends MetaCheckPart<Timer, PacketLoss.PacketLossMeta> {
  private static final double AVERAGE = 50;
  private final BalanceButActuallyGood balanceButActuallyGood;

  public PacketLoss(
    Timer parentCheck,
    BalanceButActuallyGood balanceButActuallyGood
  ) {
    super(parentCheck, PacketLossMeta.class);
    this.balanceButActuallyGood = balanceButActuallyGood;
  }

  public void clientTickUpdate(Player player) {
    User user = userOf(player);

    long now = System.currentTimeMillis();

    PacketLossMeta packetLossMeta = metaOf(user);

    long lastFlying = packetLossMeta.lastFlying;
    packetLossMeta.lastFlying = now;

    if (lastFlying == -1) {
      return;
    }

    long diff = now - lastFlying;

    double max = AVERAGE * 1.25;
    if (diff > max) {
      if (++packetLossMeta.lossWave > 2) {

        if (packetLossMeta.vl++ > 2) {
          Violation violation = Violation.builderFor(Timer.class).forPlayer(player)
            .withTranslatedMessage("violation.delay")
            .withVL(0.5)
            .build();
          ViolationContext violationContext = Modules.violationProcessor().processViolation(violation);
          if (violationContext.shouldCounterThreat()) {
            MovementMetadata movementData = user.meta().movement();
            movementData.invalidMovement = true;


            balanceButActuallyGood.reset(user);
          }

        }

      }
    } else {
      packetLossMeta.lossWave = 0;
      packetLossMeta.vl = Math.max(packetLossMeta.vl - 0.1, 0);
    }

  }

  public static final class PacketLossMeta extends CheckCustomMetadata {
    public long lastFlying = -1;
    public int lossWave;
    public double vl;

  }
}
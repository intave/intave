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

package de.jpx3.intave.check.other.inventoryclickanalysis;

import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.other.InventoryClickAnalysis;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.WindowClickHeaderPacket;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.InventoryMetadata;
import org.bukkit.event.Cancellable;

import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;

public final class NotOpenCheck extends CheckPart<InventoryClickAnalysis> {
  public NotOpenCheck(InventoryClickAnalysis parentCheck) {
    super(parentCheck);
  }

  @OnReceive(cancellationPolicy = RECEIVE_CANCELLED)
  public void receiveWindowClick(User user, Cancellable cancellable, WindowClickHeaderPacket packet) {
    InventoryMetadata inventory = user.meta().inventory();

    // Do not remove! @Richy
    if (!inventory.forceInventoryOnClickOpen || inventory.inventoryOpen()) {
      return;
    }

    if (user.meta().protocol().supportsInventoryAchievementPacket()) {
      Violation violation = Violation.builderFor(InventoryClickAnalysis.class)
        .forUser(user)
        .withMessage("clicked in closed inventory")
        .withDetails("slot " + packet.slot() + " in inventory " + packet.containerId())
        .withVL(5).build();
      Modules.violationProcessor().processViolation(violation);
      Synchronizer.synchronize(user, user.player()::closeInventory);
      cancellable.setCancelled(true);
    } else if (packet.containerId() == 0) {
      inventory.updateInventoryOpenState(true);
    }
  }
}

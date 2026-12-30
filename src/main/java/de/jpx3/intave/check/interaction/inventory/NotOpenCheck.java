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

package de.jpx3.intave.check.interaction.inventory;

import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.interaction.Inventory;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.WindowClickHeaderPacket;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.InventoryMetadata;

import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;

public final class NotOpenCheck extends CheckPart<Inventory> {
  private static final Correction CLOSED_INVENTORY = Correction.builderFor(Inventory.class)
    .withType(CorrectionType.INVENTORY_ACTION_PREVENTION)
    .withReason("closed_inventory")
    .build();

  public NotOpenCheck(Inventory parentCheck) {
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
      Violation violation = Violation.builderFor(Inventory.class)
        .forUser(user)
        .withTranslatedMessage("violation.closedInventory")
        .withDetails("slot " + packet.slot() + " in inventory " + packet.containerId())
        .withVL(5).build();
      Modules.violationProcessor().processViolation(violation);
      if (!cancellable.isCancelled() && Modules.correctionProcessor().apply(user, CLOSED_INVENTORY, () -> cancellable.setCancelled(true))) {
        user.closeInventory();
      }
    } else if (packet.containerId() == 0) {
      inventory.updateInventoryOpenState(true);
    }
  }
}

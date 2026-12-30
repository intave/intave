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
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.math.Hypot;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.WindowClickHeaderPacket;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.Input;
import de.jpx3.intave.share.WindowClickType;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;

import static de.jpx3.intave.check.movement.environment.MoveMetric.INVENTORY_OPEN;

public final class OnMoveCheck extends CheckPart<Inventory> {
  private static final Correction INVENTORY_WALK = Correction.builderFor(Inventory.class)
    .withType(CorrectionType.INVENTORY_ACTION_PREVENTION)
    .withReason("inventory_walk")
    .build();

  public OnMoveCheck(Inventory parentCheck) {
    super(parentCheck);
  }

  @OnReceive
  public void receiveWindowClick(User user, Cancellable cancellable, WindowClickHeaderPacket packet) {
    // Drag packets produce a separate inventory-drag event. Creative slot edits use a different packet.
    if (packet.clickType() == WindowClickType.QUICK_CRAFT
      || !user.meta().inventory().playerInventory().acceptsMenuClick(user.protocolVersion(), packet.containerId(), packet.slot())) {
      return;
    }

    MovementMetadata movementData = user.meta().movement();
    // A chest can open between client ticks. Only the step before the menu opened is stale.
    if (packet.containerId() > 0 && user.meta().protocol().sendsClientTickEnd()
      && user.meta().inventory().inventoryOpen() && movementData.ticks(INVENTORY_OPEN) == 0
      && !movementData.tickHadPosition) {
      return;
    }

    int keyForward = movementData.keyForward;
    int keyStrafe = movementData.keyStrafe;

    if (movementData.simulator() == Simulators.ELYTRA) {
      return;
    }

    // Be more lenient when a flying packet was sent
    if (movementData.inWeb || movementData.receivedFlyingPacketIn(2)) {
      return;
    }

    // A key release can arrive without another movement packet. The simulated keys and
    // displacement still describe the last step until the client reports movement again.
    if (user.meta().protocol().sendsInputs()) {
      Input input = movementData.input;
      if (input.forward() == 0 && input.strafe() == 0) {
        return;
      }
    }

    double distanceMoved = Hypot.fast(movementData.offsetMotionX(), movementData.offsetMotionZ());
    double distanceRequirement = movementData.isSneaking() ? 0.04 : 0.1;
    if ((keyForward != 0 || keyStrafe != 0) && distanceMoved > distanceRequirement) {
      Violation violation = Violation.builderFor(Inventory.class)
        .forUser(user)
        .withTranslatedMessage("violation.inventoryWalk")
        .withVL(0)
        .build();
      Modules.violationProcessor().processViolation(violation);
      if (!cancellable.isCancelled() && Modules.correctionProcessor().apply(user, INVENTORY_WALK, () -> cancellable.setCancelled(true))) {
        user.closeInventory();
      }
    }
  }
}

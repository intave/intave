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

package de.jpx3.intave.check.movement.branch;


import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.meta.InventoryMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;

import java.util.Collection;

import static de.jpx3.intave.check.movement.Movement.ITEM_USE_FAILURE_LIMIT;

final class UseItemBrancher extends MovementSearchBrancher {
  @Override
  public void branch(
    MovementSearchInput input,
    MovementSearchBranch inputBranch,
    Collection<MovementSearchBranch> outputBranches
  ) {
    InventoryMetadata inventory = input.user().meta().inventory();
    ProtocolMetadata protocol = input.user().meta().protocol();
    ItemProperties.ItemUseProfile released = inventory.forcedReleaseThisTick();
    if (!input.detectNoSlowdown()
      && (released != null || inventory.handActive() || input.environment().legacyItemUseReleaseUncertain())) {
      // Disabling enforcement permits unslowed movement without inventing a
      // slot switch or discarding the tracked client's slowed candidate.
      outputBranches.add(inputBranch.withHandActive(false));
    }
    if (released != null) {
      // A server-forced release is not a client slot switch or a voluntary release.
      outputBranches.add(protocol.combatUpdate()
        ? modernActiveBranch(input, inputBranch, released.canSprint(), released.speedMultiplier())
        : inputBranch.withSprintingSetTo(false).withHandActive(true));
      publishDebugState(input, inventory, "R");
      return;
    }
    if (!protocol.combatUpdate()) {
      branchLegacy(input, inputBranch, outputBranches, inventory);
      return;
    }

    if (!inventory.handActive()) {
      outputBranches.add(inputBranch.withHandActive(false));
      if (inventory.itemUseInterruptedBySlotSwitchThisTick()
        && itemUseStateObservable(inputBranch)) {
        // The selected-slot packet can race the movement that still used the
        // old stack. Preserve that final slowed movement for this packet only;
        // InventoryMetadata clears the interrupted snapshot at tick end.
        outputBranches.add(modernActiveBranch(
          input, inputBranch,
          inventory.interruptedItemAllowsSprinting(),
          inventory.interruptedItemUseSpeedMultiplier()
        ));
      }
      ItemProperties.ItemUseProfile selectedItemProfile = inventory.handUseProfile(PlayerHand.MAIN_HAND);
      // A held-slot packet can confirm the local switch inferred on the
      // preceding move. If use remains held, handleKeybinds starts the newly
      // selected item before the next player tick; its use packet may be
      // observed at the following movement boundary by protocol translation.
      if (inventory.itemUseSlotSwitchConfirmedThisTick()
        && selectedItemProfile != null
        && itemUseStateObservable(inputBranch)) {
        outputBranches.add(modernActiveBranch(
          input, inputBranch,
          selectedItemProfile.canSprint(), selectedItemProfile.speedMultiplier()
        ));
      }
      publishDebugState(input, inventory, "S");
      return;
    }

    MovementSearchBranch activeBranch = modernActiveBranch(
      input, inputBranch,
      inventory.activeItemAllowsSprinting(), inventory.activeItemUseSpeedMultiplier()
    );
    if (input.environment().legacyItemUseSlotSwitchPending()) {
      activeBranch = activeBranch.withLegacyItemUseSlotSwitchResolved();
    }
    outputBranches.add(activeBranch);

    // Minecraft#tick handles hotbar keys after MultiPlayerGameMode#tick sends
    // the selected slot, but before the player tick validates the used stack
    // and applies movement input. The client can therefore stop main-hand use
    // for one move before its selected-slot packet reaches the server.
    if (inventory.activeHand() == PlayerHand.MAIN_HAND
      && inventory.handActiveTicks > 0
      && itemUseStateObservable(inputBranch)
      && !input.environment().legacyItemUseSlotSwitchPending()
      && input.user().meta().movement().handItemSimulationFails < ITEM_USE_FAILURE_LIMIT) {
      outputBranches.add(inputBranch.withLegacyItemUseSlotSwitch());
    }
    publishDebugState(input, inventory, "R");
  }

  private MovementSearchBranch modernActiveBranch(
    MovementSearchInput input,
    MovementSearchBranch inputBranch,
    boolean itemAllowsSprinting,
    float speedMultiplier
  ) {
    MovementSearchBranch activeBranch = inputBranch.withHandActive(true, speedMultiplier);
    if (inputBranch.isSprinting()
      && !input.user().meta().protocol().sprintCompatibleWithHandActive(
        input.environment().isSprinting(),
        input.environment().areEyesInWater(),
        itemAllowsSprinting
      )) {
      activeBranch = activeBranch.withSprintingSetTo(false);
    }
    return activeBranch;
  }

  private void branchLegacy(
    MovementSearchInput input,
    MovementSearchBranch inputBranch,
    Collection<MovementSearchBranch> outputBranches,
    InventoryMetadata inventory
  ) {
    if (input.environment().legacyItemUseForcedReleaseApplied()) {
      outputBranches.add(inputBranch.withHandActive(false));
      publishDebugState(input, inventory, "F");
      return;
    }
    if (input.environment().legacyItemUseReleaseUncertain()) {
      // The injected legacy release reaches the client asynchronously. Keep
      // slowdown available until a movement packet selects the released state.
      outputBranches.add(
        inputBranch.withSprintingSetTo(false).withHandActive(true)
      );
      if (itemUseStateObservable(inputBranch)) {
        outputBranches.add(
          inputBranch.withLegacyItemUseReleaseResolved().withHandActive(false)
        );
      }
      publishDebugState(input, inventory, "U");
      return;
    }
    // EntityPlayerSP#onLivingUpdate scales input while using an item, then
    // clears sprinting before movement. Resolve that ordering on the branch;
    // never discard tracked item use to preserve a sprinting candidate.
    if (inventory.handActive()) {
      MovementSearchBranch activeBranch = inputBranch
        .withSprintingSetTo(false)
        .withHandActive(true);
      if (input.environment().legacyItemUseSlotSwitchPending()) {
        activeBranch = activeBranch.withLegacyItemUseSlotSwitchResolved();
      }
      outputBranches.add(activeBranch);

      // InventoryPlayer.currentItem changes before EntityPlayer#onUpdate clears
      // itemInUse, but C09 is sent at the start of the following client tick.
      // Permit that unannounced transition once and require the delayed slot
      // packet before permitting another one.
      if (inventory.handActiveTicks > 0
        && itemUseStateObservable(inputBranch)
        && !input.environment().legacyItemUseSlotSwitchPending()
        && input.user().meta().movement().handItemSimulationFails < ITEM_USE_FAILURE_LIMIT) {
        outputBranches.add(inputBranch.withLegacyItemUseSlotSwitch());
      }
      publishDebugState(input, inventory, "R");
      return;
    }
    outputBranches.add(inputBranch.withHandActive(false));
    publishDebugState(input, inventory, "S");
  }

  private boolean itemUseStateObservable(MovementSearchBranch branch) {
    return branch.moveConfig().forward() != 0
      || branch.moveConfig().strafe() != 0
      || branch.isSprinting();
  }

  private void publishDebugState(
    MovementSearchInput input,
    InventoryMetadata inventory,
    String state
  ) {
    if (input.user().receives(MessageChannel.DEBUG_ITEM_USE)
      && input.shouldUpdateItemUseDebug()) {
      inventory.itemUsePermissionDebug(state);
    }
  }
}

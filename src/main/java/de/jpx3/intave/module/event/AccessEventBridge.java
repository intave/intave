package de.jpx3.intave.module.event;

import ac.intave.access.event.BlockSnapshot;
import ac.intave.access.event.CorrectionType;
import ac.intave.access.event.IntaveBlockBreakPermissionEvent;
import ac.intave.access.event.IntaveBlockPlacePermissionEvent;
import ac.intave.access.event.IntaveBucketActionPermissionEvent;
import ac.intave.access.event.IntaveInteractionPermissionEvent;
import ac.intave.access.event.ItemSnapshot;
import de.jpx3.intave.accessbackend.AccessEventDispatcher;
import de.jpx3.intave.module.correction.Correction;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.inventory.ItemStack;

/** Dispatch detached Access events after legacy listeners and copy decisions back before the caller resumes. */
final class AccessEventBridge {
  private final AccessEventDispatcher dispatcher;

  AccessEventBridge(AccessEventDispatcher dispatcher) {
    this.dispatcher = dispatcher;
  }

  void fire(IntaveEvent event) {
    if (event instanceof IntaveViolationEvent && dispatcher.hasListeners(ac.intave.access.event.IntaveViolationEvent.class)) {
      IntaveViolationEvent source = (IntaveViolationEvent) event;
      ac.intave.access.event.IntaveViolationEvent violation = new ac.intave.access.event.IntaveViolationEvent(
        source.player().getUniqueId(), source.checkName(), source.compactMessage(), source.details(),
        source.violationLevelBeforeViolation(), source.violationLevelAfterViolation());
      violation.suggestReaction(ac.intave.access.event.IntaveViolationEvent.Reaction.valueOf(source.reaction().name()));
      dispatcher.fire(violation);
      source.suggestReaction(IntaveViolationEvent.Reaction.valueOf(violation.reaction().name()));
    } else if (event instanceof IntaveCommandExecutionEvent
      && dispatcher.hasListeners(ac.intave.access.event.IntaveCommandExecutionEvent.class)) {
      IntaveCommandExecutionEvent source = (IntaveCommandExecutionEvent) event;
      ac.intave.access.event.IntaveCommandExecutionEvent command = new ac.intave.access.event.IntaveCommandExecutionEvent(
        source.player().getUniqueId(), source.command(), source.violationCheck(), source.violationMessage(),
        source.violationDetails(), source.activationVL(), source.delayedExecute());
      fireCancellable(source, command);
      source.setCommand(command.command());
    } else if (event instanceof IntaveCorrectionEvent
      && dispatcher.hasListeners(ac.intave.access.event.IntaveCorrectionEvent.class)) {
      IntaveCorrectionEvent source = (IntaveCorrectionEvent) event;
      Correction correction = source.correction();
      fireCancellable(source, new ac.intave.access.event.IntaveCorrectionEvent(
        source.player().getUniqueId(), correction.checkName(), CorrectionType.valueOf(correction.type().name()),
        correction.reason(), correction.details()));
    } else if (event instanceof IntaveCreateEmulatedEntityEvent
      && dispatcher.hasListeners(ac.intave.access.event.IntaveCreateEmulatedEntityEvent.class)) {
      IntaveCreateEmulatedEntityEvent source = (IntaveCreateEmulatedEntityEvent) event;
      Player observer = source.observer();
      if (observer != null) {
        dispatcher.fire(new ac.intave.access.event.IntaveCreateEmulatedEntityEvent(
          observer.getUniqueId(), source.reservedEntityId()));
      }
    } else if (event instanceof AsyncIntaveBlockBreakPermissionEvent
      && dispatcher.hasListeners(IntaveBlockBreakPermissionEvent.class)) {
      AsyncIntaveBlockBreakPermissionEvent source = (AsyncIntaveBlockBreakPermissionEvent) event;
      fireCancellable(source, new IntaveBlockBreakPermissionEvent(
        source.player().getUniqueId(), block(source.block())));
    } else if (event instanceof AsyncIntaveBlockPlacePermissionEvent
      && dispatcher.hasListeners(IntaveBlockPlacePermissionEvent.class)) {
      AsyncIntaveBlockPlacePermissionEvent source = (AsyncIntaveBlockPlacePermissionEvent) event;
      BlockSnapshot block = new BlockSnapshot(source.world().getUID(), source.blockX(), source.blockY(),
        source.blockZ(), source.type().name());
      fireCancellable(source, new IntaveBlockPlacePermissionEvent(
        source.player().getUniqueId(), block, source.isMainHand(), source.enumDirection(), source.variant()));
    } else if (event instanceof AsyncIntaveInteractionPermissionEvent
      && dispatcher.hasListeners(IntaveInteractionPermissionEvent.class)) {
      AsyncIntaveInteractionPermissionEvent source = (AsyncIntaveInteractionPermissionEvent) event;
      fireCancellable(source, new IntaveInteractionPermissionEvent(
        source.player().getUniqueId(), IntaveInteractionPermissionEvent.Action.valueOf(source.action().name()),
        item(source.itemStack()), block(source.block()), source.blockFace() == null ? null : source.blockFace().name()));
    } else if (event instanceof AsyncIntaveBukkitActionPermissionEvent
      && dispatcher.hasListeners(IntaveBucketActionPermissionEvent.class)) {
      AsyncIntaveBukkitActionPermissionEvent source = (AsyncIntaveBukkitActionPermissionEvent) event;
      fireCancellable(source, new IntaveBucketActionPermissionEvent(source.player().getUniqueId(),
        IntaveBucketActionPermissionEvent.BucketAction.valueOf(source.bucketAction().name()),
        block(source.blockClicked()), source.blockFace().name(), source.bucket().name(), item(source.itemInHand())));
    }
  }

  private <T extends ac.intave.access.event.IntaveEvent & ac.intave.access.event.Cancellable> void fireCancellable(
    Cancellable source, T event
  ) {
    event.setCancelled(source.isCancelled());
    dispatcher.fire(event);
    source.setCancelled(event.isCancelled());
  }

  private BlockSnapshot block(Block block) {
    if (block == null) {
      return null;
    }
    return new BlockSnapshot(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ(), block.getType().name());
  }

  private ItemSnapshot item(ItemStack item) {
    return item == null ? null : new ItemSnapshot(item.getType().name(), item.getAmount(), item.getDurability());
  }
}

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

package de.jpx3.intave.world.permission;

import ac.intave.access.event.BlockSnapshot;
import ac.intave.access.event.IntaveBlockBreakPermissionEvent;
import ac.intave.access.event.IntaveBlockPlacePermissionEvent;
import ac.intave.access.event.IntaveBucketActionPermissionEvent.BucketAction;
import ac.intave.access.event.IntaveBucketActionPermissionEvent;
import ac.intave.access.event.IntaveInteractionPermissionEvent.Action;
import ac.intave.access.event.IntaveInteractionPermissionEvent;
import ac.intave.access.event.ItemSnapshot;
import de.jpx3.intave.accessbackend.AccessEventDispatcher;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;
import org.bukkit.block.BlockFace;

final class EventPermissionResolver implements BlockBreakPermissionCheck, BlockPlacePermissionCheck,
  BlockInteractionPermissionCheck, BucketActionPermissionCheck {
  private final AccessEventDispatcher events;

  EventPermissionResolver(AccessEventDispatcher events) {
    this.events = events;
  }

  @Override
  public boolean hasPermission(User user, BlockPosition position) {
    if (!events.hasListeners(IntaveBlockBreakPermissionEvent.class)) {
      return true;
    }
    IntaveBlockBreakPermissionEvent event = new IntaveBlockBreakPermissionEvent(user.player().getUniqueId(), snapshot(user, position));
    events.fire(event);
    return !event.isCancelled();
  }

  @Override
  public boolean hasPermission(User user, boolean mainHand, BlockPosition position, Direction face, BlockState state) {
    if (!events.hasListeners(IntaveBlockPlacePermissionEvent.class)) {
      return true;
    }
    BlockSnapshot block = snapshot(user, position, state.material());
    IntaveBlockPlacePermissionEvent event = new IntaveBlockPlacePermissionEvent(
      user.player().getUniqueId(), block, mainHand, face.getIndex(), state.indexInBlock());
    events.fire(event);
    return !event.isCancelled();
  }

  @Override
  public boolean hasPermission(User user, BucketAction action, BlockPosition position, Material bucket) {
    if (!events.hasListeners(IntaveBucketActionPermissionEvent.class)) {
      return true;
    }
    IntaveBucketActionPermissionEvent event = new IntaveBucketActionPermissionEvent(
      user.player().getUniqueId(), action, snapshot(user, position), BlockFace.SELF.name(), bucket.name(), null);
    events.fire(event);
    return !event.isCancelled();
  }

  @Override
  public boolean hasPermission(User user, Action action, @Nullable ItemStack item, @Nullable BlockPosition target, @Nullable Direction face) {
    if (!events.hasListeners(IntaveInteractionPermissionEvent.class)) {
      return true;
    }
    ItemSnapshot held = item == null ? null : new ItemSnapshot(item.material().name(), item.amount(), (short) item.damage());
    IntaveInteractionPermissionEvent event = new IntaveInteractionPermissionEvent(
      user.player().getUniqueId(), action, held, target == null ? null : snapshot(user, target), face == null ? null : face.name());
    events.fire(event);
    return !event.isCancelled();
  }

  private BlockSnapshot snapshot(User user, BlockPosition position) {
    return snapshot(user, position, user.blocks().typeAt(position));
  }

  private BlockSnapshot snapshot(User user, BlockPosition position, Material material) {
    return new BlockSnapshot(user.player().getWorld().getUID(), position.getX(), position.getY(), position.getZ(), material.name());
  }
}

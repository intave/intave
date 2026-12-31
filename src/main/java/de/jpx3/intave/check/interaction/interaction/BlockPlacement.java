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

package de.jpx3.intave.check.interaction.interaction;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.Block;
import de.jpx3.intave.block.BlockPlaceContext;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;

import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_5;

final class BlockPlacement {
  final BlockPosition position;
  final BlockState state;

  private BlockPlacement(BlockPosition position, BlockState state) {
    this.position = position;
    this.state = state;
  }

  static @Nullable BlockPlacement resolve(User user, Material item, BlockPosition target, Direction face, float hitY) {
    return resolve(user, item, target, face, hitY, false);
  }

  static @Nullable BlockPlacement resolve(User user, Material item, BlockPosition target, Direction face, float hitY, boolean inside) {
    BlockView blocks = user.blocks();
    if (item.isAir() || !item.isBlock() || !Blocks.supportedProtocolVersions().contains(user.protocolVersion())
      || !blocks.isChunkLoaded(target.getX() >> 4, target.getZ() >> 4) || !blocks.heightBounds().contains(target.getY())) {
      return null;
    }
    Block block = Blocks.forProtocol(user.protocolVersion()).get(item);
    if (block == null) {
      return null;
    }
    BlockState clicked = blocks.stateAt(target);
    boolean replace = clicked.block().canReplace(clicked, block, face, hitY);
    BlockPosition position = replace ? target : target.offset(face);
    if (!replace && (!blocks.isChunkLoaded(position.getX() >> 4, position.getZ() >> 4)
      || !blocks.heightBounds().contains(position.getY()))) {
      return null;
    }
    BlockState present = replace ? clicked : blocks.stateAt(position);
    if (!replace && !present.block().canReplace(present, block, null, hitY)) {
      return null;
    }
    BlockPlaceContext context = block.updatePlacementContext(new BlockPlaceContext(user, position, present, replace, face, hitY), inside);
    if (context == null) {
      return null;
    }
    BlockState state = block.stateForPlacement(context);
    return state == null ? null : new BlockPlacement(context.position, state);
  }

  boolean intersectsPlayer(User user) {
    if (state.material() == Material.SCAFFOLDING && user.protocolVersion() >= VER_1_21_5) {
      return false;
    }
    return Collision.playerInImaginaryBlock(user, user.meta().movement(), position, state);
  }
}

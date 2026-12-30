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

package de.jpx3.intave.module.dispatch;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.PistonBaseBlock;
import de.jpx3.intave.block.PistonReaction;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.tick.piston.PistonMovement.MovedBlock;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class PistonStructure {
  private static final int PUSH_LIMIT = 12;
  static final PistonStructure EMPTY = new PistonStructure(Collections.emptyList(), Collections.emptyList());

  final List<MovedBlock> blocks;
  final List<BlockPosition> slimeSources;

  private PistonStructure(List<MovedBlock> blocks, List<BlockPosition> slimeSources) {
    this.blocks = Collections.unmodifiableList(blocks);
    this.slimeSources = Collections.unmodifiableList(slimeSources);
  }

  static PistonStructure resolve(User user, BlockPosition base, Direction facing, boolean extending) {
    Resolver resolver = new Resolver(user, base, facing, extending);
    BlockPosition first = base.offset(facing, extending ? 1 : 2);
    if (!resolver.move(first, extending, null) || resolver.blocks.isEmpty()) {
      return EMPTY;
    }
    return new PistonStructure(resolver.blocks, resolver.slimeSources);
  }

  private static final class Resolver {
    private final User user;
    private final BlockPosition base;
    private final BlockPosition head;
    private final Direction push;
    private final boolean extending;
    private final Set<BlockPosition> moved = new HashSet<>();
    private final List<MovedBlock> blocks = new ArrayList<>();
    private final List<BlockPosition> slimeSources = new ArrayList<>();

    private Resolver(User user, BlockPosition base, Direction facing, boolean extending) {
      this.user = user;
      this.base = base;
      head = base.offset(facing);
      push = extending ? facing : facing.getOpposite();
      this.extending = extending;
    }

    /** Only the forward line has to move. A sticky face can slide past an immovable neighbor. */
    private boolean move(BlockPosition position, boolean pushed, @Nullable Material attachedTo) {
      if (position.equals(base)) {
        return !pushed;
      }
      if ((!extending && position.equals(head)) || moved.contains(position)) {
        return true;
      }
      BlockState state = user.world().stateAt(position);
      Material type = state.material();
      if (type.isAir() || (attachedTo == Material.SLIME_BLOCK && type == Material.HONEY_BLOCK)
        || (attachedTo == Material.HONEY_BLOCK && type == Material.SLIME_BLOCK)) {
        return true;
      }
      PistonReaction reaction = PistonBaseBlock.reaction(state, user.protocolVersion());
      if (reaction == PistonReaction.DESTROY || (!pushed && reaction == PistonReaction.PUSH_ONLY)) {
        return true;
      }
      BlockPosition destination = position.offset(push);
      if (reaction == PistonReaction.BLOCK || !user.world().heightBounds().contains(destination.getY())) {
        return !pushed;
      }
      if (blocks.size() == PUSH_LIMIT) {
        return false;
      }
      moved.add(position);
      boolean slime = type == Material.SLIME_BLOCK;
      boolean honey = type == Material.HONEY_BLOCK;
      blocks.add(new MovedBlock(position, state.collisionShape(user, user.world(), position).elementaryBoxes(), slime, honey));
      if (slime) {
        slimeSources.add(position);
      }
      if (!move(destination, true, null)) {
        return false;
      }
      if (slime || honey) {
        for (Direction side : Direction.values()) {
          if (side != push && !move(position.offset(side), false, type)) {
            return false;
          }
        }
      }
      return true;
    }
  }
}

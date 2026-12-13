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

package de.jpx3.intave.module.test.record.action;

import de.jpx3.intave.block.tick.piston.PistonMovement;
import de.jpx3.intave.block.tick.piston.PistonMovement.MovedBlock;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import io.netty.buffer.ByteBuf;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.*;

/** Insertion order relative to ClientTickEndAction disambiguates idle ticks at the same frame. */
public final class PistonAction extends Action {
  private static final StreamCodec<ByteBuf, ByteBuf, MovedBlock> BLOCK = StreamCodec.compound(
    BlockPosition.STREAM_CODEC, MovedBlock::source,
    BoundingBox.LIST_STREAM_CODEC, MovedBlock::boxes,
    BOOLEAN, MovedBlock::slime,
    BOOLEAN, MovedBlock::honey,
    MovedBlock::new
  );
  private static final StreamCodec<ByteBuf, ByteBuf, PistonMovement> MOVEMENT = StreamCodec.compound(
    BlockPosition.STREAM_CODEC, PistonMovement::base,
    INTEGER.beforeAndAfter(Direction::getFront, Direction::getIndex), PistonMovement::facing,
    BOOLEAN, PistonMovement::extending,
    listCodecOf(BLOCK), PistonMovement::blocks,
    PistonMovement::new
  );
  public static final StreamCodec<ByteBuf, ByteBuf, PistonAction> STREAM_CODEC = StreamCodec.compound(
    LONG, PistonAction::frameIndex,
    MOVEMENT, PistonAction::movement,
    PistonAction::new
  );

  private final long frameIndex;
  private final PistonMovement movement;

  public PistonAction(long frameIndex, PistonMovement movement) {
    this.frameIndex = frameIndex;
    this.movement = movement;
  }

  public long frameIndex() {
    return frameIndex;
  }

  public PistonMovement movement() {
    return movement;
  }

  @Override
  public @NotNull ActionType type() {
    return ActionType.PISTON;
  }

  @Override
  public boolean equals(Object obj) {
    if (!(obj instanceof PistonAction)) return false;
    PistonAction other = (PistonAction) obj;
    return frameIndex == other.frameIndex && movement.base().equals(other.movement.base())
      && movement.facing() == other.movement.facing() && movement.extending() == other.movement.extending()
      && movement.blocks().equals(other.movement.blocks());
  }

  @Override
  public int hashCode() {
    return Objects.hash(frameIndex, movement.base(), movement.facing(), movement.extending(), movement.blocks());
  }
}

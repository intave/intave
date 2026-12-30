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

package de.jpx3.intave.share;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.codec.StreamCodec;

import static de.jpx3.intave.codec.JsonStreamCodecs.field;
import static de.jpx3.intave.codec.JsonStreamCodecs.object;

public final class PositionedBlockState {
  public static final StreamCodec<JsonReader, JsonWriter, PositionedBlockState> JSON_CODEC = object(
    field("position", BlockPosition.JSON_CODEC, PositionedBlockState::position, BlockPosition.ORIGIN),
    field("state", BlockState.JSON_CODEC, PositionedBlockState::state, Blocks.AIR.defaultBlockState()),
    PositionedBlockState::new
  );

  private final BlockPosition position;
  private final BlockState state;

  public PositionedBlockState(BlockPosition position, BlockState state) {
    this.position = position;
    this.state = state;
  }

  public BlockPosition position() {
    return position;
  }

  public BlockState state() {
    return state;
  }
}

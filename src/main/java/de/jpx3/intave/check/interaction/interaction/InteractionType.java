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

import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.module.correction.CorrectionType;

import static de.jpx3.intave.check.interaction.Interaction.ResponseType.CANCEL;
import static de.jpx3.intave.check.interaction.Interaction.ResponseType.RAYTRACE_CAST;

public enum InteractionType {
  BREAK(CANCEL, false),
  START_BREAK(RAYTRACE_CAST, false),
  INTERACT(RAYTRACE_CAST, false),
  EMPTY_INTERACT(CANCEL, false),
  PLACE(RAYTRACE_CAST, false);

  final Interaction.ResponseType response;
  final boolean bufferAvailable;

  InteractionType(Interaction.ResponseType response, boolean bufferAvailable) {
    this.response = response;
    this.bufferAvailable = bufferAvailable;
  }

  public CorrectionType preventionType() {
    switch (this) {
      case BREAK:
      case START_BREAK:
        return CorrectionType.BLOCK_BREAK_PREVENTION;
      case PLACE:
        return CorrectionType.BLOCK_PLACEMENT_PREVENTION;
      case EMPTY_INTERACT:
        return CorrectionType.ITEM_USE_PREVENTION;
      default:
        return CorrectionType.BLOCK_INTERACTION_PREVENTION;
    }
  }

  public Interaction.ResponseType response() {
    return response;
  }
}

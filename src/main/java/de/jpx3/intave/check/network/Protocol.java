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

package de.jpx3.intave.check.network;

import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.network.protocol.*;

public final class Protocol extends Check {

  public Protocol() {
    super("Protocol", "protocol");

    appendCheckParts(
      new InvalidPitch(this),
      new SkinBlinker(this),
      new InvalidRelease(this)
    );
    appendPlayerCheckPart(SentSlotTwice.class);
    appendPlayerCheckPart(MoveTickLimit.class);
    appendPlayerCheckPart(Constraints.class);
    appendPlayerCheckPart(ElytraInput.class);
  }
}

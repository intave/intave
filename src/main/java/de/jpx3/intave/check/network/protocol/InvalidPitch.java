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

package de.jpx3.intave.check.network.protocol;

import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerRotation;
import de.jpx3.intave.user.User;

import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerStage.MUTABLE;

public final class InvalidPitch extends CheckPart<Protocol> {
  private static final Correction INVALID_PITCH = Correction.builderFor(Protocol.class)
    .withType(CorrectionType.ROTATION_MODIFICATION)
    .withReason("invalid_pitch")
    .build();

  public InvalidPitch(Protocol parentCheck) {
    super(parentCheck);
  }

  @OnReceive(stage = MUTABLE, priority = EARLY)
  public void receiveRotation(User user, MutablePlayerRotation packet) {
    if (user.meta().movement().ignoresMovement(packet)) return;
    float rotationPitch = packet.pitch();
    if (Math.abs(rotationPitch) > 90.000001f) {
      Modules.correctionProcessor().apply(user, INVALID_PITCH, () -> packet.setPitch(0f));
      String details = "pitch at " + MathHelper.formatDouble(rotationPitch, 4);
      Violation violation = Violation.builderFor(Protocol.class)
        .forUser(user).withTranslatedMessage("violation.invalidRotation").withDetails(details)
        .withVL(100)
        .build();
      Modules.violationProcessor().processViolation(violation);
    }
  }
}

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

package de.jpx3.intave.check.combat.macro;

import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.PlayerCheckPart;
import de.jpx3.intave.check.combat.Macro;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.HeldItemSlot;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.User;

import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_11;

public final class SpearSwapMacro extends PlayerCheckPart<Macro> {
  private static final double VL_DEDUCTION_PER_SECOND = 16 / 60d;
  private final CheckViolationLevelDecrementer decrementer;
  private boolean jabbed;

  public SpearSwapMacro(User user, Macro parentCheck) {
    super(user, parentCheck);
    decrementer = new CheckViolationLevelDecrementer(parentCheck, VL_DEDUCTION_PER_SECOND);
  }

  @OnReceive(stage = BEFORE)
  public void receiveDig(User user, BlockDigPacket packet) {
    if (user.protocolVersion() >= VER_1_21_11 && packet.action() == PlayerDigAction.STAB) {
      jabbed = true;
    }
  }

  @OnReceive(stage = BEFORE)
  public void receiveTickEnd(User user, ClientTickEndPacket packet) {
    if (user.protocolVersion() < VER_1_21_11) {
      return;
    }
    jabbed = false;
    decrementer.decrement(user, VL_DEDUCTION_PER_SECOND / 20);
  }

  @OnReceive(stage = BEFORE)
  public void receiveSlot(User user, HeldItemSlot packet) {
    // Vanilla sends slot changes before the jab or in a later tick.
    if (!jabbed) {
      return;
    }
    jabbed = false;
    Modules.tracker().packetLogging().logSystemMessage(user, () ->
      "Spear Swap protocol=" + user.protocolVersion() + " slot=" + packet.slot() + " after=STAB");
    Violation violation = Violation.builderFor(Macro.class)
      .withDefaultThreshold()
      .forUser(user)
      .withTranslatedMessage("violation.spearSwap")
      .withDetails("slot " + packet.slot() + " after STAB in the same tick")
      .withVL(3)
      .build();
    Modules.violationProcessor().processViolation(violation);
  }
}

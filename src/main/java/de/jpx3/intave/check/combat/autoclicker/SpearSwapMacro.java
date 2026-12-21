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

package de.jpx3.intave.check.combat.autoclicker;

import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.combat.Autoclicker;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.HeldItemSlot;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;

import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_21_11;

/**
 * Detects macros that swap to a spear, jab and swap back at once.
 * A vanilla client changes its slot before it attacks or between two ticks,
 * so a slot change never follows a jab before the tick ends.
 */
public final class SpearSwapMacro extends MetaCheckPart<Autoclicker, SpearSwapMacro.SpearSwapMeta> {
  private static final String THRESHOLD_KEY = "spear-swap.thresholds";
  private static final double VL_DEDUCTION_PER_SECOND = 16 / 60d;
  private final CheckViolationLevelDecrementer decrementer;

  public SpearSwapMacro(Autoclicker parentCheck) {
    super(parentCheck, SpearSwapMeta.class);
    decrementer = new CheckViolationLevelDecrementer(parentCheck, THRESHOLD_KEY, VL_DEDUCTION_PER_SECOND);
  }

  @OnReceive(stage = BEFORE)
  public void receiveDig(User user, BlockDigPacket packet) {
    if (user.protocolVersion() >= VER_1_21_11 && packet.action() == PlayerDigAction.STAB) {
      metaOf(user).jabbed = true;
    }
  }

  @OnReceive(stage = BEFORE)
  public void receiveTickEnd(User user, ClientTickEndPacket packet) {
    if (user.protocolVersion() < VER_1_21_11) {
      return;
    }
    metaOf(user).jabbed = false;
    decrementer.decrement(user, VL_DEDUCTION_PER_SECOND / 20);
  }

  @OnReceive(stage = BEFORE)
  public void receiveSlot(User user, HeldItemSlot packet) {
    SpearSwapMeta meta = metaOf(user);
    if (!meta.jabbed) {
      return;
    }
    meta.jabbed = false;
    Modules.tracker().packetLogging().logSystemMessage(user, () ->
      "Spear Swap protocol=" + user.protocolVersion() + " slot=" + packet.slot() + " after=STAB");
    Violation violation = Violation.builderFor(Autoclicker.class)
      .withCustomThreshold(THRESHOLD_KEY)
      .forUser(user)
      .withTranslatedMessage("violation.spearSwap")
      .withDetails("slot " + packet.slot() + " after STAB in the same tick")
      .withVL(3)
      .build();
    Modules.violationProcessor().processViolation(violation);
  }

  public static final class SpearSwapMeta extends CheckCustomMetadata {
    private boolean jabbed;
  }
}

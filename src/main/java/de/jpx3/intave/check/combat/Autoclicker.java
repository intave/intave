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

package de.jpx3.intave.check.combat;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.combat.autoclicker.*;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.ArmSwing;
import de.jpx3.intave.user.User;
import org.bukkit.entity.Player;

import static de.jpx3.intave.module.mitigate.AttackNerfStrategy.RECEIVE_MORE_KNOCKBACK;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_13;

public final class Autoclicker extends Check {
  private static final double MAX_VL_DEDUCTION_PER_MINUTE = 16;
  private final CheckViolationLevelDecrementer decrementer;

  public Autoclicker() {
    super("Autoclicker", "autoclicker");
    if (configuration().settings().boolBy("patterns.enabled", true)) {
      setupCheckParts();
    }
    if (configuration().settings().boolBy("speed-limit.enabled", true)) {
      int maxCps = configuration().settings().intInBoundsBy("speed-limit.max-cps", 8, 40, 20);
      appendCheckPart(new ClickSpeedLimiter(this, maxCps));
    }
    if (configuration().settings().boolBy("spear-swap.enabled", true)) {
      appendCheckPart(new SpearSwapMacro(this));
    }
    decrementer = new CheckViolationLevelDecrementer(this, MAX_VL_DEDUCTION_PER_MINUTE /* vl */ / /* per */ 60d /* minute*/);
  }

  private void setupCheckParts() {
    appendCheckParts(
      new Deviation(this),
      new Entropy(this),
      new Fluctuation(this),
      new Repetitive(this),
      new Kurtosis(this)
    );
    appendCheckParts(
      new EqualDelay(this),
      new Bursts(this)
    );
  }

  @OnReceive(priority = EARLY, stage = BEFORE)
  public void receiveSwing(User user, ArmSwing packet) {
    decrementer.decrement(user, (MAX_VL_DEDUCTION_PER_MINUTE / 32) / 60d);
  }

  public void makeDetection(Player player, String details, String specifics, double vl) {
    User user = userOf(player);
    // Disable auto-clicker checks for players on 1.13 or higher due to integrated auto-clicker causing false flags
    if (user.protocolVersion() >= VER_1_13) {
      return;
    }
    if (IntaveControl.CLICKPATTERNS_OUTPUT) {
      details += " " + specifics.trim();
    }
    Violation violation = Violation.builderFor(Autoclicker.class)
      .forPlayer(player).withTranslatedMessage("violation.clicks").withDetails(details)
      .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES).withVL(vl).withDefaultThreshold().build();
    double vlAfter = Modules.violationProcessor().processViolation(violation).violationLevelAfter();
    if (vlAfter > 50) {
      user.nerf(RECEIVE_MORE_KNOCKBACK, "75");
    }
  }
}


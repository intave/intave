package de.jpx3.intave.check.combat;

import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.combat.macro.SpearSwapMacro;
import de.jpx3.intave.check.combat.macro.VelocityDelay;
import de.jpx3.intave.check.combat.macro.VelocityJump;

public final class Macro extends Check {
  public Macro() {
    super("Macro", "macro");
    appendPlayerCheckPart(SpearSwapMacro.class);
    appendPlayerCheckPart(VelocityDelay.class);
    appendPlayerCheckPart(VelocityJump.class);
  }
}

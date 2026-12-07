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

package de.jpx3.intave.module.violation;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public enum ViolationVerboseMode {
  ALL {
    @Override
    public boolean doVerbose(ViolationContext context) {
      return true;
    }
  },
  MITIGATED {
    @Override
    public boolean doVerbose(ViolationContext context) {
      return context.violationLevelPassedPreventionActivation();
    }
  },
  SELECTED {
    @Override
    public boolean doVerbose(ViolationContext context) {
      String checkName = context.violation().check().name();
      return MITIGATED.doVerbose(context) && SELECTED_CHECKS.contains(checkName.toLowerCase(Locale.ROOT));
    }
  };

  private static final List<String> SELECTED_CHECKS = Arrays.asList("cloud", "killaura", "scaffold", "hitbox", "protocol");

  public abstract boolean doVerbose(ViolationContext context);
}

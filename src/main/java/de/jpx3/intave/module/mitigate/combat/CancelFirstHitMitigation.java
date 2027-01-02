/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.module.mitigate.combat;

import de.jpx3.intave.module.mitigate.MitigationRequirement;
import de.jpx3.intave.user.User;

import java.util.Collections;
import java.util.Set;

public final class CancelFirstHitMitigation extends CombatMitigation<FirstHitSettings> {
  public CancelFirstHitMitigation(User user) {
    super(user);
  }

  @Override
  public Set<MitigationRequirement> requirementSet() {
    return Collections.emptySet();
  }

  /** Hitbox owns the held attack, including its correction and replay on veto. */
  public boolean shouldRejectValidHit(double reach) {
    FirstHitSettings settings = selectedConfig();
    return settings != null && reach > settings.minimumReach && settings.shouldApply();
  }
}

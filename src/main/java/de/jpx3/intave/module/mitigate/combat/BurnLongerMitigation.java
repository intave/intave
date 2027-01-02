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

import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.user.User;
import org.bukkit.event.entity.EntityCombustEvent;

import java.lang.reflect.Method;

public final class BurnLongerMitigation extends CombatMitigation<BurnLongerSettings> {
  // Bukkit changed getDuration's return type from int to float.
  private static final Method GET_DURATION;

  static {
    try {
      GET_DURATION = EntityCombustEvent.class.getMethod("getDuration");
    } catch (NoSuchMethodException exception) {
      throw new ExceptionInInitializerError(exception);
    }
  }

  public BurnLongerMitigation(User user) {
    super(user);
  }

  @BukkitEventSubscription(ignoreCancelled = true)
  public void onCombust(EntityCombustEvent event) throws ReflectiveOperationException {
    BurnLongerSettings settings = selectedConfig();
    if (settings == null || event.isCancelled() || event.getEntity() != user.player() || !settings.shouldApply()) {
      return;
    }
    double original = ((Number) GET_DURATION.invoke(event)).doubleValue();
    int duration = settings.extendedDuration(original);
    if (duration > original) {
      correct(settings, CorrectionType.BURN_EXTENSION, "burn-longer", () -> event.setDuration(duration));
    }
  }
}

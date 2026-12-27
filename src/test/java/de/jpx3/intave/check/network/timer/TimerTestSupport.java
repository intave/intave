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

package de.jpx3.intave.check.network.timer;

import de.jpx3.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckStatistics;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.network.Timer;
import sun.reflect.ReflectionFactory;

import java.util.EnumMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

public final class TimerTestSupport {
  public final Timer timer;
  public final PlayerTime playerTime;
  public final MicroBlink microBlink;

  // Keep the production dispatch path without starting the periodic heartbeat on a real scheduler.
  public TimerTestSupport(LongSupplier nanoTime) throws ReflectiveOperationException {
    timer = (Timer) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(Timer.class, Object.class.getConstructor()).newInstance();
    set(Check.class, "checkName", "Timer");
    set(Check.class, "configurationKey", "timer");
    set(Check.class, "enabled", true);
    set(Check.class, "statistics", new CheckStatistics());
    set(Check.class, "perTrustFactorStatistics", new EnumMap<>(TrustFactor.class));
    set(Timer.class, "blinkLimit", -1);
    set(Timer.class, "decrementer", new CheckViolationLevelDecrementer(timer, 0.2));
    playerTime = new PlayerTime(timer, nanoTime);
    microBlink = new MicroBlink(timer, () -> TimeUnit.NANOSECONDS.toMillis(nanoTime.getAsLong()));
    set(Timer.class, "playerTime", playerTime);
    set(Timer.class, "microBlink", microBlink);
  }

  private void set(Class<?> owner, String name, Object value) throws ReflectiveOperationException {
    var field = owner.getDeclaredField(name);
    field.setAccessible(true);
    field.set(timer, value);
  }
}

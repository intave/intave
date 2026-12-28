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

package de.jpx3.intave.module.trustfactor;

import de.jpx3.intave.IntavePlugin;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import sun.reflect.ReflectionFactory;

import java.util.function.ToIntBiFunction;

public final class TrustFactorTestSupport {
  private static final ToIntBiFunction<String, TrustFactor> SETTINGS = TrustFactorService.loadSettings("trustfactor.yml");

  private TrustFactorTestSupport() {
  }

  public static IntavePlugin pluginWithBundledSettings(NativeFeedbackTestSupport modules) throws ReflectiveOperationException {
    modules.register(withBundledSettings());
    return (IntavePlugin) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(IntavePlugin.class, Object.class.getConstructor()).newInstance();
  }

  public static TrustFactorService withBundledSettings() {
    return new TrustFactorService(SETTINGS);
  }

  public static TrustFactorService withSettings(ToIntBiFunction<String, TrustFactor> settings) {
    return new TrustFactorService(settings);
  }
}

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

package de.jpx3.intave.trustfactor;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.resource.Resources;
import org.bukkit.configuration.file.YamlConfiguration;
import sun.reflect.ReflectionFactory;

import java.io.StringReader;

public final class TrustFactorTestSupport {
  private static final TrustFactorConfiguration SETTINGS = new YamlTrustFactorConfiguration(
    YamlConfiguration.loadConfiguration(new StringReader(Resources.resourceFromJar("trustfactor.yml").readAsString())));

  private TrustFactorTestSupport() {
  }

  public static IntavePlugin pluginWithBundledSettings() throws ReflectiveOperationException {
    var plugin = (IntavePlugin) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(IntavePlugin.class, Object.class.getConstructor()).newInstance();
    var service = new TrustFactorService(plugin);
    var configuration = TrustFactorService.class.getDeclaredField("trustFactorConfiguration");
    configuration.setAccessible(true);
    configuration.set(service, SETTINGS);
    var field = IntavePlugin.class.getDeclaredField("trustFactorService");
    field.setAccessible(true);
    field.set(plugin, service);
    return plugin;
  }
}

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

package de.jpx3.intave.check;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.combat.Macro;
import de.jpx3.intave.config.ConfigurationService;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.trustfactor.TrustFactorTestSupport;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

public abstract class MacroTestSupport {
  protected NativeFeedbackTestSupport modules;
  protected CheckService checks;
  protected Macro macro;
  private IntavePlugin previous;

  @BeforeEach
  protected void setUpMacro() throws ReflectiveOperationException {
    previous = IntavePlugin.singletonInstance();
    modules = new NativeFeedbackTestSupport();
    var plugin = TrustFactorTestSupport.pluginWithBundledSettings(modules);
    setField(null, "singletonInstance", plugin);
    var settings = new YamlConfiguration();
    settings.set("check.macro.enabled", true);
    settings.set("check.autoclicker.enabled", true);
    setField(plugin, "configService", new ConfigurationService() {
      @Override
      public YamlConfiguration configuration() {
        return settings;
      }
    });
    checks = new CheckService(plugin);
    setField(plugin, "checkService", checks);
    macro = new Macro();
    checks.checks().add(macro);
  }

  private static void setField(IntavePlugin plugin, String name, Object value) throws ReflectiveOperationException {
    var field = IntavePlugin.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(plugin, value);
  }

  @AfterEach
  protected void tearDownMacro() throws ReflectiveOperationException {
    setField(null, "singletonInstance", previous);
    modules.close();
  }
}

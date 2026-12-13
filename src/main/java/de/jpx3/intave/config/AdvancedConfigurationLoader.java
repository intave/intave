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

package de.jpx3.intave.config;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.resource.Resource;
import de.jpx3.intave.resource.Resources;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;

public final class AdvancedConfigurationLoader implements ConfigurationLoader {
  private final IntavePlugin plugin;
  private String invalidConfigurationFile;

  public AdvancedConfigurationLoader(IntavePlugin plugin) {
    this.plugin = plugin;
  }

  @Override
  public YamlConfiguration fetchConfiguration() {
    invalidConfigurationFile = null;
    Resource simpleConfig = Resources.resourceFromFile(new File(plugin.dataFolder(), "config.yml"));
    Resource simpleConfigInClasspath = Resources.resourceFromJarOrBuild("config.yml");
    if (!simpleConfig.available()) {
      try (InputStream read = simpleConfigInClasspath.read()) {
        simpleConfig.write(read);
      } catch (IOException exception) {
        throw new RuntimeException(exception);
      }
      simpleConfig = simpleConfigInClasspath;
    }
    Resource advancedConfig = Resources.resourceFromFile(new File(plugin.dataFolder(), "advanced.yml"));
    Resource advancedConfigInClasspath = Resources.resourceFromJarOrBuild("advanced.yml");
    if (!advancedConfig.available()) {
      try (InputStream read = advancedConfigInClasspath.read()) {
        advancedConfig.write(read);
      } catch (IOException exception) {
        throw new RuntimeException(exception);
      }
      Resource conversionData = Resources.resourceFromJarOrBuild("ctvs.mx");
      SimpleToAdvancedConfigConverter converter = new SimpleToAdvancedConfigConverter(
        simpleConfig, advancedConfig, conversionData
      );
      converter.convert();
    }
    if (!ConfigurationValidator.isValid(advancedConfig)) {
      invalidConfigurationFile = "advanced.yml";
    }
    return YamlConfiguration.loadConfiguration(new InputStreamReader(advancedConfig.read()));
  }

  @Override
  public String invalidConfigurationFile() {
    return invalidConfigurationFile;
  }
}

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

import de.jpx3.intave.resource.Resource;
import de.jpx3.intave.resource.Resources;
import org.yaml.snakeyaml.error.YAMLException;

import java.io.File;
import java.io.UncheckedIOException;

final class ConfigurationLoader {
  private final File directory;
  private String invalidConfigurationFile;

  ConfigurationLoader(File directory) {
    this.directory = directory;
  }

  ConfigSection fetchConfiguration() {
    invalidConfigurationFile = null;
    Resource legacy = file("settings.yml");
    if (legacy.available()) {
      return load("settings.yml", ConfigSelection.LEGACY);
    }

    Resource file = file("config.yml");
    if (!file.available()) {
      file.write(ConfigLayout.render(ConfigSchema.SIMPLE.defaults()));
    }
    try {
      String source = ConfigSection.readText(file);
      ConfigSection config = ConfigSection.parse(source);
      ConfigSelection selection = ConfigSelection.from(config);
      ConfigSection settings;
      switch (selection) {
        case SIMPLE:
          settings = SimpleToAdvancedConfigConverter.convert(upgrade(file, source, config, selection));
          break;
        case ADVANCED:
          Resource advanced = file("advanced.yml");
          if (!advanced.available()) {
            ConfigSection generated = SimpleToAdvancedConfigConverter.convert(config);
            advanced.write(ConfigLayout.render(generated));
          }
          settings = load("advanced.yml", selection);
          break;
        case LEGACY:
          return load("settings.yml", selection);
        case ONLINE:
          throw new UnsupportedOperationException("Cannot fetch online configuration");
        default:
          throw new IllegalStateException("Unhandled configuration type " + selection);
      }
      // These installation-specific overrides have always lived in config.yml.
      for (String path : new String[]{"server-mappings", "checks.timer.low-tolerance", "checks.timer.block-stutter-hits"}) {
        if (config.contains(path)) {
          settings.set(path, config.get(path));
        }
      }
      return settings;
    } catch (IllegalArgumentException | UncheckedIOException exception) {
      invalidConfigurationFile = "config.yml";
      return new ConfigSection();
    }
  }

  private ConfigSection load(String name, ConfigSelection selection) {
    try {
      Resource file = file(name);
      String source = ConfigSection.readText(file);
      return upgrade(file, source, ConfigSection.parse(source), selection);
    } catch (IllegalArgumentException | UncheckedIOException exception) {
      invalidConfigurationFile = name;
      return new ConfigSection();
    }
  }

  static ConfigSection upgrade(Resource file, String source, ConfigSection config, ConfigSelection selection) {
    try {
      String updated = CrystalOptimizerMigration.upgrade(source, config, selection);
      if (!source.equals(updated) && config.equals(ConfigSection.parse(updated))) {
        file.write(updated);
      }
    } catch (YAMLException | IllegalArgumentException ignored) {
      // If the source layout cannot be edited safely, keep the in-memory default.
    }
    return config;
  }

  private Resource file(String name) {
    return Resources.resourceFromFile(new File(directory, name));
  }

  String invalidConfigurationFile() {
    return invalidConfigurationFile;
  }
}

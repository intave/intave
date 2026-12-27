package de.jpx3.intave.config;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.connect.IntaveDomains;
import de.jpx3.intave.resource.Resource;
import de.jpx3.intave.resource.Resources;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static java.nio.charset.StandardCharsets.UTF_8;

public final class OldConfigurationLoader {
  // Existing .x files use the cipher name itself as the password.
  private static final String CACHE_PASSWORD = "AES/GCM/NoPadding";

  private final String configurationKey;
  private final Resource configurationStates;
  private final Resource configurationCache;
  private final Supplier<Resource> settings;
  private YamlConfiguration configuration;

  public OldConfigurationLoader(String configurationKey) {
    this(
      configurationKey,
      Resources.versionedState("configuration-states"),
      configurationCache(Resources.storageDirectory(), configurationKey),
      () -> settingsSource(configurationKey)
    );
  }

  OldConfigurationLoader(String configurationKey, Resource configurationStates, Resource configurationCache, Supplier<Resource> settings) {
    this.configurationKey = configurationKey;
    this.configurationStates = configurationStates;
    this.configurationCache = configurationCache;
    this.settings = settings;
  }

  static Resource configurationCache(File directory, String key) {
    UUID id = new UUID(((long) key.length() << 8) | (key.hashCode() >>> 1), ~key.hashCode());
    return Resources.persistentFile(new File(directory, id + "x"), CACHE_PASSWORD);
  }

  public int latestState() {
    if (!configurationStates.available()) {
      return 0;
    }
    return readStates().getOrDefault(configurationKey.toLowerCase(Locale.ROOT), -1);
  }

  private Map<String, Integer> readStates() {
    Map<String, Integer> states = new HashMap<>();
    for (String line : configurationStates.readLines()) {
      int separator = line.lastIndexOf(':');
      if (separator >= 0) {
        states.put(line.substring(0, separator), Integer.parseInt(line.substring(separator + 1)));
      }
    }
    return states;
  }

  public void saveState(int state) {
    Map<String, Integer> states = readStates();
    states.put(configurationKey.toLowerCase(Locale.ROOT), state);
    StringBuilder content = new StringBuilder();
    states.forEach((key, value) -> content.append(key).append(':').append(value).append("\r\n"));
    configurationStates.write(content.toString());
  }

  public void loadConfigurationUpdatedForcefully() {
    loadConfiguration(true);
  }

  public void loadConfiguration() {
    loadConfiguration(false);
  }

  private void loadConfiguration(boolean refresh) {
    if (!refresh) {
      YamlConfiguration cached = readConfiguration(configurationCache);
      if (cached != null) {
        configuration = cached;
        return;
      }
    }
    YamlConfiguration loaded = readConfiguration(settings.get());
    if (loaded != null) {
      int state = loaded.getInt("variant");
      if (state != latestState()) {
        saveState(state);
      }
      configurationCache.write(loaded.saveToString());
    } else if (refresh) {
      loaded = readConfiguration(configurationCache);
    }
    if (loaded == null) {
      throw new IllegalStateException("Unable to prepare configuration");
    }
    configuration = loaded;
  }

  @Nullable
  private static Resource settingsSource(String configurationKey) {
    if ("file".equalsIgnoreCase(configurationKey) || IntaveControl.USE_EXTERNAL_CONFIGURATION_FILE) {
      File file = new File(IntavePlugin.singletonInstance().dataFolder(), "settings.yml");
      Resource settings = Resources.resourceFromFile(file);
      if (!file.exists()) {
        Resource defaults = Resources.resourceFromJar("settings.yml");
        if (!defaults.available()) {
          return null;
        }
        settings.write(defaults);
      }
      return settings;
    }
    if (IntaveControl.USE_DEBUG_TRUSTFACTOR_RESOURCE) {
      return Resources.resourceFromJar("settings.yml");
    }
    try {
      URL url = new URL("https://" + IntaveDomains.primaryServiceDomain() + "/settings/download");
      return Resources.resourceFromWeb(url, Collections.singletonMap("ConfigKey", configurationKey));
    } catch (IOException exception) {
      return null;
    }
  }

  @Nullable
  private YamlConfiguration readConfiguration(@Nullable Resource source) {
    if (source == null || !source.available()) {
      return null;
    }
    try {
      byte[] content = source.readAll();
      if (content.length == 0) {
        return null;
      }
      YamlConfiguration yaml = new YamlConfiguration();
      yaml.loadFromString(new String(content, UTF_8));
      return yaml;
    } catch (IOException | InvalidConfigurationException exception) {
      return null;
    }
  }

  public void deleteCaches() {
    configurationCache.delete();
  }

  public boolean configurationCacheExists() {
    return configurationCache.available();
  }

  public Resource configurationCache() {
    return configurationCache;
  }

  public YamlConfiguration configuration() {
    return configuration;
  }
}

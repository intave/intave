package de.jpx3.intave.config;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.access.IntaveBootFailureException;
import de.jpx3.intave.annotate.HighOrderService;
import de.jpx3.intave.resource.Resource;
import de.jpx3.intave.resource.Resources;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;

import static java.nio.charset.StandardCharsets.UTF_8;

@HighOrderService
public final class OldConfigurationService {
  private final OldConfigurationLoader loader;
  private final String configurationKey;

  public OldConfigurationService(IntavePlugin plugin) {
    this.configurationKey = resolveConfigurationKey(plugin.dataFolder());
    this.loader = new OldConfigurationLoader(configurationKey);
  }

  private String resolveConfigurationKey(File dataFolder) {
    if (!dataFolder.exists()) {
      dataFolder.mkdirs();
    }
    File config = new File(dataFolder, "config.yml");
    File sources = new File(dataFolder, "sources.yml");
    if (config.exists() && sources.exists()) {
      throw new IntaveBootFailureException("Both config.yml and sources.yml exist. Please delete one of them.");
    }
    Resource selected = Resources.resourceFromFile(config.exists() ? config : sources);
    if (!config.exists() && !sources.exists()) {
      Resource defaults = Resources.resourceFromJar("sources.yml");
      if (!defaults.available()) {
        throw new IntaveBootFailureException("It seems like we are unable to create the default configuration file");
      }
      selected.write(defaults);
    }
    try (InputStreamReader reader = new InputStreamReader(selected.read(), UTF_8)) {
      YamlConfiguration configuration = new YamlConfiguration();
      configuration.load(reader);
      String configurationIdentifier = configuration.getString("config-identifier");
      if (configurationIdentifier == null) {
        throw new IntaveBootFailureException("It seems like you are using an old/invalid configuration");
      }
      return configurationIdentifier;
    } catch (InvalidConfigurationException | IOException exception) {
      throw new IntaveBootFailureException("It seems like your configuration is invalid", exception);
    }
  }

  public void setupConfiguration(String requiredState) {
    boolean useExternalConfigurationFile = (/*enterprise && */configurationKey.equalsIgnoreCase("file")) || IntaveControl.USE_EXTERNAL_CONFIGURATION_FILE;
    boolean configurationCacheOutdated = System.currentTimeMillis() - loader().configurationCache().lastModified() > 1000 * 60 * 60 * 2;

    if (useExternalConfigurationFile || configurationCacheOutdated) {
      loader.loadConfigurationUpdatedForcefully();
      return;
    }

    int latestKnownState = loader().latestState();
    if (requiredState.equals("") || /* no connection to our servers */
      requiredState.equalsIgnoreCase(String.valueOf(latestKnownState)) /* configuration is up to date */
    ) {
      loader.loadConfiguration();
    } else {
      loader.loadConfigurationUpdatedForcefully();
    }
  }

  public void deleteCache() {
    loader.deleteCaches();
  }

  public OldConfigurationLoader loader() {
    return loader;
  }

  public YamlConfiguration configuration() {
    return loader.configuration();
  }

  public String configurationKey() {
    return configurationKey;
  }
}

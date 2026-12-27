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

package de.jpx3.intave.cloud;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.cloud.protocol.CloudToken;
import de.jpx3.intave.share.Result;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

public final class CloudConfig {
  // Match Monolith's opt-in without changing ordinary login metadata or IP mitigations.
  static final boolean INCLUDE_BAN_IPS = Boolean.getBoolean("intave.bans.includeIps");

  private final CloudFeatures features = new CloudFeatures();
  private CloudToken connectionSettings;
  private String connectionError;
  private PrivacyMode privacyMode;

  boolean shareBanIps() {
    return INCLUDE_BAN_IPS && privacyMode.annotateINetAdds();
  }

  public boolean isEnabled() {
    return hasConnectionSettings();
  }

  @Nullable String connectionError() {
    return connectionError;
  }

  public CloudFeatures features() {
    return this.features;
  }

  public static CloudConfig from(YamlConfiguration configuration) {
    ConfigurationSection current = configuration.getConfigurationSection("check.cloud");
    ConfigurationSection legacy = configuration.getConfigurationSection("cloud");
    return from(current, legacy);
  }

  public static CloudConfig from(ConfigurationSection section) {
    return from(section, null);
  }

  private static CloudConfig from(
    ConfigurationSection section,
    ConfigurationSection legacySection
  ) {
    CloudConfig config = new CloudConfig();
    if (booleanValue(section, legacySection, false, "enabled")) {
      config.readToken(stringValue(section, legacySection, null, "token"));
    }
    config.features.cloudStorage = booleanValue(
      section, legacySection, true, "features.storage", "features.cloud-storage"
    );
    config.features.cloudTrustFactor = booleanValue(
      section, legacySection, true, "features.trustfactor", "features.cloud-trustfactor"
    );
    config.features.cloudSamples = booleanValue(
      section, legacySection, true, "features.samples", "features.cloud-heuristics"
    );
    config.privacyMode = PrivacyMode.fromString(
      stringValue(section, legacySection, "BEST_DETECTION", "privacy-mode")
    );
    return config;
  }

  private void readToken(@Nullable String token) {
    String trimmed = token == null ? "" : token.trim();
    if (trimmed.isEmpty() || "ct_EXAMPLE-TOKEN".equals(trimmed)) {
      connectionError = "Cloud is enabled but the token is missing. You can obtain a token from https://intave.ac";
      return;
    }
    Result<CloudToken, String> parsed = CloudToken.fromString(token);
    if (parsed.erroneous()) {
      connectionError = "Unable to read cloud token: " + parsed.error();
    } else {
      connectionSettings = parsed.result();
    }
  }

  private static boolean booleanValue(
    ConfigurationSection section,
    ConfigurationSection legacySection,
    boolean def,
    String... paths
  ) {
    for (String path : paths) {
      if (section != null && section.contains(path)) {
        return section.getBoolean(path);
      }
    }
    for (String path : paths) {
      if (legacySection != null && legacySection.contains(path)) {
        return legacySection.getBoolean(path);
      }
    }
    return def;
  }

  private static String stringValue(
    ConfigurationSection section,
    ConfigurationSection legacySection,
    String def,
    String... paths
  ) {
    for (String path : paths) {
      if (section != null && section.contains(path)) {
        return section.getString(path);
      }
    }
    for (String path : paths) {
      if (legacySection != null && legacySection.contains(path)) {
        return legacySection.getString(path);
      }
    }
    return def;
  }

  public @Nullable CloudToken connectionSettings() {
    return this.connectionSettings;
  }

  public boolean hasConnectionSettings() {
    return this.connectionSettings != null;
  }

  public PrivacyMode privacy() {
    return this.privacyMode;
  }

  public static class CloudFeatures {
    private boolean cloudStorage;
    private boolean cloudTrustFactor;
    private boolean cloudSamples;

    public boolean cloudStorageEnabled() {
      return this.cloudStorage;
    }

    public boolean cloudTrustfactorEnabled() {
      return this.cloudTrustFactor;
    }

    public boolean sampleTransmission() {
      return this.cloudSamples;
    }
  }
}

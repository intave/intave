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

import ac.intave.access.IntaveBootFailureException;
import ac.intave.access.IntaveInternalException;
import ac.intave.access.check.MitigationStrategy;
import com.google.common.collect.ImmutableMap;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.math.MathHelper;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class CheckConfiguration {
  private final Check check;
  private volatile CheckSettings settingsAccess;

  public CheckConfiguration(Check check) {
    this.check = check;
  }

  public Check check() {
    return check;
  }

  public CheckSettings settings() {
    return settingsAccess;
  }

  public ac.intave.access.check.CheckSettings snapshot() {
    Map<String, Object> values = new LinkedHashMap<>(settings().effectiveValues);
    values.put("enabled", check.enabled());
    values.put("mitigation", check.mitigationStrategy().name());
    return new ac.intave.access.check.CheckSettings(values);
  }

  public void setSettings(Map<String, Object> settings) {
    this.settingsAccess = new CheckSettings(settings, this);
  }

  public static class CheckSettings {
    private final Map<String, Object> access;
    private final String configurationKey;
    private final String checkName;
    private final Map<String, Map<Integer, List<String>>> thresholds = new ConcurrentHashMap<>();
    // Only expose resolved flags and numbers used by checks. Raw sections can contain credentials.
    private final Map<String, Object> effectiveValues = new ConcurrentHashMap<>();

    public CheckSettings(
      Map<String, Object> access,
      CheckConfiguration configurationCache
    ) {
      this(
        access,
        configurationCache.check().configurationKey(),
        configurationCache.check().name()
      );
    }

    CheckSettings(
      Map<String, Object> access,
      String configurationKey,
      String checkName
    ) {
      this.access = ImmutableMap.copyOf(access);
      this.configurationKey = configurationKey;
      this.checkName = checkName;
    }

    public Map<Integer, List<String>> defaultThresholds() {
      return thresholdsBy("thresholds");
    }

    public Map<Integer, List<String>> thresholdsBy(String key) {
      Map<Integer, List<String>> cached = thresholds.computeIfAbsent(key, this::readThresholds);
      return cached == null ? Collections.emptyMap() : cached;
    }

    private Map<Integer, List<String>> readThresholds(String key) {
      Object sectionValue = uncheckedResolveOrDefault(key, null);
      if (!(sectionValue instanceof ConfigurationSection)) {
        // Do not cache arbitrary paths supplied by API consumers.
        return null;
      }
      ConfigurationSection configurationSection = (ConfigurationSection) sectionValue;
      Map<Integer, List<String>> thresholdMap = new LinkedHashMap<>();
      Set<String> section = configurationSection.getKeys(false);
      if (section == null) {
        throw new IntaveInternalException("Unable to locate threshold section " + key + " in check " + checkName);
      }
      for (String configurationSectionKey : section) {
        List<String> output = new ArrayList<>();
        if (configurationSection.isList(configurationSectionKey)) {
          output.addAll(configurationSection.getStringList(configurationSectionKey));
        } else {
          output.add(configurationSection.getString(configurationSectionKey));
        }
        // Existing advanced.yml files may still use the old notification command.
        output.replaceAll(command -> IntavePlugin.command().resolve(command.replaceFirst(
          "(?i)^(intave|iac) internals sendnotify ", "$1 internals staffalert "
        )));
        thresholdMap.put(Integer.parseInt(configurationSectionKey), output);
      }
      return thresholdMap;
    }

    public boolean checkEnabled() {
      return boolBy("enabled");
    }

    public MitigationStrategy mitigationStrategy() {
      return MitigationStrategy.byName(stringBy("mitigation"));
    }

    public List<String> stringListBy(String key) {
      //noinspection unchecked
      return (List<String>) uncheckedResolveOrDefault(key, new ArrayList<String>());
    }

    public String stringBy(String key) {
      return stringBy(key, "");
    }

    public String stringBy(String key, String def) {
      return (String) uncheckedResolveOrDefault(key, def);
    }

    public boolean boolBy(String key) {
      return boolBy(key, false);
    }

    public boolean boolBy(String key, boolean def) {
      Object value = uncheckedResolveOrDefault(key, def);
      if (value instanceof Boolean) {
        return remember(key, (Boolean) value);
      }
      if (value instanceof String) {
        return remember(key, Boolean.parseBoolean((String) value));
      }
      if (value instanceof Number) {
        return remember(key, ((Number) value).intValue() != 0);
      }
      throw invalidSetting(key, "a boolean expression");
    }

    private <T> T remember(String key, T value) {
      effectiveValues.put(key, value);
      return value;
    }

    private IntaveBootFailureException invalidSetting(String key, String expected) {
      return new IntaveBootFailureException(new InvalidConfigurationException(
        "Expected " + key + " in check " + checkName + " to be " + expected));
    }

    public double doubleBy(String key) {
      return doubleBy(key, 0);
    }

    public double doubleInBoundsBy(String key, double min, double max) {
      return doubleInBoundsBy(key, min, max, 0);
    }

    public double doubleInBoundsBy(String key, double min, double max, double def) {
      return remember(key, MathHelper.minmax(min, readDouble(key, def), max));
    }

    public double doubleBy(String key, double def) {
      return remember(key, readDouble(key, def));
    }

    private double readDouble(String key, double def) {
      Object value = uncheckedResolveOrDefault(key, def);
      return value instanceof Double ? (Double) value : requireInteger(key, value);
    }

    public long longBy(String key) {
      return longBy(key, 0);
    }

    public long longInBoundsBy(String key, long min, long max) {
      return longInBoundsBy(key, min, max, 0);
    }

    public long longInBoundsBy(String key, long min, long max, long def) {
      return remember(key, MathHelper.minmax(min, readLong(key, def), max));
    }

    public long longBy(String key, long def) {
      return remember(key, readLong(key, def));
    }

    private long readLong(String key, long def) {
      Object value = uncheckedResolveOrDefault(key, def);
      return value instanceof Long ? (Long) value : requireInteger(key, value);
    }

    public int intBy(String key) {
      return intBy(key, 0);
    }

    public int intInBoundsBy(String key, int min, int max) {
      return intInBoundsBy(key, min, max, 0);
    }

    public int intInBoundsBy(String key, int min, int max, int def) {
      return remember(key, MathHelper.minmax(min, readInt(key, def), max));
    }

    public int intBy(String key, int def) {
      return remember(key, readInt(key, def));
    }

    private int readInt(String key, int def) {
      return requireInteger(key, uncheckedResolveOrDefault(key, def));
    }

    private int requireInteger(String key, Object value) {
      if (!(value instanceof Integer)) {
        throw invalidSetting(key, "a numeric expression");
      }
      return (Integer) value;
    }

    private Object uncheckedResolveOrDefault(String key, Object def) {
      if (access.containsKey(key)) {
        return access.get(key);
      }
      String legacyKey = legacyKeyFor(key);
      return legacyKey != null && access.containsKey(legacyKey)
        ? access.get(legacyKey)
        : def;
    }

    private String legacyKeyFor(String key) {
      if ("killaura".equals(configurationKey)) {
        return "classic." + key;
      }
      if ("scaffold".equals(configurationKey) && "thresholds".equals(key)) {
        return "cloud-thresholds.on-premise";
      }
      if ("autoclicker".equals(configurationKey) && "spear-swap.thresholds".equals(key)) {
        return "thresholds";
      }
      return null;
    }

    public boolean has(String key) {
      String legacyKey = legacyKeyFor(key);
      return access.containsKey(key) || legacyKey != null && access.containsKey(legacyKey);
    }
  }
}

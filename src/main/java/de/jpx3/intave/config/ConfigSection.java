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
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.events.Event;
import org.yaml.snakeyaml.events.ScalarEvent;
import space.arim.dazzleconf.Configuration;
import space.arim.dazzleconf.LoadResult;
import space.arim.dazzleconf.backend.Backend;
import space.arim.dazzleconf.backend.DataEntry;
import space.arim.dazzleconf.backend.DataList;
import space.arim.dazzleconf.backend.DataTree;
import space.arim.dazzleconf.backend.StringRoot;
import space.arim.dazzleconf.backend.yaml.YamlBackend;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;

/** A path in DazzleConf's data tree. Dynamic check names and violation levels are server-defined. */
public final class ConfigSection {
  private static final Pattern LEGACY_BOOLEAN = Pattern.compile("\\b(?:yes|Yes|YES|no|No|NO|on|On|ON|off|Off|OFF)\\b");
  private static final Pattern KEY_SEPARATOR = Pattern.compile("[ \\t]*:");
  private static final Pattern SUPPLEMENTARY_CHARACTER = Pattern.compile("[\\x{10000}-\\x{10FFFF}]");

  private final DataTree.Mut data;

  public ConfigSection() {
    this(new DataTree.Mut());
  }

  ConfigSection(DataTree.Mut data) {
    this.data = data;
  }

  public static String readText(Resource resource) {
    try {
      return UTF_8.newDecoder().decode(ByteBuffer.wrap(resource.readAll())).toString();
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  public static ConfigSection load(Resource resource) {
    return parse(readText(resource));
  }

  public static ConfigSection parse(String yaml) {
    if (yaml.trim().isEmpty()) {
      return new ConfigSection();
    }
    YamlBackend backend = new YamlBackend(new StringRoot(legacyBooleans(yaml, false)));
    Backend.Document document = require(backend.read(ConfigSchema.SIMPLE.schema.makeErrorSource()));
    return document == null ? new ConfigSection() : new ConfigSection(document.data().intoMut());
  }

  <T> T read(Configuration<T> schema) {
    return require(schema.readFrom(data));
  }

  private static <T> T require(LoadResult<T> result) {
    if (result.isFailure()) {
      throw new IllegalArgumentException(result.getErrorContexts().get(0).display().printString());
    }
    return result.getValue();
  }

  public String toYaml() {
    StringRoot output = new StringRoot("");
    new YamlBackend(output).write(Backend.Document.simple(data));
    return legacyBooleans(output.readString(), true);
  }

  // Bukkit used YAML 1.1. DazzleConf uses YAML 1.2, so it also emits strings like "off" without quotes.
  private static String legacyBooleans(String yaml, boolean writing) {
    if (!LEGACY_BOOLEAN.matcher(yaml).find()) {
      return yaml;
    }
    // Older servers' SnakeYAML rejects surrogate pairs. Two ASCII characters keep the scan
    // offsets aligned with the original Java string even when the parser counts code points.
    String scan = SUPPLEMENTARY_CHARACTER.matcher(yaml).replaceAll("__");
    StringBuilder result = new StringBuilder(yaml.length());
    int previousEnd = 0;
    try {
      for (Event event : new Yaml().parse(new StringReader(scan))) {
        if (!(event instanceof ScalarEvent)) {
          continue;
        }
        ScalarEvent scalar = (ScalarEvent) event;
        String word = scalar.getValue();
        if (!scalar.getImplicit().canOmitTagInPlainScalar() || !LEGACY_BOOLEAN.matcher(word).matches()) {
          continue;
        }
        // The start mark may include a YAML anchor.
        int end = scalar.getEndMark().getIndex();
        if (KEY_SEPARATOR.matcher(yaml).region(end, yaml.length()).lookingAt()) {
          continue;
        }
        result.append(yaml, previousEnd, end - word.length());
        if (writing) {
          result.append('\'').append(word).append('\'');
        } else {
          result.append(word.equalsIgnoreCase("yes") || word.equalsIgnoreCase("on"));
        }
        previousEnd = end;
      }
    } catch (YAMLException invalid) {
      throw new IllegalArgumentException(invalid);
    }
    return previousEnd == 0 ? yaml : result.append(yaml, previousEnd, yaml.length()).toString();
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof ConfigSection && values(false).equals(((ConfigSection) other).values(false));
  }

  @Override
  public int hashCode() {
    return values(false).hashCode();
  }

  // YAML level keys may be integers or quoted strings.
  private Object key(String name) {
    if (!name.isEmpty() && Character.isDigit(name.charAt(0)) && data.get(name) == null) {
      try {
        int number = Integer.parseInt(name);
        if (data.get(number) != null) {
          return number;
        }
      } catch (NumberFormatException ignored) {
        // A key starting with a digit can still be text.
      }
    }
    return name;
  }

  public Object get(String path) {
    int dot = path.indexOf('.');
    if (dot >= 0) {
      ConfigSection child = section(path.substring(0, dot));
      return child == null ? null : child.get(path.substring(dot + 1));
    }
    DataEntry entry = data.get(key(path));
    return entry == null ? null : unpack(entry.getValue());
  }

  private Object unpack(Object value) {
    if (value instanceof DataTree) {
      return new ConfigSection(((DataTree) value).intoMut());
    }
    if (value instanceof DataList) {
      List<Object> list = new ArrayList<>();
      ((DataList) value).forEach(item -> list.add(unpack(item.getValue())));
      return list;
    }
    return value;
  }

  private static Object pack(Object value) {
    if (value instanceof ConfigSection) {
      return ((ConfigSection) value).data;
    }
    if (value instanceof List<?>) {
      DataList.Mut list = new DataList.Mut();
      for (Object element : (List<?>) value) {
        list.add(new DataEntry(pack(element)));
      }
      return list;
    }
    return value;
  }

  public void set(String path, Object value) {
    int dot = path.indexOf('.');
    if (dot >= 0) {
      String name = path.substring(0, dot);
      ConfigSection child = section(name);
      if (child == null) {
        if (value == null) {
          return;
        }
        child = createSection(name);
      }
      child.set(path.substring(dot + 1), value);
      return;
    }
    Object key = key(path);
    if (value == null) {
      data.remove(key);
    } else {
      DataEntry old = data.get(key);
      data.put(key, old == null ? new DataEntry(pack(value)) : old.withValue(pack(value)));
    }
  }

  public ConfigSection section(String path) {
    Object value = get(path);
    return value instanceof ConfigSection ? (ConfigSection) value : null;
  }

  public ConfigSection createSection(String path) {
    ConfigSection child = new ConfigSection();
    set(path, child);
    return child;
  }

  public boolean contains(String path) {
    return get(path) != null;
  }

  public boolean isList(String path) {
    return get(path) instanceof List;
  }

  public Set<String> keys() {
    Set<String> keys = new LinkedHashSet<>();
    data.forEach((key, entry) -> keys.add(key.toString()));
    return keys;
  }

  public Map<String, Object> values(boolean deep) {
    Map<String, Object> values = new LinkedHashMap<>();
    data.forEach((key, entry) -> {
      Object value = unpack(entry.getValue());
      values.put(key.toString(), value);
      if (deep && value instanceof ConfigSection) {
        ((ConfigSection) value).values(true).forEach((name, item) -> values.put(key + "." + name, item));
      }
    });
    return values;
  }

  public String getString(String path) {
    return getString(path, null);
  }

  public String getString(String path, String fallback) {
    Object value = get(path);
    return value == null ? fallback : value.toString();
  }

  public int getInt(String path) {
    Object value = get(path);
    return value instanceof Number ? ((Number) value).intValue() : 0;
  }

  public boolean getBoolean(String path) {
    return getBoolean(path, false);
  }

  public boolean getBoolean(String path, boolean fallback) {
    Object value = get(path);
    return value instanceof Boolean ? (Boolean) value : fallback;
  }

  public List<String> getStringList(String path) {
    return list(path, String.class);
  }

  public List<Integer> getIntegerList(String path) {
    return list(path, Integer.class);
  }

  private <T> List<T> list(String path, Class<T> type) {
    Object value = get(path);
    if (!(value instanceof List)) {
      return Collections.emptyList();
    }
    List<T> result = new ArrayList<>();
    for (Object item : (List<?>) value) {
      if (!type.isInstance(item)) {
        throw new IllegalArgumentException("Expected " + type.getSimpleName() + " entries in " + path);
      }
      result.add(type.cast(item));
    }
    return result;
  }
}

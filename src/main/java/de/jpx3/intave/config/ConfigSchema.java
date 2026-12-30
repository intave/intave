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

import space.arim.dazzleconf.Configuration;
import space.arim.dazzleconf.backend.DataEntry;
import space.arim.dazzleconf.backend.DataTree;
import space.arim.dazzleconf.backend.KebabCaseKeyMapper;
import space.arim.dazzleconf.engine.liaison.SubSection;
import space.arim.dazzleconf.reflect.TypeToken;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Comparator;

public final class ConfigSchema<T> {
  private static final KebabCaseKeyMapper KEYS = new KebabCaseKeyMapper();
  public static final ConfigSchema<SimpleConfig> SIMPLE = new ConfigSchema<>(SimpleConfig.class);
  public static final ConfigSchema<AdvancedConfig> ADVANCED = new ConfigSchema<>(AdvancedConfig.class);

  private final Class<T> type;
  final Configuration<T> schema;

  private ConfigSchema(Class<T> type) {
    this.type = type;
    schema = Configuration.defaultBuilder(type)
      .keyMapper(KEYS)
      .addSimpleSerializer(new TypeToken<Thresholds>() {}, Thresholds.CODEC)
      .build();
  }

  public T read(ConfigSection source) {
    return source.read(schema);
  }

  public ConfigSection defaults() {
    DataTree.Mut tree = new DataTree.Mut();
    schema.writeTo(schema.loadDefaults(), tree);
    return new ConfigSection(ordered(type, tree));
  }

  private static DataTree.Mut ordered(Class<?> type, DataTree tree) {
    DataTree.Mut result = new DataTree.Mut();
    Method[] methods = Arrays.stream(type.getDeclaredMethods())
      .filter(method -> method.isAnnotationPresent(ConfigOrder.class))
      .sorted(Comparator.comparingInt(method -> method.getAnnotation(ConfigOrder.class).value()))
      .toArray(Method[]::new);
    if (methods.length != tree.size()) {
      throw new IllegalStateException("Missing config order on " + type.getName());
    }
    for (Method method : methods) {
      String key = KEYS.labelToKey(method.getName()).toString();
      DataEntry entry = tree.get(key);
      if (method.getAnnotatedReturnType().isAnnotationPresent(SubSection.class)) {
        entry = entry.withValue(ordered(method.getReturnType(), (DataTree) entry.getValue()));
      }
      result.put(key, entry);
    }
    return result;
  }
}

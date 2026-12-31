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

package de.jpx3.intave.block.variant;

import net.bytebuddy.ByteBuddy;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.dynamic.ClassFileLocator;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.bytebuddy.pool.TypePool;
import org.junit.jupiter.api.Test;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static net.bytebuddy.matcher.ElementMatchers.named;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class LegacyFireVariantTest {
  @Test
  void indexingAndConvertingFireReuseTheServersStateTable() throws Exception {
    URL classes = BlockVariantRegister.class.getProtectionDomain().getCodeSource().getLocation();
    URL spigot = Path.of("libs/spigot-1.8.8.jar").toUri().toURL();
    try (var loader = new URLClassLoader(new URL[]{classes, spigot}, ClassLoader.getPlatformClassLoader())) {
      String nms = "net.minecraft.server.v1_8_R3.";
      // Allow the native constructor to build its table once, then fail on any further rebuild.
      var fire = TypePool.Default.of(loader).describe(nms + "BlockFire").resolve();
      new ByteBuddy().redefine(fire, ClassFileLocator.ForClassLoader.of(loader))
        .visit(Advice.to(RejectRebuild.class).on(named("getStateList")))
        .make().load(loader, ClassLoadingStrategy.Default.INJECTION);
      loader.loadClass(nms + "Block").getMethod("S").invoke(null);

      Class<?> material = loader.loadClass("org.bukkit.Material");
      Object indexer = instance(loader, "index.LegacyIndexer");
      var index = indexer.getClass().getDeclaredMethod("index", material);
      index.setAccessible(true);
      var states = (Map<?, ?>) index.invoke(indexer, material.getField("FIRE").get(null));
      assertEquals(3072, states.size());
      Map<Integer, Object> byAge = new HashMap<>();
      states.forEach((state, age) -> byAge.put((Integer) age, state));
      assertEquals(16, byAge.size());

      Object bridge = instance(loader, "convert.v8ConversionBridge");
      var convert = bridge.getClass().getDeclaredMethod("settingsOf", Object.class);
      convert.setAccessible(true);
      var name = loader.loadClass(Setting.class.getName()).getMethod("name");
      for (int age = 0; age < 16; age++) {
        var properties = (Map<?, ?>) convert.invoke(bridge, byAge.get(age));
        Map<String, Object> values = new HashMap<>();
        for (var entry : properties.entrySet()) {
          values.put((String) name.invoke(entry.getKey()), entry.getValue());
        }
        assertEquals(8, values.size());
        assertEquals(age, values.get("age"));
      }
    }
  }

  private static Object instance(ClassLoader loader, String name) throws ReflectiveOperationException {
    var constructor = loader.loadClass("de.jpx3.intave.block.variant." + name).getDeclaredConstructor();
    constructor.setAccessible(true);
    return constructor.newInstance();
  }

  static class RejectRebuild {
    @Advice.OnMethodEnter
    static void check(@Advice.FieldValue("blockStateList") Object existing) {
      if (existing != null) {
        throw new AssertionError("Rebuilding the fire state table");
      }
    }
  }
}

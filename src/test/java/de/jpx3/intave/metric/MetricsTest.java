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

package de.jpx3.intave.metric;

import com.google.gson.JsonObject;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.ServicesManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MetricsTest {
  @Test
  void missingOptionalTypeInOneServiceDoesNotPreventCollectingTheNext(@TempDir Path directory) throws Exception {
    // Install only the service class. Its optional integration is absent in this plugin loader.
    String resource = OptionalService.class.getName().replace('.', '/') + ".class";
    Path target = directory.resolve(resource);
    Files.createDirectories(target.getParent());
    try (var stream = getClass().getClassLoader().getResourceAsStream(resource)) {
      Files.copy(stream, target);
    }
    try (var loader = new URLClassLoader(new URL[]{directory.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
      Class<?> service = loader.loadClass(OptionalService.class.getName());
      assertEquals(1, service.getField("B_STATS_VERSION").getInt(null));
      var missing = assertThrows(NoClassDefFoundError.class, () -> service.getMethod("getPluginData"));
      assertInstanceOf(ClassNotFoundException.class, missing.getCause());
      Plugin owner = (Plugin) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{Plugin.class},
        (proxy, method, args) -> { throw new AssertionError(method); });
      var broken = registration(service, owner);
      var healthy = registration(HealthyService.class, owner);
      var services = (ServicesManager) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class[]{ServicesManager.class}, (proxy, method, args) -> switch (method.getName()) {
          case "getKnownServices" -> List.of(service, HealthyService.class);
          case "getRegistrations" -> List.of(args[0] == service ? broken : healthy);
          default -> throw new AssertionError(method);
        });

      var collected = Metrics.collectPluginData(services, owner);
      assertEquals(1, collected.size());
      assertTrue(collected.get(0).getAsJsonObject().get("healthy").getAsBoolean());
    }
  }

  private static <T> RegisteredServiceProvider<T> registration(Class<T> type, Plugin owner) throws Exception {
    return new RegisteredServiceProvider<>(type, type.getConstructor().newInstance(), ServicePriority.Normal, owner);
  }

  public static class OptionalService {
    public static final int B_STATS_VERSION = 1;
    public Object getPluginData() { return new Object(); }
    public void integrate(HealthyService integration) {}
  }

  public static class HealthyService {
    public static final int B_STATS_VERSION = 1;
    public JsonObject getPluginData() {
      var result = new JsonObject();
      result.addProperty("healthy", true);
      return result;
    }
  }
}

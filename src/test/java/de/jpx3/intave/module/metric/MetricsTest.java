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

package de.jpx3.intave.module.metric;

import com.google.gson.JsonObject;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.resource.Resources;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.ServicesManager;
import org.bukkit.plugin.SimpleServicesManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;

import static org.junit.jupiter.api.Assertions.*;

class MetricsTest {
  @Test
  void moduleStopsReportingAndHonorsOptOutOnRestart(@TempDir Path directory) throws Exception {
    var services = new SimpleServicesManager();
    var events = Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{PluginManager.class},
      (proxy, method, args) -> {
        assertEquals("callEvent", method.getName());
        return null;
      });
    var server = Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{Server.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getUpdateFolderFile" -> directory.resolve("update").toFile();
        case "getServicesManager" -> services;
        case "getPluginManager" -> events;
        default -> throw new AssertionError(method);
      });
    var plugin = (IntavePlugin) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(IntavePlugin.class, Object.class.getConstructor()).newInstance();
    field(JavaPlugin.class, "server").set(plugin, server);
    field(JavaPlugin.class, "description").set(plugin, new PluginDescriptionFile("Intave", "test", IntavePlugin.class.getName()));
    var module = new Metrics();
    module.setPlugin(plugin);
    var bukkit = field(Bukkit.class, "server");
    var previous = bukkit.get(null);
    bukkit.set(null, server);
    try {
      module.enable();
      assertSame(module, services.load(Metrics.class));
      assertEquals(6019, module.getPluginData().get("id").getAsInt());
      var schedulerField = field(Metrics.class, "scheduler");
      var scheduler = (ScheduledExecutorService) schedulerField.get(module);
      assertFalse(scheduler.isShutdown());

      module.disable();
      assertTrue(scheduler.isShutdown());
      assertFalse(module.isEnabled());
      assertNull(services.load(Metrics.class));

      module.enable();
      assertSame(module, services.load(Metrics.class));
      var restarted = (ScheduledExecutorService) schedulerField.get(module);
      assertFalse(restarted.isShutdown());
      module.disable();
      assertTrue(restarted.isShutdown());

      var existing = new HealthyService();
      services.register(HealthyService.class, existing, plugin, ServicePriority.Normal);
      module.enable();
      assertSame(module, services.load(Metrics.class));
      assertNull(schedulerField.get(module));
      module.disable();
      assertSame(existing, services.load(HealthyService.class));
      assertNull(services.load(Metrics.class));
      services.unregister(HealthyService.class, existing);

      var config = Resources.resourceFromFile(directory.resolve("bStats/config.yml").toFile());
      for (String disabled : List.of("false", "no", "No", "NO", "off", "Off", "OFF")) {
        config.write("enabled: " + disabled + "\nserverUuid: test\n");
        module.enable();
        assertFalse(module.isEnabled(), disabled);
        assertNull(schedulerField.get(module));
        assertNull(services.load(Metrics.class));
      }
    } finally {
      try {
        module.disable();
      } finally {
        bukkit.set(null, previous);
      }
    }
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    var field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }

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

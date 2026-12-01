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

package de.jpx3.intave.test;

import com.google.common.base.Charsets;
import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.annotate.HighOrderService;
import de.jpx3.intave.block.access.BlockAccessTests;
import de.jpx3.intave.block.fluid.FluidTests;
import de.jpx3.intave.block.interact.DoorInteractionTests;
import de.jpx3.intave.block.interact.FenceGateInteractionTests;
import de.jpx3.intave.block.interact.TrapdoorInteractionTests;
import de.jpx3.intave.block.shape.resolve.BlockShapeDrillTests;
import de.jpx3.intave.block.shape.resolve.BlockShapePipelineTests;
import de.jpx3.intave.block.state.BlockStateMaterialTests;
import de.jpx3.intave.block.variant.BlockVariantTests;
import de.jpx3.intave.check.EventProcessor;
import de.jpx3.intave.cleanup.ShutdownTasks;
import de.jpx3.intave.entity.size.EntitySizeTests;
import de.jpx3.intave.executor.BackgroundExecutors;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.klass.locate.ReferenceExistenceTests;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.reflect.access.ReflectiveHandleAccess;
import de.jpx3.intave.resource.Resource;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.security.HWIDVerification;
import de.jpx3.intave.security.HashAccess;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URISyntaxException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Collectors;

import static de.jpx3.intave.IntaveControl.USE_DEBUG_LOCATE_RESOURCE;

@HighOrderService
public final class IntegrationTestService implements EventProcessor {
  private static final boolean IS_INTEGRATION_TEST_RUN = "shutdown".equalsIgnoreCase(System.getProperty("intave.test.success"));
  private static final int TEST_CHUNK_TIMEOUT_TICKS = 200;
  private static final Resource environmentHashResource = Resources.fileCache("environmentHashes");
  private static final Map<String, Long> supportedEnvironments =
    environmentHashResource.collectLines(
      Collectors.mapping(
        line -> {
          String[] split = line.split(":");
          return new AbstractMap.SimpleEntry<>(split[0], Long.parseLong(split[1]));
        },
        Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, Long::max, HashMap::new)
      ),
      8192
    );
  private static final String environmentHash = environmentHash();
  private boolean testsStarted;
  private volatile boolean testsWereRun = false;
  private Chunk testChunkTicket;

  private static String environmentHash() {
    StringBuilder bigString = new StringBuilder(Bukkit.getServer().getName());
    try {
      for (Plugin plugin : Bukkit.getPluginManager().getPlugins()) {
        bigString.append(plugin.getName());
        PluginDescriptionFile description = plugin.getDescription();
        bigString.append(description.getMain());
        bigString.append(description.getVersion());
        YamlConfiguration config = loadConfiguration(plugin);
        if (config != null) {
          bigString.append(config.saveToString());
        }
      }
    } catch (Throwable werfbares) {
      bigString.append("no-plugins");
    }
    String jarHash;
    try {
      File currentJavaJarFile = new File(IntavePlugin.class.getProtectionDomain().getCodeSource().getLocation().toURI());
      jarHash = HashAccess.hashOf(currentJavaJarFile);
    } catch (URISyntaxException e) {
      jarHash = "no-hash";
    }
    bigString.append(jarHash);
    bigString.append(System.getProperty("java.version"));
    bigString.append(System.getProperty("java.vendor"));
    bigString.append(System.getProperty("java.home"));
    bigString.append(System.getProperty("os.name"));
    bigString.append(System.getProperty("os.version"));
    bigString.append(Bukkit.getVersion());
    bigString.append(Bukkit.getBukkitVersion());
    bigString.append(HWIDVerification.publicHardwareIdentifier());
    // hash with SHA-256
    MessageDigest digest;
    try {
      digest = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException exception) {
      throw new RuntimeException(exception);
    }
    byte[] hash = digest.digest(bigString.toString().getBytes());
    StringBuilder hashString = new StringBuilder();
    for (byte bite : hash) {
      hashString.append(String.format("%02x", bite));
    }
    return hashString.toString();
  }

  @Nullable
  private static YamlConfiguration loadConfiguration(Plugin plugin) {
    YamlConfiguration config = new YamlConfiguration();
    InputStream resource = plugin.getResource("config.yml");
    if (resource == null) {
      return null;
    }
    try {
      InputStreamReader reader = new InputStreamReader(resource, Charsets.UTF_8);
      config.load(reader);
      return config;
    } catch (Throwable whoAsked) {
      return null;
    }
  }

  public void setup() {
    if (IS_INTEGRATION_TEST_RUN) {
      ShutdownTasks.add(() -> {
        if (!testsWereRun) {
          System.err.println("Tests were not run, but this is a test run.");
          System.exit(1);
        }
      });
    }

    scheduleTestsForFifthTick();
  }

  public void scheduleTestsForFifthTick() {
    if (!environmentKnown() || IS_INTEGRATION_TEST_RUN) {
      Modules.linker().bukkitEvents().registerEventsIn(this);
      List<org.bukkit.World> worlds = Bukkit.getWorlds();
      if (worlds.isEmpty()) {
        Synchronizer.synchronizeDelayed(this::performTests, 5);
      } else {
        Synchronizer.synchronizeDelayed(worlds.get(0), 0, 0, this::performTests, 5);
      }
    }
  }

  private final Queue<Runnable> loadQueue = new ConcurrentLinkedQueue<>();

  @BukkitEventSubscription
  // on world load event
  public void on(WorldLoadEvent event) {
    Runnable runnable;
    while ((runnable = loadQueue.poll()) != null) {
      Synchronizer.synchronize(event.getWorld(), 0, 0, runnable);
    }
  }

  public void performTests() {
    if (testsStarted) {
      return;
    }
    List<World> worlds = Bukkit.getWorlds();
    if (worlds.isEmpty()) {
      IntaveLogger.logger().info("No worlds loaded, delaying integration tests");
      loadQueue.add(this::performTests);
      return;
    }

    testsStarted = true;
    runTestsWhenChunkReady(worlds.get(0), 0);
  }

  private void runTestsWhenChunkReady(World world, int ticksWaited) {
    try {
      if (MinecraftVersions.VER1_17_0.atOrAbove()) {
        Chunk chunk = world.getChunkAt(0, 0);
        // Loading the terrain alone doesn't make a freshly spawned entity visible to ID lookups.
        if (ticksWaited == 0 && (boolean) Chunk.class.getMethod("addPluginChunkTicket", Plugin.class)
          .invoke(chunk, IntavePlugin.singletonInstance())) {
          testChunkTicket = chunk;
        }
        if (!testChunkEntitiesLoaded(chunk)) {
          if (ticksWaited >= TEST_CHUNK_TIMEOUT_TICKS) {
            throw new IllegalStateException("Entities did not load in integration test chunk (0, 0)");
          }
          Synchronizer.synchronizeDelayed(world, 0, 0, () -> runTestsWhenChunkReady(world, ticksWaited + 1), 1);
          return;
        }
      }

      if (IntaveControl.DEBUG_OUTPUT_FOR_TESTS) {
        IntaveLogger.logger().info("Start integration testing..");
      }
      long start = System.currentTimeMillis();
      List<Runnable> tests = new ArrayList<>();
      addTests(tests, BlockAccessTests.class);
      addTests(tests, BlockVariantTests.class);
      addTests(tests, BlockStateMaterialTests.class);
      addTests(tests, DoorInteractionTests.class);
      addTests(tests, TrapdoorInteractionTests.class);
      addTests(tests, FenceGateInteractionTests.class);
      addTests(tests, BlockShapeDrillTests.class);
      addTests(tests, BlockShapePipelineTests.class);
      addTests(tests, EntitySizeTests.class);
      addTests(tests, NativePacketTests.class);
      addTests(tests, FluidTests.class);
      addTests(tests, ReferenceExistenceTests.class);

      new IntegrationTestRunner(tests,
        next -> Synchronizer.synchronizeDelayed(world, 0, 0, next, 1),
        () -> testsSucceeded(start), this::testsFailed).run();
    } catch (Throwable throwable) {
      testsFailed(throwable);
    }
  }

  private boolean testChunkEntitiesLoaded(Chunk chunk) throws ReflectiveOperationException {
    if (MinecraftVersions.VER1_18_0.atOrAbove()) {
      return (boolean) Chunk.class.getMethod("isEntitiesLoaded").invoke(chunk);
    }
    // On Spigot 1.17 the same entity-load query is only available on WorldServer.
    Object level = ReflectiveHandleAccess.handleOf(chunk.getWorld());
    long chunkKey = (chunk.getX() & 0xffffffffL) | ((long) chunk.getZ() << 32);
    return (boolean) level.getClass().getMethod("b", long.class).invoke(level, chunkKey);
  }

  private void releaseTestChunk() {
    if (testChunkTicket != null) {
      Chunk chunk = testChunkTicket;
      testChunkTicket = null;
      try {
        Chunk.class.getMethod("removePluginChunkTicket", Plugin.class).invoke(chunk, IntavePlugin.singletonInstance());
      } catch (ReflectiveOperationException exception) {
        throw new IllegalStateException("Could not release the integration test chunk", exception);
      }
    }
  }

  private void testsFailed(Throwable throwable) {
    testsWereRun = true;
    while (throwable.getCause() != null) {
      throwable = throwable.getCause();
    }
    try {
      releaseTestChunk();
    } catch (RuntimeException releaseFailure) {
      throwable.addSuppressed(releaseFailure);
    }
    String exceptionName = throwable.getClass().getSimpleName();
    IntaveLogger.logger().error("Reported " + resolveArticleOf(exceptionName) + " " + exceptionName + ": " + throwable.getMessage());
    IntaveLogger.logger().error("You are hereby advised to report this fault to us before using this version of Intave.");
    IntaveLogger.logger().error("If possible, include the following stacktrace in your report:");
    throwable.printStackTrace();
    if (IS_INTEGRATION_TEST_RUN) {
      IntaveLogger.logger().error("Shutting down server due to test failure");
      BackgroundExecutors.execute(() -> System.exit(1));
    }
  }

  private void testsSucceeded(long start) {
    releaseTestChunk();
    testsWereRun = true;
    dontCheckThisEnvironmentAgain();
    if (IntaveControl.DEBUG_OUTPUT_FOR_TESTS) {
      IntaveLogger.logger().info("No problems found after " + MathHelper.formatDouble((System.currentTimeMillis() - start) / 1000d, 1) + "s.");
    } else {
      IntaveLogger.logger().info("All integration tests completed successfully.");
    }
    if (IS_INTEGRATION_TEST_RUN) {
      IntaveLogger.logger().info("Shutting down server due to test success");
      Synchronizer.synchronizeDelayed(Bukkit::shutdown, 10);
    }
  }

  private static final char[] vocals = "AEIOU".toCharArray();

  private String resolveArticleOf(String exceptionName) {
    if (exceptionName.isEmpty()) {
      return "";
    }
    char c = exceptionName.toUpperCase(Locale.ROOT).toCharArray()[0];
    boolean isVocal = false;
    for (char vocal : vocals) {
      if (vocal == c) {
        isVocal = true;
        break;
      }
    }
    return isVocal ? "an" : "a";
  }

  public boolean environmentKnown() {
//    System.out.println("Environment hash: " + environmentHash);
//    System.out.println("Supported environments: " + supportedEnvironments);
    return supportedEnvironments.containsKey(environmentHash) && !IS_INTEGRATION_TEST_RUN && !USE_DEBUG_LOCATE_RESOURCE;
  }

  private static final long MILLIS_IN_A_MONTH = 1000L * 60L * 60L * 24L * 30L;

  public void dontCheckThisEnvironmentAgain() {
    if (IS_INTEGRATION_TEST_RUN) {
      return;
    }
    long currentTimeMillis = System.currentTimeMillis();
    supportedEnvironments.put(environmentHash, currentTimeMillis);
    // delete system older than 1 month
    supportedEnvironments.entrySet().removeIf(entry -> currentTimeMillis - entry.getValue() > MILLIS_IN_A_MONTH);
    environmentHashResource.write(supportedEnvironments.entrySet().stream().map(entry -> entry.getKey() + ":" + entry.getValue()));
  }

  private static int testsInInstance = 0;

  private void addTests(List<Runnable> tests, Class<? extends IntegrationTests> testsClass) {
    testsInInstance++;
    tests.addAll(new IntegrationTester(testsClass).createTests());
  }

  private static final Set<String> cleared = new HashSet<>();

  public static void testClearedByGC(String name) {
    if (cleared.contains(name)) {
      return;
    }
    cleared.add(name);
    testsInInstance--;
    if (testsInInstance == 0 && IntaveControl.DEBUG_OUTPUT_FOR_TESTS) {
      IntaveLogger.logger().info("[debug] All tests cleared by GC, no memory leaks detected");
      cleared.clear();
    }
  }
}

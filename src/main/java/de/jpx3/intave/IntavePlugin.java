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

package de.jpx3.intave;

import ac.intave.access.IntaveAccessor;
import ac.intave.access.IntaveInternalException;
import ac.intave.access.InvalidDependencyException;
import de.jpx3.intave.accessbackend.IntaveAccessService;
import de.jpx3.intave.adapter.ViaVersionAdapter;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.CheckService;
import de.jpx3.intave.cloud.Cloud;
import de.jpx3.intave.command.CommandForwarder;
import de.jpx3.intave.command.IntaveCommand;
import de.jpx3.intave.config.ConfigSection;
import de.jpx3.intave.config.ConfigurationService;
import de.jpx3.intave.connect.IntaveDomains;
import de.jpx3.intave.diagnostic.ConsoleOutput;
import de.jpx3.intave.diagnostic.StartupTimings;
import de.jpx3.intave.entity.type.EntityTypeDataAccessor;
import de.jpx3.intave.executor.BackgroundExecutors;
import de.jpx3.intave.executor.IntaveThreadFactory;
import de.jpx3.intave.executor.ShutdownTasks;
import de.jpx3.intave.executor.StartupTasks;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.gc.GarbageCollector;
import de.jpx3.intave.klass.locate.Locate;
import de.jpx3.intave.library.Libraries;
import de.jpx3.intave.math.SinusCache;
import de.jpx3.intave.metric.ServerHealth;
import de.jpx3.intave.module.BootSegment;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscriptionLinker;
import de.jpx3.intave.module.trustfactor.TrustFactorService;
import de.jpx3.intave.packet.injection.InjectionService;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.player.FaultKicks;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.reflect.access.ReflectiveAccess;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.security.Base64RuntimeCheck;
import de.jpx3.intave.security.HashAccess;
import de.jpx3.intave.share.FriendlyByteBuf;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.i18n.DurationTranslator;
import de.jpx3.intave.user.storage.LongTermViolationStorage;
import de.jpx3.intave.version.IntaveVersion;
import de.jpx3.intave.version.IntaveVersionList;
import de.jpx3.intave.version.JavaVersion;
import de.jpx3.intave.version.ProtocolVersionConverter;
import de.jpx3.intave.world.permission.WorldPermission;
import org.bukkit.ChatColor;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static de.jpx3.intave.user.meta.ProtocolMetadata.VERSION_DETAILS;

public final class IntavePlugin extends JavaPlugin {
  private static final long CLASS_INIT_START = System.nanoTime();
  private static final String JAR_HASH = computeJarHash();
  private static IntavePlugin singletonInstance;
  private static String version = "UNKNOWN";
  private static String prefix = ChatColor.translateAlternateColorCodes('&', "&8[&c&lIntave&8]&7 ");
  private static String defaultColor = ChatColor.getLastColors(prefix);
  private static IntaveCommand command = IntaveCommand.DEFAULT;
  private static boolean successfullyBooted = false;
  private static final long CLASS_INIT_NANOS = System.nanoTime() - CLASS_INIT_START;

  private IntaveLogger logger;
  private Cloud cloud;

  private ConfigurationService configService;
  private CheckService checkService;
  private IntaveVersionList versions;
  private IntaveAccessService accessService;
  private InjectionService clientPacketInjection;
  private final FutureTask<StartupTimings> packetSetup = new FutureTask<>(() -> {
    StartupTimings timings = new StartupTimings();
    PacketTypeRegistries.setup();
    timings.record("packet IDs");
    // Both directions and their codecs are initialized together on first access.
    WirePackets.registeredClientPackets();
    timings.record("wire packets and codecs");
    return timings;
  });
  // only the first shutdown pass runs, repeats are ignored quietly
  private final AtomicBoolean shutdownStarted = new AtomicBoolean(false);

  public IntavePlugin() {
    // stage 2
    // re-arm shutdown handling in case a previous lifecycle ran in this classloader
    ShutdownTasks.reset();
    stage2();
  }

  public void stage2() {
    StartupTimings timings = new StartupTimings();
    singletonInstance = this;
    version = getDescription().getVersion();
    createDataFolder();

    this.logger = new IntaveLogger(this);
    Base64RuntimeCheck.check(logger);
    Modules.prepareModules();
    Modules.proceedBoot(BootSegment.STAGE_2);
    redirectPluginLogger();
    checkClassLoaderAvailability();
    timings.record("bootstrap");

    Libraries.setupLibraries(message -> logger.info(message));
    logger.checkColorAvailability();
    timings.record("libraries");

    configService = new ConfigurationService();
    configService.init();

    // preload
    prefix = configService.configuration().getString("layout.prefix", prefix);
    prefix = ChatColor.translateAlternateColorCodes('&', prefix);
    timings.record("configuration");
    timings.report(logger, "construction");
    StartupTimings.report(logger, "class initialization", CLASS_INIT_NANOS);
  }

  @Override
  public void onLoad() {
    StartupTimings timings = new StartupTimings();
    // stage 3
    Modules.proceedBoot(BootSegment.STAGE_3);
    IntaveThreadFactory.ofPriority(Thread.NORM_PRIORITY).newThread(packetSetup).start();
    timings.report(logger, "onLoad");
  }

  @Override
  public void onEnable() {
    StartupTimings timings = new StartupTimings();
    // re-arm for this enable, a reused instance may carry a finished shutdown
    shutdownStarted.set(false);
    logger.info("Please stand by..");

    // stage 4
    Modules.proceedBoot(BootSegment.STAGE_4);

    prefix = ChatColor.translateAlternateColorCodes('&', prefix);

    try {
      ConfigSection configuration = configService.configuration();
      command = IntaveCommand.register(this, configuration.getString("command.name"));

      // Apply the reporting privacy setting before the remaining startup tasks can log failures.
      cloud = new Cloud();
      try {
        cloud.configInit(configuration);
      } catch (Exception exception) {
        logger.error("Something went wrong loading the cloud configuration", exception);
      }

      // version mambo jumbo
      // stage 5
      Modules.proceedBoot(BootSegment.STAGE_5);
      timings.record("command and cloud config");

      Tasks.addShutdownHook();
      Locate.setup();

      ReflectiveAccess.setup();

      SinusCache.setup();
      ServerHealth.setup();

      Synchronizer.setup();

      EntityTypeDataAccessor.setup();
      timings.record("server bindings");

      cloud.init();
      timings.record("cloud initialization");

      IntaveDomains.setup();
      timings.record("domains");

      // FutureTask runs only once, even if a loader skips onLoad or the worker is still running.
      packetSetup.run();
      StartupTimings packetTimings = packetSetup.get();
      timings.record("packet setup wait");
      clientPacketInjection = new InjectionService();

      // stage 6
      Modules.proceedBoot(BootSegment.STAGE_6);

      // we need to put this here
      BackgroundExecutors.start();
      BackgroundExecutors.executeWhenever(() -> {
        StartupTimings protocolTimings = new StartupTimings();
        ProtocolVersionConverter.preload();
        protocolTimings.report(logger, "background protocol versions");
      });

      FriendlyByteBuf.setup();
      timings.record("injection and executors");

      VERSION_DETAILS |= 0x100;
      VERSION_DETAILS |= 0x200;

      // stage 7
      StartupTimings trackerTimings = new StartupTimings();
      Modules.proceedBoot(BootSegment.STAGE_7, trackerTimings);
      timings.record("trackers and listener registration");
      packetTimings.report(logger, "background packet setup");
      trackerTimings.report(logger, "tracker setup");

      ProtocolVersionConverter.preload();
      timings.record("protocol version wait");
      UserRepository.setup();
      timings.record("user repository");

      ViaVersionAdapter.setup();
      WorldPermission.setup();
      ItemProperties.setup();
      timings.record("adapters and items");

      versions = new IntaveVersionList();
      try {
        versions.setup();
      } catch (Exception | Error exception) {
        logger.error("Something went wrong checking version", exception);
      }
      timings.record("version index");

	    // load config

      prefix = configuration.getString("layout.prefix", prefix);
      prefix = ChatColor.translateAlternateColorCodes('&', prefix);
      defaultColor = ChatColor.getLastColors(prefix);
      FaultKicks.applyFrom(configuration.section("fault-kicks"));
      ConsoleOutput.applyFrom(configuration.section("logging"));

      // Trust factors must be ready before exposing the API and loading checks.
      Modules.proceedBoot(BootSegment.STAGE_8);
      timings.record("services");
      checkService = new CheckService(this);

      getCommand(command.label()).setExecutor(new CommandForwarder());

      checkService.setup();
      timings.record("checks");

      // Apply player lists once checks have linked their listeners.
      Modules.proceedBoot(BootSegment.STAGE_9);
      timings.record("player list wait and activation");

      try {
        cloud.connectMasterShard();
      } catch (Exception exception) {
        logger.info("Unable to connect to cloud: " + exception.getMessage());
      }
      timings.record("cloud connection");
    } catch (InvalidDependencyException exception) {
      logger.error(exception.getMessage());
      getServer().getPluginManager().disablePlugin(this);
      return;
    } catch (Exception exception) {
      logger.error("Unable to boot: " + exception.getMessage(), exception);

      invalidateCaches();
      bootFailure("Internal error occurred");
      performShutdown();
      return;
    }

    // stage 10
    Modules.proceedBoot(BootSegment.STAGE_10);
    timings.record("late modules");

    try {
      ViaVersionAdapter.patchConfiguration();
    } catch (Exception exception) {
      logger.error("Failed to patch the ViaVersion configuration", exception);
    }

    GarbageCollector.setup();
    BackgroundExecutors.executeWhenever(this::clearIntegrityGarbage);
    BackgroundExecutors.executeWhenever(this::clearSaveFolderGarbage);
//    BackgroundExecutors.executeWhenever(this::clearUnusedSamples);
    logger.performCompression();

    LongTermViolationStorage.setup();

    if (JavaVersion.current() < 12) {
//      logger.warn(ChatColor.RED + "Upgrading Java has incredible performance benefits");
//      logger.warn(ChatColor.RED + "We strongly recommend updating Java now");
//      logger.warn(ChatColor.RED + "Support for older versions of Java might eventually be dropped");
      logger.info(ChatColor.RED + "Your version of Java is seriously outdated, consider updating");
    }

    if (IntaveControl.NETTY_DUMP_ON_TIMEOUT) {
      logger.info(ChatColor.YELLOW + "This version will dump netty threads when a player times out");
    }

    if (IntaveControl.USE_DEBUG_LOCATE_RESOURCE) {
      logger.info(ChatColor.YELLOW + "This version will use the Intave/locate file for class mappings");
    }

    if (IntaveControl.LATENCY_PING_AS_XP_LEVEL) {
      logger.info(ChatColor.YELLOW + "This version sets the latency ping as the player's xp level");
    }

    if (IntaveControl.APPLY_GLOBAL_LOW_TRUSTFACTOR) {
      logger.info(ChatColor.YELLOW + "This version assigns only the red trustfactor for debugging");
    }

    displayVersionInformation();
    timings.record("maintenance and storage");
    randomExitMessages = Resources.localServiceCacheResource("exitmessages", "exitmessages", TimeUnit.DAYS.toMillis(7)).readLines();
    timings.record("exit messages");
    accessService = new IntaveAccessService(this);
    IntaveAccessor.register(accessService);
    successfullyBooted = true;
    timings.record("API");
    timings.report(logger, "onEnable");
    logger.info("Intave booted successfully");

    Synchronizer.synchronize(() -> {
      StartupTimings firstTick = new StartupTimings();
      // stage 11
      Modules.proceedBoot(BootSegment.STAGE_11);

      StartupTasks.runAll();
      firstTick.report(logger, "first tick tasks");
    });
  }

  public void createDataFolder() {
    File dataFolder = dataFolder();
    if (!(dataFolder.exists() || dataFolder.mkdirs())) {
      logger.error("Failed to create Intave folder " + dataFolder.getAbsolutePath());
    }
  }

  public File dataFolder() {
    return new File(getServer().getUpdateFolderFile().getParentFile(), "Intave");
  }

  public void redirectPluginLogger() {
    try {
      Field loggerField = JavaPlugin.class.getDeclaredField("logger");
      loggerField.setAccessible(true);
      loggerField.set(this, logger());
    } catch (Exception exception) {
      logger.error("[Intave] Failed to inject logger to bukkit");
    }
  }

  public void checkClassLoaderAvailability() {
    if (de.jpx3.classloader.ClassLoader.usesNativeAccess() && !de.jpx3.classloader.ClassLoader.loaded()) {
      try {
        de.jpx3.classloader.ClassLoader.setupEnvironment(Files.createTempDirectory("intave-debug").toFile());
      } catch (IOException exception) {
        logger.error("[Intave] Failed to create temporary directory for classloader", exception);
      }
    }
  }

  public void displayVersionInformation() {
    IntaveVersion version = versions.versionInformation(fullVersion());
    if (version == null) {
      logger().info(ChatColor.YELLOW + "This version of Intave is not listed in the official version index");
    } else {
      long duration = System.currentTimeMillis() - version.release();
      String durationAsString = DurationTranslator.translateHours(duration);

      String infoMessage = "";
      switch (version.typeClassifier()) {
        case LATEST:
          infoMessage = "Running the latest version of Intave (" + durationAsString + " old)";
          break;
        case STABLE:
          infoMessage = "Running a stable version of Intave (" + durationAsString + " old)";
          break;
        case OUTDATED:
          infoMessage = "A newer version of Intave is available (this version is " + durationAsString + " old)";
          break;
        case TEST:
          infoMessage = "Running a test version of Intave";
          break;
        case DISABLED:
        case INVALID:
          logger().error("Unable to boot: This version has been deactivated");
          bootFailure("Version deactivated");
          performShutdown();
          throw new IntaveInternalException("Escape exception");
      }
      logger().info(infoMessage);
    }
  }

  public static final long INTEGRITY_ERASE_BUFFER = TimeUnit.MINUTES.toMillis(1);

  public void clearIntegrityGarbage() {
    File tempDir = new File(System.getProperty("java.io.tmpdir"));
    try {
      Files.walk(tempDir.toPath())
        .map(Path::toFile)
        .filter(File::canRead)
        .filter(File::canWrite)
        .filter(file -> "deleteme".equalsIgnoreCase(file.getName()) && file.getParentFile().getName().toLowerCase(Locale.ROOT).contains("intave"))
        .filter(file -> (System.currentTimeMillis() - file.lastModified()) > INTEGRITY_ERASE_BUFFER)
        .map(File::getParentFile)
        .filter(File::canRead)
        .filter(File::canWrite)
        .forEach(file -> {
          try {
            clearDirectory(file);
          } catch (IOException ignored) {
          }
        });
    } catch (Exception ignored) {
    }
  }

  private void clearDirectory(File directory) throws IOException {
    if (!directory.exists() || !directory.isDirectory()) {
      return;
    }
    File[] files = directory.listFiles();
    if (files == null) {
      throw new IOException("Failed to list contents of " + directory);
    } else {
      for (File file : files) {
        try {
          forceDelete(file);
        } catch (IOException ignored) {
        }
      }
    }
    directory.delete();
  }

  private void forceDelete(File file) throws IOException {
    if (file.isDirectory()) {
      clearDirectory(file);
    } else {
      boolean exists = file.exists();
      if (!file.delete()) {
        if (!exists) {
          throw new FileNotFoundException("File does not exist: " + file);
        }
        throw new IOException("Unable to delete file: " + file);
      }
    }
  }

  private static final long FILE_EXPIRE = TimeUnit.DAYS.toMillis(90);

  public void clearSaveFolderGarbage() {
    File workDirectory = Resources.storageDirectory();
    if (!workDirectory.exists()) {
      return;
    }
    try {
      // clear unused files
      Files.walk(workDirectory.toPath())
        .filter(Files::isRegularFile)
        .map(Path::toFile)
        .filter(File::canWrite)
        .filter(File::canRead)
        .filter(file -> (System.currentTimeMillis() - file.lastModified()) > FILE_EXPIRE)
        .forEach(file -> {
          try {
            file.delete();
          } catch (Exception exception) {
//            exception.printStackTrace();
          }
        });
      // clear empty directories
      Files.walk(workDirectory.toPath())
        .filter(Files::isDirectory)
        .map(Path::toFile)
        .filter(File::canWrite)
        .filter(File::canRead)
        .filter(file -> file.listFiles() == null)
        .filter(file -> (System.currentTimeMillis() - file.lastModified()) > FILE_EXPIRE)
        .forEach(file -> {
          try {
            file.delete();
          } catch (Exception exception) {
//            exception.printStackTrace();
          }
        });
    } catch (NoSuchFileException ignored) {
      // ignore
    } catch (Exception | Error throwable) {
//      throwable.printStackTrace();
    }
  }

  public void invalidateCaches() {
    clearIntegrityGarbage();
  }

  public void bootFailure(String reason) {
    PluginCommand root = getCommand(command.label());
    if (root == null) {
      return;
    }
    root.setExecutor((commandSender, command, s, strings) -> {
      commandSender.sendMessage(prefix() + ChatColor.RED + "Intave couldn't boot properly: " + reason);
      return false;
    });
  }

  @Override
  public void onDisable() {
    performShutdown();
  }

  public void performShutdown() {
    // onDisable can follow a boot failure shutdown on the same instance
    if (!shutdownStarted.compareAndSet(false, true)) {
      return;
    }
    logger.info("Stopping Intave");
    if (accessService != null) {
      IntaveAccessor.unregister(accessService);
    }
    try {
      configService.shutdown();
    } catch (Exception ignored) {
    }
    ShutdownTasks.runAll();
    BackgroundExecutors.stopAllBlocking();
    deleteIntegrityCache();
    if (successfullyBooted) {
      logger.info(randomExitMessage());
    }
    logger.info("Intave offline");
    logger.shutdown();
  }

  private List<String> randomExitMessages = new ArrayList<>();

  private String randomExitMessage() {
    return randomExitMessages.isEmpty() ? "No jokes? :(" : randomExitMessages.get(ThreadLocalRandom.current().nextInt(randomExitMessages.size()));
  }

  private void deleteIntegrityCache() {
    try {
      // mark caches as deletable
      Class<?> relocator = Class.forName("de.jpx3.relocator.Relocator");
      relocator.getMethod("i").invoke(null);
    } catch (Exception ignored) {
    }
  }

  @Deprecated
  public TrustFactorService trustFactorService() {
    return Modules.trustFactors();
  }

  public IntaveLogger logger() {
    return logger;
  }

  public Cloud cloud() {
    return cloud;
  }

  public CheckService checks() {
    return checkService;
  }

  public ConfigSection settings() {
    return configService.configuration();
  }

  public String invalidConfigurationFile() {
    return configService.invalidConfigurationFile();
  }

  @Deprecated
  public BukkitEventSubscriptionLinker eventLinker() {
    return Modules.linker().bukkitEvents();
  }

  public IntaveVersionList versions() {
    return versions;
  }

  public static String fullVersion() {
    return version;
  }

  @Nullable
  public static String jarHash() {
    return JAR_HASH;
  }

  @Nullable
  private static String computeJarHash() {
    try {
      CodeSource source = IntavePlugin.class.getProtectionDomain().getCodeSource();
      URL location = source == null ? null : source.getLocation();
      if (location == null || !"file".equalsIgnoreCase(location.getProtocol())) {
        return null;
      }
      return HashAccess.hashOf(new File(location.toURI()));
    } catch (URISyntaxException | IllegalArgumentException | SecurityException exception) {
      IntaveLogger.report("Unable to locate the Intave JAR", exception);
      return null;
    }
  }

  public static String versionTag() {
    String version = fullVersion();
    int lastPlusIndex = version.lastIndexOf('-');
    if (lastPlusIndex != -1) {
      return version.substring(0, lastPlusIndex);
    }
    return version;
  }

  public static String commitHash() {
    String version = fullVersion();
    int lastPlusIndex = version.lastIndexOf('-');
    if (lastPlusIndex != -1 && lastPlusIndex < version.length() - 1) {
      return version.substring(lastPlusIndex + 1);
    }
    return "unknown";
  }

  public static IntaveCommand command() {
    return command;
  }

  public static String prefix() {
    return prefix;
  }

  public static String defaultColor() {
    return defaultColor;
  }

  public static IntavePlugin singletonInstance() {
    return singletonInstance;
  }
}

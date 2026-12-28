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

package de.jpx3.intave.module.trustfactor;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import ac.intave.access.IntaveInternalException;
import ac.intave.access.player.trust.TrustFactor;
import ac.intave.access.player.trust.TrustFactorResolver;
import de.jpx3.intave.diagnostic.ConsoleOutput;
import de.jpx3.intave.executor.BackgroundExecutors;
import de.jpx3.intave.executor.StartupTasks;
import de.jpx3.intave.gc.GarbageCollector;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.geysermc.floodgate.api.FloodgateApi;
import org.jetbrains.annotations.Nullable;

import java.io.StringReader;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToIntBiFunction;

public final class TrustFactorService extends Module {
  private static final TrustFactorResolver PERMISSIONS = new DefaultForwardingPermissionTrustFactorResolver();
  private static final boolean FLOODGATE_PRESENT = floodgatePresent();

  private final ToIntBiFunction<String, TrustFactor> settings;
  private final Map<UUID, Object> pending = GarbageCollector.watch(new ConcurrentHashMap<>());
  private volatile TrustFactor defaultTrustFactor = TrustFactor.ORANGE;
  private volatile TrustFactorResolver customResolver;

  public TrustFactorService() {
    this(loadSettings(IntaveControl.USE_DEBUG_TRUSTFACTOR_RESOURCE
      ? IntavePlugin.fullVersion().replace('.', '-') + ".yml"
      : "trustfactor.yml"));
  }

  TrustFactorService(ToIntBiFunction<String, TrustFactor> settings) {
    this.settings = settings;
  }

  static ToIntBiFunction<String, TrustFactor> loadSettings(String fileName) {
    String yaml = Resources.resourceFromJarOrBuild(fileName).readAsString();
    YamlConfiguration config = YamlConfiguration.loadConfiguration(new StringReader(yaml));
    if (!config.isConfigurationSection("movement")) {
      IntaveLogger.logger().error("Missing movement settings in " + fileName);
    }

    Map<String, int[]> settings = new HashMap<>();
    int factorCount = TrustFactor.values().length;
    for (String key : config.getKeys(true)) {
      if (!config.isList(key)) {
        continue;
      }
      int[] values = config.getIntegerList(key).stream().mapToInt(Integer::intValue).toArray();
      if (values.length < factorCount) {
        throw new IntaveInternalException("Expected " + factorCount + " trust factor values for " + key + " in " + fileName);
      }
      settings.put(key, values);
    }
    return (key, factor) -> {
      int[] values = settings.get(key);
      return values == null ? 0 : values[factor.ordinal()];
    };
  }

  public int setting(String key, TrustFactor factor) {
    return settings.applyAsInt(key, factor);
  }

  @Override
  public void enable() {
    StartupTasks.add(() -> Bukkit.getOnlinePlayers().forEach(this::resolveAsync));
  }

  @BukkitEventSubscription
  public void on(PlayerJoinEvent event) {
    resolveAsync(event.getPlayer());
  }

  private void resolveAsync(Player player) {
    BackgroundExecutors.execute(() -> resolve(player));
  }

  void resolve(Player player) {
    User user = UserRepository.userOf(player);
    if (!user.hasPlayer() || user.player() != player) {
      return;
    }
    UUID playerId = player.getUniqueId();
    pending.remove(playerId);
    user.setTrustFactor(defaultTrustFactor);
    TrustFactorResolver resolver = customResolver;
    if (IntaveControl.APPLY_GLOBAL_LOW_TRUSTFACTOR) {
      apply(user, TrustFactor.RED, "Global low trustfactor setting");
    } else if (resolver != null) {
      Object request = new Object();
      pending.put(playerId, request);
      resolver.resolve(playerId, factor -> {
        if (pending.remove(playerId, request) && UserRepository.userOf(playerId) == user) {
          apply(user, factor, resolver.toString());
        }
      });
    } else if (FLOODGATE_PRESENT && FloodgateApi.getInstance().isFloodgatePlayer(playerId)) {
      apply(user, TrustFactor.BYPASS, "Floodgate");
    } else {
      PERMISSIONS.resolve(playerId, factor -> apply(user, factor, "PermissionCheck"));
    }
  }

  private void apply(User user, TrustFactor factor, String source) {
    boolean bypass = user.trustFactor() == TrustFactor.BYPASS;
    if (!bypass) {
      user.setTrustFactor(factor);
    }
    if (ConsoleOutput.TRUSTFACTOR_DEBUG) {
      IntaveLogger.logger().info(ChatColor.RED + user.name() + IntavePlugin.defaultColor()
        + " was assigned a " + factor.coloredBaseName() + IntavePlugin.defaultColor() + " trustfactor by " + source
        + (bypass ? " but BYPASS is active and kept." : ""));
    }
  }

  private static boolean floodgatePresent() {
    try {
      Class.forName("org.geysermc.floodgate.api.FloodgateApi");
      return true;
    } catch (ClassNotFoundException ignored) {
      return false;
    }
  }

  public TrustFactor defaultTrustFactor() {
    return defaultTrustFactor;
  }

  public void setDefaultTrustFactor(TrustFactor defaultTrustFactor) {
    this.defaultTrustFactor = defaultTrustFactor;
  }

  public void setResolver(@Nullable TrustFactorResolver resolver) {
    this.customResolver = resolver;
  }
}

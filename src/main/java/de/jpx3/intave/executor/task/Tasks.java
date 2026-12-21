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

package de.jpx3.intave.executor.task;

import de.jpx3.intave.cleanup.ShutdownTasks;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.user.User;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

public final class Tasks {
  private static final boolean FOLIA_SERVER = detectFoliaServer();
  private static final TaskScheduler SCHEDULER = FOLIA_SERVER
    ? new FoliaTaskScheduler()
    : new BukkitTaskScheduler();

  private Tasks() {
  }

  public static Task delayed(Runnable runnable, long tickDelay) {
    return delayedNamed(null, runnable, tickDelay);
  }

  public static Task delayedNamed(String name, Runnable runnable, long tickDelay) {
    if (tickDelay < 0) {
      throw new IllegalArgumentException("Task delay cannot be negative");
    }
    return new DelayedTask(name, runnable, tickDelay);
  }

  public static Task periodic(Runnable runnable, long tickDelay, long tickPeriod) {
    return periodicNamed(null, runnable, tickDelay, tickPeriod);
  }

  public static Task periodicNamed(String name, Runnable runnable, long tickDelay, long tickPeriod) {
    if (tickDelay < 0) {
      throw new IllegalArgumentException("Task delay cannot be negative");
    }
    if (tickPeriod < 1) {
      throw new IllegalArgumentException("Task period must be positive");
    }
    return new PeriodicTask(name, runnable, tickDelay, tickPeriod);
  }

  public static void addShutdownHook() {
    ShutdownTasks.add(SCHEDULER::stopAll);
  }

  static void startSync(Task task) {
    SCHEDULER.startSync(task);
  }

  static void startUserSync(Task task, User user) {
    SCHEDULER.startUserSync(task, user);
  }

  public static void nextEntityTick(Entity entity, Runnable action) {
    SCHEDULER.startEntitySync(delayed(action, 1), entity);
  }

  static void startRegionSync(Task task, World world, int chunkX, int chunkZ) {
    SCHEDULER.startRegionSync(task, world, chunkX, chunkZ);
  }

  static void startAsync(Task task) {
    SCHEDULER.startAsync(task);
  }

  static void stop(Task task) {
    SCHEDULER.stop(task);
  }

  public static boolean isFoliaServer() {
    return FOLIA_SERVER;
  }

  /** Called on the entity's owning region or Bukkit's main thread. */
  public static CompletableFuture<Boolean> teleportOnEntityRegion(Entity entity, Location target) {
    if (FOLIA_SERVER) {
      return FoliaTaskScheduler.teleport(entity, target);
    }
    return CompletableFuture.completedFuture(entity.teleport(target));
  }

  /** Called on a server thread. A retired entity has no snapshot. */
  public static <T> CompletableFuture<T> readOnEntityRegion(Entity entity, Supplier<T> read) {
    if (!FOLIA_SERVER || Synchronizer.isOwnedByCurrentRegion(entity)) {
      return CompletableFuture.completedFuture(read.get());
    }
    return FoliaTaskScheduler.readOnEntityRegion(entity, read);
  }

  private static boolean detectFoliaServer() {
    try {
      Class.forName(
        "io.papermc.paper.threadedregions.RegionizedServer",
        false,
        Tasks.class.getClassLoader()
      );
      return true;
    } catch (ClassNotFoundException ignored) {
      return false;
    }
  }
}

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

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.user.User;
import io.papermc.paper.threadedregions.scheduler.*;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

final class FoliaTaskScheduler extends TaskScheduler<ScheduledTask> {
  private static final AsyncScheduler ASYNC_SCHEDULER;
  private static final GlobalRegionScheduler GLOBAL_SCHEDULER;
  private static final RegionScheduler REGION_SCHEDULER;
  private static final Function<Entity, EntityScheduler> ENTITY_SCHEDULER;
  private static final Method TELEPORT_ASYNC;

  static {
    try {
      Object server = Bukkit.getServer();
      GLOBAL_SCHEDULER = (GlobalRegionScheduler) server.getClass()
        .getMethod("getGlobalRegionScheduler").invoke(server);
      REGION_SCHEDULER = (RegionScheduler) server.getClass()
        .getMethod("getRegionScheduler").invoke(server);
      ASYNC_SCHEDULER = (AsyncScheduler) server.getClass()
        .getMethod("getAsyncScheduler").invoke(server);
      TELEPORT_ASYNC = Entity.class.getMethod("teleportAsync", Location.class);
      Method getScheduler = Entity.class.getMethod("getScheduler");
      ENTITY_SCHEDULER = entity -> {
        try {
          return (EntityScheduler) getScheduler.invoke(entity);
        } catch (InvocationTargetException exception) {
          if (exception.getCause() instanceof UnsupportedOperationException) {
            return null;
          }
          throw new IllegalStateException("Failed to get scheduler for entity " + entity.getUniqueId(), exception);
        } catch (ReflectiveOperationException exception) {
          throw new IllegalStateException("Failed to get scheduler for entity " + entity.getUniqueId(), exception);
        }
      };
    } catch (ReflectiveOperationException exception) {
      throw new ExceptionInInitializerError(exception);
    }
  }

  @SuppressWarnings("unchecked")
  static CompletableFuture<Boolean> teleport(Entity entity, Location target) {
    try {
      return (CompletableFuture<Boolean>) TELEPORT_ASYNC.invoke(entity, target);
    } catch (ReflectiveOperationException exception) {
      throw new IllegalStateException("Failed to start teleport for entity " + entity.getUniqueId(), exception);
    }
  }

  static <T> CompletableFuture<T> readOnEntityRegion(Entity entity, Supplier<T> read) {
    EntityScheduler scheduler = ENTITY_SCHEDULER.apply(entity);
    if (scheduler == null) return CompletableFuture.completedFuture(null);
    CompletableFuture<Boolean> available = new CompletableFuture<>();
    CompletableFuture<T> result = available.thenApply(present -> present ? read.get() : null);
    if (scheduler.run(IntavePlugin.singletonInstance(), task -> available.complete(true),
      () -> available.complete(false)) == null) available.complete(false);
    return result;
  }

  @Override
  void startSync(Task task) {
    IntavePlugin plugin = IntavePlugin.singletonInstance();
    schedule(task, run -> {
      Consumer<ScheduledTask> callback = ignored -> run.run();
      if (task.period() > 0) {
        return GLOBAL_SCHEDULER.runAtFixedRate(plugin, callback, Math.max(1, task.delay()), task.period());
      }
      return task.delay() == 0
        ? GLOBAL_SCHEDULER.run(plugin, callback)
        : GLOBAL_SCHEDULER.runDelayed(plugin, callback, task.delay());
    });
  }

  @Override
  void startUserSync(Task task, User user) {
    startEntitySync(task, user.player());
  }

  @Override
  void startEntitySync(Task task, Entity entity) {
    IntavePlugin plugin = IntavePlugin.singletonInstance();
    Tasks.submitWhileEnabled(plugin, () -> {
      EntityScheduler scheduler = ENTITY_SCHEDULER.apply(entity);
      if (scheduler == null) {
        startSync(task);
        return;
      }
      schedule(task, run -> {
        Consumer<ScheduledTask> callback = ignored -> run.run();
        if (task.period() > 0) {
          return scheduler.runAtFixedRate(plugin, callback, null, Math.max(1, task.delay()), task.period());
        }
        return task.delay() == 0
          ? scheduler.run(plugin, callback, null)
          : scheduler.runDelayed(plugin, callback, null, task.delay());
      });
    });
  }

  @Override
  void startRegionSync(Task task, World world, int chunkX, int chunkZ) {
    IntavePlugin plugin = IntavePlugin.singletonInstance();
    schedule(task, run -> {
      Consumer<ScheduledTask> callback = ignored -> run.run();
      if (task.period() > 0) {
        return REGION_SCHEDULER.runAtFixedRate(plugin, world, chunkX, chunkZ, callback, Math.max(1, task.delay()), task.period());
      }
      return task.delay() == 0
        ? REGION_SCHEDULER.run(plugin, world, chunkX, chunkZ, callback)
        : REGION_SCHEDULER.runDelayed(plugin, world, chunkX, chunkZ, callback, task.delay());
    });
  }

  @Override
  void startAsync(Task task) {
    IntavePlugin plugin = IntavePlugin.singletonInstance();
    schedule(task, run -> {
      Consumer<ScheduledTask> callback = ignored -> run.run();
      if (task.period() > 0) {
        return ASYNC_SCHEDULER.runAtFixedRate(plugin, callback,
          Math.max(1, task.delay()) * 50L, task.period() * 50L, TimeUnit.MILLISECONDS);
      }
      return task.delay() == 0
        ? ASYNC_SCHEDULER.runNow(plugin, callback)
        : ASYNC_SCHEDULER.runDelayed(plugin, callback, task.delay() * 50L, TimeUnit.MILLISECONDS);
    });
  }

  @Override
  void cancel(ScheduledTask handle) {
    handle.cancel();
  }

  @Override
  void runTask(Task task) {
    try {
      task.run();
    } catch (RuntimeException | Error throwable) {
      IntaveLogger.logger().error("Failed to execute scheduled task " + task.name(), throwable);
      throw throwable;
    }
  }
}

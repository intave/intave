package de.jpx3.intave.executor.task;

import de.jpx3.intave.IntavePlugin;
import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitScheduler;

final class BukkitTaskScheduler extends TaskScheduler<Integer> {
  @Override
  void startSync(Task task) {
    BukkitScheduler scheduler = Bukkit.getScheduler();
    IntavePlugin plugin = IntavePlugin.singletonInstance();
    schedule(task, run -> task.period() > 0
      ? scheduler.scheduleSyncRepeatingTask(plugin, run, task.delay(), task.period())
      : scheduler.scheduleSyncDelayedTask(plugin, run, task.delay()));
  }

  @Override
  void startAsync(Task task) {
    BukkitScheduler scheduler = Bukkit.getScheduler();
    IntavePlugin plugin = IntavePlugin.singletonInstance();
    schedule(task, run -> task.period() > 0
      ? scheduler.runTaskTimerAsynchronously(plugin, run, task.delay(), task.period()).getTaskId()
      : scheduler.runTaskLaterAsynchronously(plugin, run, task.delay()).getTaskId());
  }

  @Override
  void cancel(Integer taskId) {
    Bukkit.getScheduler().cancelTask(taskId);
  }
}

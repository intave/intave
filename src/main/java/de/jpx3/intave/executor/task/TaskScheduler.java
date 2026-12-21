package de.jpx3.intave.executor.task;

import de.jpx3.intave.user.User;
import org.bukkit.World;
import org.bukkit.entity.Entity;

interface TaskScheduler {
  void startSync(Task task);

  void startUserSync(Task task, User user);

  default void startEntitySync(Task task, Entity entity) {
    startSync(task);
  }

  void startRegionSync(Task task, World world, int chunkX, int chunkZ);

  void startAsync(Task task);

  void stop(Task task);

  void stopAll();
}

package de.jpx3.intave.executor.task;

import de.jpx3.intave.user.User;
import org.bukkit.World;

public interface Task {
  void run();

  default String name() {
    return getClass().getSimpleName();
  }

  default long delay() {
    return 0;
  }

  default long period() {
    return -1;
  }

  default Task startAsync() {
    Tasks.SCHEDULER.startAsync(this);
    return this;
  }

  @Deprecated
  default Task startSync() {
    Tasks.SCHEDULER.startSync(this);
    return this;
  }

  default Task startUserSync(User user) {
    Tasks.SCHEDULER.startUserSync(this, user);
    return this;
  }

  default Task startRegionSync(World world, int chunkX, int chunkZ) {
    Tasks.SCHEDULER.startRegionSync(this, world, chunkX, chunkZ);
    return this;
  }

  default Task cancel() {
    Tasks.SCHEDULER.stop(this);
    return this;
  }
}

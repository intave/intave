package de.jpx3.intave.executor.task;

import de.jpx3.intave.user.User;
import org.bukkit.World;
import org.bukkit.entity.Entity;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

abstract class TaskScheduler<H> {
	private final Map<Task, CompletableFuture<H>> running = new ConcurrentHashMap<>();

	abstract void startSync(Task task);

	abstract void startAsync(Task task);

	abstract void cancel(H handle);

	void startUserSync(Task task, User user) {
		startSync(task);
	}

	void startEntitySync(Task task, Entity entity) {
		startSync(task);
	}

	void startRegionSync(Task task, World world, int chunkX, int chunkZ) {
		startSync(task);
	}

	final void schedule(Task task, Function<Runnable, H> submit) {
		// Reserve this run before the platform can execute or cancel it.
		CompletableFuture<H> handle = new CompletableFuture<>();
		if (running.putIfAbsent(task, handle) != null) {
			throw new IllegalStateException("Task is already running: " + task.name());
		}
		try {
			H scheduled = submit.apply(() -> {
				try {
					runTask(task);
				} finally {
					if (task.period() < 1) {
						running.remove(task, handle);
					}
				}
			});
			if (scheduled != null && !handle.complete(scheduled)) {
				cancel(scheduled);
			}
		} finally {
			// Submission failed or Folia returned null for a retired entity.
			if (!handle.isDone()) {
				running.remove(task, handle);
			}
		}
	}

	final void stop(Task task) {
		CompletableFuture<H> handle = running.remove(task);
		if (handle != null) {
			stopHandle(handle);
		}
	}

	final void stopAll() {
		running.forEach((task, handle) -> {
			if (running.remove(task, handle)) {
				stopHandle(handle);
			}
		});
	}

	private void stopHandle(CompletableFuture<H> handle) {
		// If submission is still in progress, schedule() cancels the returned handle.
		if (!handle.cancel(false)) {
			cancel(handle.getNow(null));
		}
	}

	void runTask(Task task) {
		task.run();
	}
}

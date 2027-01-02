/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.module.mitigate;

import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscriber;
import de.jpx3.intave.module.linker.packet.PacketEventSubscriber;
import de.jpx3.intave.user.User;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public abstract class Mitigation<T extends MitigationConfig> implements BukkitEventSubscriber, PacketEventSubscriber {
	protected final User user;
	private volatile Activation<T> activation;

	public Mitigation(User user) {
		this.user = user;
	}

	public void enable(T config) {
		activation = new Activation<>(Objects.requireNonNull(config, "config"));
	}

	public void disable() {
		activation = null;
	}

	@Nullable
	protected final T selectedConfig() {
		Activation<T> current = activation;
		return current == null || current.expired() ? null : current.config;
	}

	public abstract Set<MitigationRequirement> requirementSet();

	public boolean isEnabled() {
		return selectedConfig() != null;
	}

	private static final class Activation<T extends MitigationConfig> {
		private final T config;
		private final long start = System.nanoTime();

		private Activation(T config) {
			this.config = config;
		}

		private boolean expired() {
			long duration = config.durationMillis();
			return duration > 0 && TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) >= duration;
		}
	}
}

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

package de.jpx3.intave.player.effect;

import de.jpx3.intave.share.MinecraftKey;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

public final class Effects {
  private final Map<MinecraftKey, Effect> activeEffects = new ConcurrentHashMap<>();

	public Effect speed() {
		return activeEffects.getOrDefault(Effect.SPEED, Effect.empty());
	}

	public Effect slowness() {
		return activeEffects.getOrDefault(Effect.SLOWNESS, Effect.empty());
	}

	public Effect jumpBoost() {
		return activeEffects.getOrDefault(Effect.JUMP_BOOST, Effect.empty());
	}

	public Effect levitation() {
		return activeEffects.getOrDefault(Effect.LEVITATION, Effect.empty());
	}

	public Effect get(MinecraftKey type) {
		return activeEffects.getOrDefault(type, Effect.empty());
	}

  public boolean put(MinecraftKey type, Effect effect) {
		activeEffects.put(type, effect);
		return true;
  }

  public boolean has(MinecraftKey type) {
		return activeEffects.containsKey(type);
	}

  public void remove(MinecraftKey type) {
		activeEffects.remove(type);
	}

  public void clear() {
		activeEffects.clear();
	}

  public boolean isEmpty() {
		return activeEffects.isEmpty();
	}

  public int size() {
		return activeEffects.size();
	}

  public Set<MinecraftKey> keys() {
		return Collections.unmodifiableSet(activeEffects.keySet());
	}

  public void forEach(BiConsumer<MinecraftKey, Effect> action) {
		activeEffects.forEach(action);
	}
}

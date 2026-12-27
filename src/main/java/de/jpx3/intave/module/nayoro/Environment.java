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

package de.jpx3.intave.module.nayoro;

import ac.intave.samples.event.EntityEquipmentEvent.Slot;
import ac.intave.samples.share.Item;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.share.HitboxSize;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;

import java.util.Map;
import java.util.Set;

/**
 * Class generated using IntelliJ IDEA
 * Created by Richard Strunk 2022
 */

public interface Environment {
  PlayerContainer mainPlayer();
  Set<Integer> entities();
  @Nullable
  Position positionOf(int entity);

  @Nullable
  Rotation rotationOf(int entity);

  @Nullable
  HitboxSize hitboxSizeOf(int entity);

  @Nullable
  Item equipment(int entity, Slot slot);

  @Nullable
  PlayerHand blockingHand(int entity);

  default boolean isShieldRaised(int entity) {
    return blockingHand(entity) != null;
  }

  boolean inSight(int entity);

  boolean property(String name);
  long currentTime();

  Map<String, String> properties();
  boolean entityMoved(int entity, double distance);
}

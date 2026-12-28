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
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.share.HitboxSize;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.user.User;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

public final class LiveEnvironment implements Environment {
  private final User user;
  private final UserPlayerContainer player;

  public LiveEnvironment(User user) {
    this.user = user;
    this.player = new UserPlayerContainer(user, this);
  }

  @Override
  public Map<String, String> properties() {
    return Collections.emptyMap();
  }

  @Override
  public boolean entityMoved(int entityId, double distance) {
    Entity entity = user.meta().connection().clientEntityById(entityId);
    return entity != null && entity.moving(distance);
  }

  @Override
  public PlayerContainer mainPlayer() {
    return player;
  }

  @Override
  public Set<Integer> entities() {
    return user.meta().connection().clientEntityIds();
  }

  @Override
  @Nullable
  public Position positionOf(int id) {
    Entity entity = user.meta().connection().clientEntityById(id);
    if (entity == null) {
      return null;
    }
    return entity.position.toPosition();
  }

  @Override
  @Nullable
  public Rotation rotationOf(int id) {
    if (id == player.id()) {
      return player.rotation();
    }
    Entity entity = user.meta().connection().clientEntityById(id);
    return entity == null ? null : entity.rotation();
  }

  @Override
  @Nullable
  public HitboxSize hitboxSizeOf(int id) {
    Entity entity = user.meta().connection().clientEntityById(id);
    if (entity == null || !entity.hasTypeData()) {
      return null;
    }
    return entity.typeData().size();
  }

  @Override
  @Nullable
  public Item equipment(int id, Slot slot) {
    Entity entity = user.meta().connection().clientEntityById(id);
    return entity == null ? null : entity.equipment(slot);
  }

  @Override
  @Nullable
  public PlayerHand blockingHand(int id) {
    Entity entity = user.meta().connection().clientEntityById(id);
    return entity == null ? null : entity.blockingHand();
  }

  // not used
  @Override
  public boolean inSight(int entity) {
    throw new UnsupportedOperationException("InSight not supported in live environment");
  }

  @Override
  public boolean property(String name) {
    return false;
  }

  @Override
  public long currentTime() {
    return System.currentTimeMillis();
  }
}

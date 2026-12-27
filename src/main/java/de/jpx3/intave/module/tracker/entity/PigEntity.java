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

package de.jpx3.intave.module.tracker.entity;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.user.User;

import java.util.UUID;

public final class PigEntity extends ItemSteeredEntity {
  private static final MinecraftKey CARROT_ON_A_STICK = MinecraftKey.withDefaultNamespace("carrot_on_a_stick");

  PigEntity(int id, EntityTypeData type, @Nullable UUID uuid, int protocol) {
    super(id, type, uuid, protocol, CARROT_ON_A_STICK, 0.25D);
  }

  @Override
  public float riddenSpeed(User user, SimulationEnvironment environment) {
    return (float) (attributes.movementSpeed() * 0.225D * boostFactor());
  }
}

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
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.player.attribute.AttributeModifier;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.ProtocolVersions;

import java.util.List;
import java.util.UUID;

public final class StriderEntity extends ItemSteeredEntity {
  private static final MinecraftKey FUNGUS_ON_A_STICK = MinecraftKey.withDefaultNamespace("warped_fungus_on_a_stick");
  private static final MinecraftKey SUFFOCATING = MinecraftKey.withDefaultNamespace("suffocating");
  private static final UUID LEGACY_SUFFOCATING = UUID.fromString("9e362924-01de-4ddd-a2b2-d0f7a405a174");
  private boolean wasInLava;
  private boolean cold;

  StriderEntity(int id, EntityTypeData type, @Nullable UUID uuid, int protocol) {
    super(id, type, uuid, protocol, FUNGUS_ON_A_STICK, 0.175F);
  }

  // The initial vertical motion can remain uncertain for five driven moves after boarding.
  @Override
  int settlingMoves() {
    return 5;
  }

  // Strider.tick checks the previous fluid contact before the new tick updates fluid heights.
  private boolean isCold(User user, SimulationEnvironment environment) {
    if (wasInLava) {
      return false;
    }
    Position start = environment.verifiedLastPosition();
    Material below = user.meta().protocol().trailsAndTailsUpdate() ? environment.collideMaterial()
      : user.blocks().typeAt(start.getX(), start.getY() - 0.2F, start.getZ());
    return below != Material.LAVA && user.blocks().typeAt(start) != Material.LAVA;
  }

  public static boolean aboveLavaSurface(double feet, int y) {
    return feet > y + 0.5D - (double) 1.0E-5F;
  }

  public boolean floatOnLava(User user, Position position, Motion velocity) {
    int y = position.getBlockY();
    if (aboveLavaSurface(position.getY(), y)
      && !user.blocks().fluidAt(position.getBlockX(), y + 1, position.getBlockZ()).isOfLava()) {
      return true;
    }
    velocity.multiply(0.5D);
    velocity.motionY += 0.05D;
    return false;
  }

  public void rememberFluidContact(User user, SimulationEnvironment environment) {
    cold = isCold(user, environment);
    wasInLava = environment.inLava();
  }

  private static boolean keepModifier(AttributeModifier modifier) {
    if (modifier.key() == null && modifier.id() == null) {
      // Early recordings stored the client modifier by name.
      return !"suffocating".equals(modifier.name());
    }
    return !SUFFOCATING.equals(modifier.key()) && !LEGACY_SUFFOCATING.equals(modifier.id());
  }

  @Override
  public float riddenSpeed(User user, SimulationEnvironment environment) {
    boolean cold = isCold(user, environment);
    if (protocol < ProtocolVersions.VER_1_19_4) {
      return (float) (attributes.movementSpeed() * (cold ? 0.23F : 0.55F) * boostFactor());
    }
    // Replace the server's modifier for this simulation branch without modifying the tracked attribute.
    double speed = attributes.movementSpeed(StriderEntity::keepModifier, cold ? -0.34F : 0.0D);
    return (float) (speed * (cold ? 0.35F : 0.55F) * boostFactor());
  }

  @Override
  public List<Double> recordedState() {
    List<Double> state = super.recordedState();
    state.set(7, cold ? 1.0D : 0.0D);
    state.set(9, wasInLava ? 1.0D : 0.0D);
    return state;
  }

  @Override
  public void restoreRecordedState(List<Double> state, boolean refusesSteering) {
    super.restoreRecordedState(state, refusesSteering);
    cold = state.get(7) != 0.0D;
    wasInLava = state.size() > 9 && state.get(9) != 0.0D;
  }
}

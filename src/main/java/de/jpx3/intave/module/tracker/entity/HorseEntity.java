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
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.entity.type.RideableEntityType;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.version.ProtocolVersions;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

public final class HorseEntity extends MountEntity {
  private final boolean skeleton;
  private HorsePassengerAttachment attachment;
  private int releasedJump = -1;
  private float jumpCharge;
  private boolean rearing;
  private boolean allowStandSliding;

  HorseEntity(int entityId, EntityTypeData type, @Nullable UUID uuid, int protocol) {
    super(entityId, type, uuid, protocol);
    RideableEntityType variant = type.rideableType();
    skeleton = variant == RideableEntityType.SKELETON_HORSE;
    boolean packAnimal = variant == RideableEntityType.DONKEY || variant == RideableEntityType.MULE;
    boolean legacyZombie = variant == RideableEntityType.ZOMBIE_HORSE && protocol < ProtocolVersions.VER_1_21_11;
    float speed = 0.225F;
    if (packAnimal) {
      speed = 0.175F;
    } else if (skeleton || legacyZombie) {
      speed = 0.2F;
    }
    attributes.define(AttributeType.MOVEMENT_SPEED, speed);
    attributes.define(AttributeType.JUMP_STRENGTH, packAnimal ? 0.5D : 0.7D);
    attributes.define(AttributeType.STEP_HEIGHT, 1.0D);
  }

  @Override
  public Motion riddenInput(SimulationEnvironment environment, float strafe, float forward) {
    if (refusesSteering() && environment.lastOnGround() && jumpCharge(true) == 0.0F) {
      return Motion.newEmpty();
    }
    return super.riddenInput(environment, strafe, forward);
  }

  @Override
  public void applyRiderJump(SimulationEnvironment environment, Motion motion, float charge, float sine, float cosine, double forward) {
    double boost = attributes.potions().jumpBoost().level() * 0.1D;
    motion.motionY = (environment.jumpMotion() - boost) * charge + boost;
    if (forward > 0.0D) {
      motion.motionX -= 0.4F * sine * charge;
      motion.motionZ += 0.4F * cosine * charge;
    }
  }

  @Override
  void spawnAt(Position spawn, int protocol) {
    if (protocol >= ProtocolVersions.VER_1_20_5 && typeData().rideableType() == RideableEntityType.HORSE) {
      attachment = new HorsePassengerAttachment(protocol);
    }
    super.spawnAt(spawn, protocol);
  }

  @Override
  void onUpdate(float tickSpeed) {
    if (attachment != null) {
      attachment.tick();
    }
    super.onUpdate(tickSpeed);
  }

  @Nullable HorsePassengerAttachment horseAttachment() {
    return attachment;
  }

  @Override
  public @Nullable Position riderPosition(Position position, float yaw, Pose pose, float scale) {
    return attachment == null ? null : attachment.riderPosition(position, yaw, pose, scale);
  }

  @Override
  public boolean floats() {
    return !skeleton && protocol >= ProtocolVersions.VER_1_21_11;
  }

  @Override
  public float waterSlowdown() {
    return skeleton && protocol >= ProtocolVersions.VER_1_13 ? 0.96F : 0.8F;
  }

  void updateHorseMetadata(@Nullable Boolean saddled, @Nullable Boolean rearing, @Nullable Boolean baby, @Nullable Byte mobFlags) {
    if (saddled != null) {
      setSaddled(saddled);
    }
    if (rearing != null) {
      setRearing(rearing);
    }
    if (attachment != null) {
      attachment.updateMetadata(rearing, baby, mobFlags);
    }
  }

  void setRearing(boolean rearing) {
    this.rearing = rearing;
    if (!rearing) {
      allowStandSliding = false;
    }
  }

  @Override
  public boolean refusesSteering() {
    return rearing && !allowStandSliding;
  }

  @Override
  public void onRiderJump(int percent, boolean cancelled) {
    if (attachment != null) {
      attachment.onRiderJump();
    }
    if (!cancelled) {
      releasedJump = Math.max(0, percent);
    }
  }

  @Override
  public float jumpCharge(boolean grounded) {
    return grounded ? jumpCharge : 0.0F;
  }

  // LocalPlayer releases the jump after the horse has moved. Consume it once, outside search branches.
  @Override
  public void finishMove(boolean startedOnGround, boolean landed) {
    if (startedOnGround || landed && protocol < ProtocolVersions.VER_1_19_4) {
      jumpCharge = 0.0F;
    }
    super.finishMove(startedOnGround, landed);
    if (releasedJump >= 0) {
      allowStandSliding = true;
      jumpCharge = releasedJump >= 90 ? 1.0F : 0.4F + 0.4F * releasedJump / 90.0F;
      releasedJump = -1;
    }
  }

  @Override
  public void resetControl() {
    allowStandSliding = false;
    super.resetControl();
    jumpCharge = 0.0F;
    releasedJump = -1;
  }

  // The shared recording layout reserves slots 2 through 7 for other animals and slot 9 for strider lava contact.
  @Override
  public List<Double> recordedState() {
    return Arrays.asList((double) releasedJump, (double) jumpCharge, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D,
      onGround ? 1.0D : 0.0D, 0.0D);
  }

  @Override
  public void restoreRecordedState(List<Double> state, boolean refusesSteering) {
    if (state.size() < 9) {
      throw new IllegalArgumentException("Incomplete mount state");
    }
    setRearing(refusesSteering);
    releasedJump = state.get(0).intValue();
    jumpCharge = state.get(1).floatValue();
    onGround = state.get(8) != 0.0D;
  }
}

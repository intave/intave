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

import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.share.ClientMath;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.meta.ProtocolMetadata;

/** The passenger attachment on a horse as seen by one client (1.20.5+). */
public final class HorsePassengerAttachment {
  private final int protocol;
  private boolean rearing;
  private boolean baby;
  private boolean noAi;
  private boolean riderJumpThisTick;
  private int localStandTicks;
  private float scale = 1.0F;
  private float standAnim, previousStandAnim;

  HorsePassengerAttachment(int protocol) {
    this.protocol = protocol;
  }

  void updateMetadata(Boolean rearing, Boolean baby, Byte mobFlags) {
    if (rearing != null) this.rearing = rearing;
    if (baby != null) this.baby = baby;
    if (mobFlags != null) noAi = (mobFlags & 1) != 0;
  }

  public void onRiderJump() {
    if (protocol >= ProtocolMetadata.VER_1_21_5 && !noAi) riderJumpThisTick = true;
  }

  void setScale(double scale) {
    this.scale = Double.isNaN(scale) ? 0.0625F : (float) Math.max(0.0625, Math.min(16.0, scale));
  }

  void tick() {
    if (localStandTicks > 0 && --localStandTicks == 0) rearing = false;
    previousStandAnim = standAnim;
    if (rearing) {
      standAnim = Math.min(1.0F, standAnim + ((1.0F - standAnim) * 0.4F + 0.05F));
    } else {
      standAnim = Math.max(0.0F, standAnim + ((0.8F * standAnim * standAnim * standAnim - standAnim) * 0.6F - 0.05F));
    }
    // LocalPlayer releases its charged jump during rideTick, after the horse has ticked.
    if (riderJumpThisTick) {
      riderJumpThisTick = false;
      rearing = true;
      localStandTicks = 20;
    }
  }

  public Position riderPosition(Position horse, float horseYaw, Pose riderPose, float riderScale) {
    // Vanilla seats the rider using standAnimO. With tick-end packets our tracker advances
    // after the vehicle move. Older clients already advanced it with the rider's look packet.
    float rear = protocol >= ClientTickEndPacket.FIRST_PROTOCOL ? standAnim : previousStandAnim;
    double seatHeight = 1.44375F;
    if (baby) {
      seatHeight = protocol >= ProtocolMetadata.VER_26_1_1 ? (1.6F - 0.125F) * 0.7F : (1.6F + 0.125F) * 0.5F;
    }
    float rearScale = baby ? scale * 0.5F : scale;
    double back = -0.7 * rear * rearScale;
    float yaw = -horseYaw * (float) (Math.PI / 180.0);
    double riderAttachment = riderPose == Pose.STANDING || riderPose == Pose.CROUCHING ? 0.6 * riderScale : 0.0;
    return horse.add(back * ClientMath.sin(yaw), seatHeight * scale + 0.15 * rear * rearScale - riderAttachment,
      back * ClientMath.cos(yaw));
  }
}

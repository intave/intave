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

package de.jpx3.intave.module.feedback.analysis;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.AddEntityMotionPacket;
import de.jpx3.intave.packet.contract.immutable.EntityVelocityPacket;
import de.jpx3.intave.packet.contract.immutable.PrimaryEntityAddressed;
import de.jpx3.intave.share.Motion;

/** Small snapshot shared by all requests made for one synchronization. */
public final class FeedbackSource {
  final long groupId;
  final Server type;
  final boolean onGround;
  final @Nullable Integer entityId;
  private final @Nullable Motion motion;

  public FeedbackSource(long groupId, Packet packet, boolean onGround, @Nullable Motion motion) {
    this.groupId = groupId;
    this.type = (Server) packet.type();
    this.onGround = onGround;
    this.entityId = packet instanceof PrimaryEntityAddressed ? ((PrimaryEntityAddressed) packet).entityId() : null;
    // Explosion.motion() marks its wire packet mutable. Use the movement handler's decoded value.
    if (motion != null) {
      this.motion = motion.copy();
    } else if (packet instanceof EntityVelocityPacket) {
      this.motion = ((EntityVelocityPacket) packet).motionSnapshot();
    } else if (packet instanceof AddEntityMotionPacket) {
      Motion additive = ((AddEntityMotionPacket) packet).motion();
      this.motion = additive == null ? null : additive.copy();
    } else {
      this.motion = null;
    }
  }

  @Nullable Motion motion() {
    return motion == null ? null : motion.copy();
  }
}

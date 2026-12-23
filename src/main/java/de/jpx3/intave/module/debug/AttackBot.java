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

package de.jpx3.intave.module.debug;

import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUpdateHealthPacket;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.HurtAnimationWirePacket;
import de.jpx3.intave.packet.wire.entity.SwingAnimationWirePacket;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AbilityMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.world.raytrace.UniversalRaytracer;

import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_VELOCITY;
import static de.jpx3.intave.packet.contract.PacketType.Server.UPDATE_HEALTH;

final class AttackBot extends StationaryBot {
  private static final UniversalRaytracer RAYTRACER = new UniversalRaytracer();
  private static final double REACH = 3.0;
  private static final double HORIZONTAL = 0.4;
  private static final double VERTICAL = 0.4;
  private static final float DAMAGE = 2.0F;
  private static final int ATTACK_INTERVAL_MS = 500;
  private ScheduledFuture<?> attacks;
  private ScheduledFuture<?> healthRestore;
  private float healthBeforeHit;

  AttackBot(int entityId, MovementMetadata viewer) {
    super(entityId, viewer);
  }

  @Override
  void onSpawn(User user) {
    Binding binding = user.binding();
    // An idle client may send very few movement packets. Don't tie the attack interval to them.
    attacks = binding.eventLoop().scheduleWithFixedDelay(() -> {
      if (!binding.isActivePlayConnection()) {
        stop();
        return;
      }
      attack(user);
    }, ATTACK_INTERVAL_MS, ATTACK_INTERVAL_MS, TimeUnit.MILLISECONDS);
  }

  private void attack(User user) {
    MovementMetadata viewer = user.meta().movement();
    if (user.isDeadOnServer() || viewer.isInVehicle() || viewer.pendingVelocityPackets.get() > 0) {
	    return;
    }
    Position target = viewer.position();
    if (position.distanceSquared(target) > REACH * REACH) {
	    return;
    }
    double dx = target.getX() - position.getX();
    double dz = target.getZ() - position.getZ();
    double horizontal = Math.sqrt(dx * dx + dz * dz);
    if (horizontal < 1e-6) {
	    return;
    }
    if (!RAYTRACER.hasClearLoadedPath(user, position.add(0, STANDING_EYE_HEIGHT, 0), target.add(0, viewer.eyeHeight(), 0))) {
	    return;
    }

    int protocol = user.protocolVersion();
    int playerId = user.player().getEntityId();
    PacketSender.send(user, SwingAnimationWirePacket.mainHand(protocol, entityId));
    float hurtYaw = (float) Math.toDegrees(Math.atan2(-dz, -dx)) - viewer.rotationYaw();
    PacketSender.sendSilently(user, HurtAnimationWirePacket.of(protocol, playerId, hurtYaw));
    showDamage(user);
    MutableEntityVelocityPacket velocity = WirePackets.createPlayPacket(ENTITY_VELOCITY, protocol);
    velocity.setEntityId(playerId);
    velocity.setMotion(new Motion(dx / horizontal * HORIZONTAL, VERTICAL, dz / horizontal * HORIZONTAL));
    // Keep the normal velocity feedback and movement simulation on this connection.
    PacketSender.send(user, velocity);
  }

  private void showDamage(User user) {
    healthBeforeHit = user.meta().abilities().unsynchronizedHealth;
    if (healthBeforeHit <= 1.0F) return;

    sendHealth(user, Math.max(1.0F, healthBeforeHit - DAMAGE));
    healthRestore = user.binding().eventLoop().schedule(() -> {
      restoreHealth(user);
      healthRestore = null;
    }, ATTACK_INTERVAL_MS / 2, TimeUnit.MILLISECONDS);
  }

  private void restoreHealth(User user) {
    // A real health update during the flash already replaced the simulated damage.
    if (user.binding().isActivePlayConnection() && user.meta().abilities().unsynchronizedHealth == healthBeforeHit) {
      sendHealth(user, healthBeforeHit);
    }
  }

  private void sendHealth(User user, float health) {
    AbilityMetadata abilities = user.meta().abilities();
    MutableUpdateHealthPacket packet = WirePackets.createPlayPacket(UPDATE_HEALTH, user.protocolVersion());
    packet.setHealth(health);
    packet.setFoodLevel(abilities.unsynchronizedFoodLevel);
    packet.setSaturation(abilities.unsynchronizedSaturation);
    // Only the viewer should see this change. Keep it out of PlayerVitalsTracker.
    PacketSender.sendSilently(user, packet);
  }

  @Override
  void onDespawn(User user) {
    if (healthRestore != null) restoreHealth(user);
  }

  @Override
  void stop() {
    if (healthRestore != null) healthRestore.cancel(false);
    if (attacks != null) {
	    attacks.cancel(false);
    }
  }
}

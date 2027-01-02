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

package de.jpx3.intave.module.mitigate.combat;

import com.google.common.collect.MapMaker;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.ListenerPriority;
import de.jpx3.intave.packet.contract.immutable.ArmSwing;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

public final class KnockbackMitigation extends CombatMitigation<KnockbackSettings> {
  // Applied knockback takes precedence even on veto. The same wire packet can be sent again.
  private static final Set<PacketSendEvent> CLAIMED = Collections.newSetFromMap(new MapMaker().weakKeys().makeMap());
  private static final Map<User, Long> LAST_SWINGS = new MapMaker().weakKeys().makeMap();
  private final AtomicInteger pendingTarget = new AtomicInteger(-1);
  private volatile double tokens;
  private long lastRefill;

  public KnockbackMitigation(User user) {
    super(user);
  }

  @Override
  public void enable(KnockbackSettings settings) {
    pendingTarget.set(-1);
    tokens = settings.received == null ? 0 : settings.received.tokenCapacity;
    lastRefill = System.currentTimeMillis();
    super.enable(settings);
  }

  @BukkitEventSubscription(priority = EventPriority.LOWEST, ignoreCancelled = true)
  public void onAttack(EntityDamageByEntityEvent event) {
    KnockbackSettings settings = selectedConfig();
    if (settings == null || !isAttack(event) || event.getDamager() != user.player() || !(event.getEntity() instanceof Player)) {
      return;
    }
    Player target = (Player) event.getEntity();
    if (settings.applied != null && isEligibleOpponent(target)) {
      pendingTarget.set(target.getEntityId());
    }
    if (settings.received != null && settings.received.refillOnKill && target.getHealth() < event.getFinalDamage()) {
      tokens = settings.received.tokenCapacity;
    }
  }

  @OnReceive
  public void onSwing(User player, ArmSwing packet) {
    KnockbackSettings settings = selectedConfig();
    if (settings != null && settings.applied != null && settings.applied.swingWindowMillis > 0) {
      LAST_SWINGS.put(player, System.currentTimeMillis());
    }
  }

  @OnSend(priority = ListenerPriority.EARLY)
  public void onAppliedVelocity(PacketSendEvent event, MutableEntityVelocityPacket packet) {
    KnockbackSettings settings = selectedConfig();
    if (settings == null || settings.applied == null) {
      return;
    }
    User target = event.user();
    int id = target.entityId();
    if (pendingTarget.get() != id || packet.entityId() != id || CLAIMED.contains(event)
      || !pendingTarget.compareAndSet(id, -1)) {
      return;
    }
    KnockbackSettings.Applied applied = settings.applied;
    if (applied.swingWindowMillis > 0 && System.currentTimeMillis() - LAST_SWINGS.getOrDefault(target, 0L) > applied.swingWindowMillis) {
      return;
    }
    MovementMetadata movement = target.meta().movement();
    float yaw = movement.position().rotationTo(user.meta().movement().position()).yaw();
    if (MathHelper.distanceInDegrees(yaw, movement.rotationYaw()) > applied.maxYawDegrees || !settings.shouldApply()) {
      return;
    }
    CLAIMED.add(event);
    modifyKnockback(settings, packet.motion(), applied.sampleMultiplier(), applied.verticalMultiplier, "kb/apply-less");
  }

  @OnSend
  public void onReceivedVelocity(PacketSendEvent event, MutableEntityVelocityPacket packet) {
    KnockbackSettings settings = selectedConfig();
    if (settings == null || settings.received == null || event.user() != user || packet.entityId() != user.entityId() || CLAIMED.contains(event)) {
      return;
    }
    KnockbackSettings.Received received = settings.received;
    if (tokens > 0 && settings.shouldApply()) {
      Motion motion = packet.motion();
      double horizontal = received.multiplierFor(motion.horizontalLength());
      if (modifyKnockback(settings, motion, horizontal, received.verticalMultiplier, "kb/receive-more")) {
        tokens--;
      }
    }
    if (received.refillMillis > 0) {
      long now = System.currentTimeMillis();
      double gain = Math.max(0, now - lastRefill) / (double) received.refillMillis;
      tokens = Math.min(received.tokenCapacity, tokens + gain);
      lastRefill = now;
    }
  }

  private boolean modifyKnockback(KnockbackSettings settings, Motion motion, double horizontal, double vertical, String reason) {
    if ((horizontal == 1 || motion.horizontalLength() == 0) && (vertical == 1 || motion.motionY() == 0)) {
      return true;
    }
    if (!Double.isFinite(motion.motionX() * horizontal) || !Double.isFinite(motion.motionZ() * horizontal)
      || !Double.isFinite(motion.motionY() * vertical)) {
      return false;
    }
    return correct(settings, CorrectionType.KNOCKBACK_MODIFICATION, reason, () -> motion.multiply(horizontal, vertical, horizontal));
  }
}

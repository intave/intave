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

package de.jpx3.intave.module.tracker.player;

import ac.intave.samples.event.PlayerVitalsEvent;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.immutable.EntityStatusPacket;
import de.jpx3.intave.packet.contract.immutable.ExperiencePacket;
import de.jpx3.intave.packet.contract.immutable.JoinGamePacket;
import de.jpx3.intave.packet.contract.immutable.RespawnPacket;
import de.jpx3.intave.packet.contract.immutable.UpdateHealthPacket;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AbilityMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;

import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_15;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_21_2;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_8;

public final class PlayerVitalsTracker extends Module {
  private static final float INITIAL_HEALTH = (float) AttributeType.MAX_HEALTH.defaultValue();

  @OnSend
  public void sentJoinGame(User user, JoinGamePacket packet, PacketSendEvent event) {
    trackHealth(user, event, INITIAL_HEALTH);
  }

  @OnSend
  public void sentRespawn(User user, RespawnPacket packet, PacketSendEvent event) {
    // Since 1.21.2 the client skips resetPos() when it keeps entity data.
    if (user.protocolVersion() >= VER_1_21_2 && packet.isKeepMaskAvailable() && (packet.keepMask() & 2) != 0) {
      return;
    }
    trackHealth(user, event, INITIAL_HEALTH);
  }

  @OnSend
  public void sentDeathStatus(User user, EntityStatusPacket packet, PacketSendEvent event) {
    // From 1.15 onward status 3 only plays the death sound for players.
    Byte status = packet.status();
    if (status != null && status == 3 && user.protocolVersion() < VER_1_15 && packet.entityId() == user.player().getEntityId()) {
      trackHealth(user, event, 0.0F);
    }
  }

  private void trackHealth(User user, PacketSendEvent event, float health) {
    AbilityMetadata abilities = user.meta().abilities();
    abilities.unsynchronizedHealth = health;
    Modules.feedback().synchronize(user, event, () -> abilities.health = health);
  }

  @OnSend
  public void sentHealth(User user, UpdateHealthPacket packet, PacketSendEvent event) {
    if (event.isCancelled()) {
      return;
    }
    float health = packet.health();
    int foodLevel = packet.foodLevel();
    float saturation = packet.saturation();
    AbilityMetadata abilities = user.meta().abilities();
    abilities.unsynchronizedHealth = health;
    abilities.unsynchronizedFoodLevel = foodLevel;
    abilities.unsynchronizedSaturation = saturation;

    Modules.feedback().synchronize(user, event, () -> {
      if (foodLevel <= 6) {
        MovementMetadata movement = user.meta().movement();
        // 1.8 processes clicks before onLivingUpdate checks hunger for movement.
        boolean sprintingBeforeHunger = user.protocolVersion() == VER_1_8 && movement.sprintingAtAttack();
        movement.setSprinting(false);
        if (sprintingBeforeHunger) {
          movement.observeSelfSprintFlag(true);
        }
      }
      abilities.synchronizeVitals(health, foodLevel, saturation);
      emit(user);
    });
  }

  @OnSend
  public void sentExperience(User user, ExperiencePacket packet, PacketSendEvent event) {
    if (event.isCancelled()) {
      return;
    }
    float progress = packet.progress();
    int level = packet.level();
    int totalExperience = packet.totalExperience();

    Modules.feedback().synchronize(user, event, () -> {
      user.meta().abilities().synchronizeExperience(progress, level, totalExperience);
      emit(user);
    });
  }

  public void synchronizeSnapshot(User user) {
    user.tickFeedback(() -> emit(user));
  }

  private static void emit(User user) {
    AbilityMetadata abilities = user.meta().abilities();
    Modules.nayoro().emit(user, event(abilities));
  }

  static PlayerVitalsEvent event(AbilityMetadata abilities) {
    synchronized (abilities) {
      return new PlayerVitalsEvent(
        abilities.health, abilities.foodLevel, abilities.saturation,
        abilities.experienceProgress, abilities.experienceLevel,
        abilities.totalExperience,
        optionalValue(abilities.maxHealth()),
        null, null,
        optionalValue(abilities.armor()),
        optionalValue(abilities.armorToughness())
      );
    }
  }

  private static Double optionalValue(double value) {
    return Double.isFinite(value) ? value : null;
  }
}

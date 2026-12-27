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

import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.tracker.entity.EntityTracker;
import de.jpx3.intave.packet.contract.immutable.EntityEffectPacket;
import de.jpx3.intave.packet.contract.immutable.RemoveEntityEffectPacket;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.player.effect.Effect;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.user.User;
import de.jpx3.intave.player.effect.Effects;

import java.util.function.Consumer;

import static de.jpx3.intave.packet.ListenerPriority.LATER;

public final class EffectTracker extends Module {
  @OnSend(priority = LATER)
  public void sentEffect(User user, EntityEffectPacket packet, PacketSendEvent event) {
    if (event.isCancelled()) {
      return;
    }
    MinecraftKey effectType = packet.effectType();
    int amplifier = packet.effectAmplifier();
    int duration = packet.effectDuration();
    boolean ambient = packet.ambient(user.protocolVersion());
    updateEffects(user, event, packet.entityId(), effects -> effects.put(effectType, new Effect(
      amplifier, duration, ambient, user.meta().movement().currentTick()
    )));
  }

  @OnSend(priority = LATER)
  public void sentRemoveEffect(User user, RemoveEntityEffectPacket packet, PacketSendEvent event) {
    if (event.isCancelled()) {
      return;
    }
    MinecraftKey effectType = packet.effectType();
    updateEffects(user, event, packet.entityId(), effects -> effects.remove(effectType));
  }

  private void updateEffects(User user, PacketSendEvent event, int entityId, Consumer<Effects> update) {
    if (entityId == user.entityId()) {
      Modules.feedback().synchronize(user, event, () -> update.accept(user.meta().abilities().potions()));
    } else {
      EntityTracker.updateMount(user, event, entityId, mount -> update.accept(mount.attributes().potions()));
    }
  }
}

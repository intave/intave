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
import de.jpx3.intave.packet.contract.immutable.EntityEffectPacket;
import de.jpx3.intave.packet.contract.immutable.RemoveEntityEffectPacket;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.player.effect.Effect;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.user.User;
import de.jpx3.intave.player.effect.Effects;

import static de.jpx3.intave.packet.ListenerPriority.LATER;

public final class EffectTracker extends Module {
  @OnSend(priority = LATER)
  public void sentEffect(User user, EntityEffectPacket packet, PacketSendEvent event) {
    if (event.isCancelled() || packet.entityId() != user.player().getEntityId()) {
      return;
    }
    MinecraftKey effectType = packet.effectType();
    int amplifier = packet.effectAmplifier();
    int duration = packet.effectDuration();
    boolean ambient = packet.ambient(user.protocolVersion());
    Modules.feedback().synchronize(
      user, event, () -> receiveEffect(user, effectType, amplifier, duration, ambient)
    );
  }

  @OnSend(priority = LATER)
  public void sentRemoveEffect(User user, RemoveEntityEffectPacket packet, PacketSendEvent event) {
    if (event.isCancelled() || packet.entityId() != user.player().getEntityId()) {
      return;
    }
    MinecraftKey effectType = packet.effectType();
    Modules.feedback().synchronize(
      user, event, () -> {
        Effects potions = user.meta().abilities().potions();
        potions.remove(effectType);
      }
    );
  }

  private void receiveEffect(User user, MinecraftKey effectType, int effectAmplifier, int effectDuration, boolean ambient) {
    Effects potions = user.meta().abilities().potions();
    potions.put(effectType, new Effect(
      effectAmplifier, effectDuration, ambient, user.meta().movement().currentTick()
    ));
  }
}

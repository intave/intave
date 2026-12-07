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
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AbilityMetadata;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.user.meta.MovementMetadata;

import static de.jpx3.intave.packet.ListenerPriority.LAST;
import static de.jpx3.intave.packet.ListenerPriority.LATER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.share.GameStateChangeType.CHANGE_GAME_MODE;

public final class AbilityTracker extends Module {
  @OnReceive(priority = LATER, stage = BEFORE)
  public void observeClientFlight(User user, AbilityInPacket packet) {
    boolean flying = packet.requestedFlying();
    // The client has already toggled flight when it sends this request.
    user.meta().abilities().acknowledgeClientFlying(flying);
  }

  @OnReceive(priority = LATER)
  public void onAbilities(User user, AbilityInPacket packet) {
    AbilityMetadata abilityData = user.meta().abilities();
    if (!abilityData.allowFlying()) {
      return;
    }
    if (packet.requestedFlying()) {
      abilityData.setFlying(true);
    } else {
      abilityData.disabledFlying = true;
    }
  }

  @OnSend
  public void sentCamera(User user, CameraPacket packet, PacketSendEvent event) {
    if (event.isCancelled()) {
      return;
    }
    int entityId = packet.entityId();
    Modules.feedback().synchronize(user, event, () -> {
      user.meta().abilities().hasViewEntity = entityId != user.player().getEntityId();
    });
  }

  @OnSend(priority = LATER)
  public void sentAbilities(User user, AbilityOutPacket packet, PacketSendEvent event) {
    if (event.isCancelled()) {
      return;
    }
    MetadataBundle meta = user.meta();
    MovementMetadata movement = meta.movement();
    AbilityMetadata abilityData = meta.abilities();
    float flyingSpeed = packet.flyingSpeed();
    float walkingSpeed = packet.walkingSpeed();
    boolean flying = packet.flying();
    boolean allowedFlight = packet.flyingAllowed();
    Runnable confirmMaterials = abilityData.recordInfiniteMaterials(packet.instantBuild());
    boolean critical = abilityData.allowFlying() && !allowedFlight && movement.criticalTeleportRateLimiter.tryAcquire();
    if (critical) {
      if (movement.criticalFlyingDisallowStacks++ == 0) {
        movement.criticalEnterPosX = movement.verifiedLastPositionX;
        movement.criticalEnterPosY = movement.verifiedLastPositionY;
        movement.criticalEnterPosZ = movement.verifiedLastPositionZ;
      }
    }
    Modules.feedback().synchronize(user, event, () -> {
      abilityData.setWalkSpeed(walkingSpeed);
      abilityData.setFlySpeed(flyingSpeed);
      abilityData.setAllowFlying(allowedFlight);
      confirmMaterials.run();
      abilityData.acknowledgeFlying(flying);
      if (critical) {
        if (movement.criticalFlyingDisallowStacks > 0) {
          movement.criticalFlyingDisallowStacks--;
        }
        movement.criticalFlyingBlockMovementStacks = 0;
      }
    });
  }

  @OnSend(priority = LAST)
  public void sentRespawn(User user, RespawnPacket packet, PacketSendEvent event) {
    if (event.isCancelled()) {
      return;
    }
    // Respawn creates fresh abilities, including when the packet keeps entity data or changes dimension.
    AbilityMetadata abilities = user.meta().abilities();
    GameMode mode = GameMode.byId(packet.gameModeId());
    Runnable confirmMode = abilities.recordGameMode(mode);
    Modules.feedback().synchronize(user, event, () -> {
      abilities.setFlySpeed(0.05F);
      confirmMode.run();
    });
  }

  @OnSend
  public void outgoingPositionUpdate(User user, PlayerTeleportPacket packet) {
    user.meta().movement().recordTeleportDuringFlightRevocation();
  }

  @OnSend
  public void outgoingGameModeUpdate(User user, GameStateChangePacket packet, PacketSendEvent event) {
    if (event.isCancelled() || packet.gameStateChangeType() != CHANGE_GAME_MODE) {
      return;
    }
    GameMode gameMode = GameMode.byId((int) (packet.value() + 0.5F));
    AbilityMetadata abilityData = user.meta().abilities();
    Runnable confirmMode = abilityData.recordGameMode(gameMode);
    Modules.feedback().synchronize(user, event, confirmMode::run);
  }
}

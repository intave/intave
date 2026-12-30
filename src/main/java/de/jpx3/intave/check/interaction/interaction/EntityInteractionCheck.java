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

package de.jpx3.intave.check.interaction.interaction;

import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.check.PlayerCheckPart;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.HitboxSize;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;

import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.version.ProtocolVersions.*;

public final class EntityInteractionCheck extends PlayerCheckPart<Interaction> {
  private static final HitboxSize STANDING = HitboxSize.playerDefault();
  private static final double EPSILON = 1.0E-4;

  private boolean tickStarted;
  private Entity target;
  private RawVector3d cursor;

  public EntityInteractionCheck(User user, Interaction parentCheck) {
    super(user, parentCheck);
  }

  @OnSend
  public void login(JoinGamePacket packet) {
    clear(false);
  }

  @OnSend
  public void respawn(RespawnPacket packet) {
    clear(false);
  }

  @OnReceive(stage = BEFORE)
  public void configure(ConfigurationAckPacket packet) {
    clear(false);
  }

  @OnReceive(stage = BEFORE)
  public void endTick(ClientTickEndPacket packet) {
    clear(true);
  }

  private void clear(boolean started) {
    tickStarted = started;
    target = null;
    cursor = null;
  }

  @OnReceive
  public void interact(User user, EntityInteraction packet, Cancellable cancellable) {
    if (packet.action() != EntityUseAction.INTERACT_AT || user.protocolVersion() < VER_1_8
      || user.protocolVersion() > VER_26_4_1 || user.trustFactor() == TrustFactor.BYPASS) return;
    RawVector3d hit = packet.hitPosition();
    if (hit == null) return;
    if (!Double.isFinite(hit.x()) || !Double.isFinite(hit.y()) || !Double.isFinite(hit.z())) {
      reject(user, cancellable, packet.entityId(), hit, "non-finite cursor");
      return;
    }

    Entity entity = user.meta().connection().clientEntityById(packet.entityId());
    if (entity == null || !entity.hasTypeData() || !entity.clientSynchronized || !entity.isEntityAlive()
      || user.isDead() || user.isDeadOnServer()
      || user.meta().abilities().ignoringMovementPackets()) return;

    if (entity.isPlayer && outsidePlayer(user, entity, hit)) {
      reject(user, cancellable, packet.entityId(), hit, "outside player hitbox");
      return;
    }

    // Only explicit client tick boundaries distinguish a second hand from an idle tick.
    if (!tickStarted || user.protocolVersion() < VER_1_21_2) return;
    if (entity == target && (Math.abs(cursor.x() - hit.x()) > EPSILON
      || Math.abs(cursor.y() - hit.y()) > EPSILON || Math.abs(cursor.z() - hit.z()) > EPSILON)) {
      reject(user, cancellable, packet.entityId(), hit, "cursor changed from " + cursor);
      return;
    }
    target = entity;
    cursor = hit;
  }

  private boolean outsidePlayer(User user, Entity entity, RawVector3d hit) {
    // The pick can predate a pose or hotbar change. Items with custom ranges can expand the pick box.
    if (user.protocolVersion() >= VER_1_21_11 && (user.meta().inventory().pastSlotSwitch == 0
      || !user.meta().inventory().playerInventory().hasStandardAttackRange())) return false;
    float scale = entity.interactionScale();
    double margin = EPSILON + (user.protocolVersion() < VER_1_9 ? 0.1 : 0);
    // The packed vector rounds each component using the scale of its largest axis.
    if (user.protocolVersion() >= VER_26_1_1) margin += Math.ceil(STANDING.height() * scale) / 32766.0;
    double halfWidth = STANDING.width() * scale * 0.5 + margin;
    return Math.abs(hit.x()) > halfWidth || Math.abs(hit.z()) > halfWidth
      || hit.y() < -margin || hit.y() > STANDING.height() * scale + margin;
  }

  private void reject(User user, Cancellable cancellable, int entityId, RawVector3d hit, String reason) {
    Correction correction = Correction.builderFor(Interaction.class)
      .withType(CorrectionType.PACKET_CANCELLATION)
      .withReason("entity_cursor")
      .withDetails(reason + " at " + hit)
      .build();
    Modules.correctionProcessor().apply(user, correction, () -> cancellable.setCancelled(true));
    Modules.violationProcessor().processViolation(Violation.builderFor(Interaction.class)
      .forUser(user)
      .withCustomThreshold("applicable-thresholds.entity-cursor")
      .withTranslatedMessage("violation.interaction")
      .withDetails(reason + " at " + hit)
      .addGranular("type", "entity cursor")
      .addGranular("target", Integer.toString(entityId))
      .withVL(5)
      .build());
  }
}

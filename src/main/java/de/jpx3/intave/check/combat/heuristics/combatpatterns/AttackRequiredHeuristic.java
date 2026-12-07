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

package de.jpx3.intave.check.combat.heuristics.combatpatterns;

import de.jpx3.intave.check.combat.Heuristics;
import de.jpx3.intave.check.combat.heuristics.ClassicHeuristic;
import de.jpx3.intave.check.combat.heuristics.HeuristicsClassicType;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AttackMetadata;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.world.raytrace.Raytracing;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;

import static de.jpx3.intave.check.movement.physics.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerPriority.LATER;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.share.EntityUseAction.ATTACK;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_21_11;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_8;
import static de.jpx3.intave.world.raytrace.EntityRaytraceBlockConstraint.ACCEPT_BLOCKS;

public final class AttackRequiredHeuristic extends ClassicHeuristic<AttackRequiredHeuristic.AttackRequiredMeta> {
  public AttackRequiredHeuristic(Heuristics parentCheck) {
    super(parentCheck, HeuristicsClassicType.ATTACK_REQUIRED, AttackRequiredMeta.class);
  }

  @OnReceive(priority = LATER, stage = BEFORE)
  public void receiveSwing(User user, ArmAnimationPacket packet) {
    if (packet.hand() == PlayerHand.OFF_HAND) return;
    AttackRequiredMeta meta = metaOf(user);
    meta.didSwing = true;
    if (!user.meta().protocol().sendsClientTickEnd() || meta.didAttack || meta.otherAction) return;

    // The client picks before its movement packet and before remote entities interpolate.
    Entity target = user.meta().attack().lastAttackedEntity();
    meta.swingTarget = null;
    if (target == null || !target.clientSynchronized || user.meta().attack().inBreakProcess) return;
    // An item-specific minimum or maximum range can turn an entity pick into a plain swing.
    if (user.protocolVersion() >= VER_1_21_11 && !user.meta().inventory().playerInventory().hasStandardAttackRange()) return;
    meta.swingTarget = target;
    meta.swingHitbox = target.boundingBox();
    meta.swingOrigin = user.meta().movement().position();
    meta.swingReach = Raytracing.reachDistanceOf(user);
  }

  @OnReceive(priority = LATER, stage = BEFORE)
  public void receiveAttack(User user, EntityUsePacket packet) {
    if (packet.action() == ATTACK) {
      metaOf(user).didAttack = true;
    } else {
      metaOf(user).otherAction = true;
    }
  }

  @OnReceive(stage = BEFORE)
  public void receiveItemUse(User user, BlockInteractionPacket packet) {
    metaOf(user).otherAction = true;
  }

  @OnReceive(stage = BEFORE)
  public void receiveDigAction(User user, BlockDigPacket packet) {
    metaOf(user).otherAction = true;
  }

  @OnReceive(priority = LATER)
  public void receiveSlotSwitch(User user, HeldItemSlotPacket packet) {
    int slot = packet.slot();
    if (slot >= 0 && slot < 9 && !user.meta().inventory().playerInventory().isKnownEmpty(slot)) {
      metaOf(user).ticksSinceFishingRodItemSwitch = 0;
    }
  }

  @OnReceive(stage = AFTER, priority = EARLY)
  public void receiveMovement(User user, OncePerTick packet) {
    if (!user.meta().movement().countsAsClientTick(packet)) return;
    AttackRequiredMeta meta = metaOf(user);
    try {
      boolean tickEnd = packet instanceof ClientTickEndPacket;
      if (user.protocolVersion() == VER_1_8 || tickEnd) {
        evaluateTick(user, meta, tickEnd);
      }
    } finally {
      meta.ticksSinceFishingRodItemSwitch++;
      meta.expectedAttack = false;
      meta.didAttack = false;
      meta.didSwing = false;
      meta.otherAction = false;
      meta.swingTarget = null;
      meta.swingHitbox = null;
      meta.swingOrigin = null;
    }
  }

  private void evaluateTick(User user, AttackRequiredMeta meta, boolean tickEnd) {
    if (!meta.didSwing || user.meta().movement().ticksPast(TELEPORT) < 5) return;
    AttackMetadata attack = user.meta().attack();
    Entity entity = attack.lastAttackedEntity();
    if (entity == null || !entity.clientSynchronized || entity.fakeDead || entity.dead) return;
    if (meta.didAttack) {
      if (meta.vl > 0) meta.vl--;
      return;
    }
    if (meta.ticksSinceFishingRodItemSwitch < 5) return;
    if (tickEnd) {
      if (meta.otherAction || meta.swingTarget != entity) return;
      MovementMetadata movement = user.meta().movement();
      double distance = Raytracing.entityRaytrace(user.player(), meta.swingHitbox, 0,
        meta.swingOrigin.getX(), meta.swingOrigin.getY(), meta.swingOrigin.getZ(),
        movement.rotationYaw, movement.rotationPitch, 0, ACCEPT_BLOCKS, meta.swingReach).reach();
      if (distance > meta.swingReach - 0.005F) return;
    } else if (!legacyCursorUponEntity(user, entity)) {
      return;
    }
    long now = System.currentTimeMillis();
    long timeToLastFlag = now - meta.lastFlag;
    if (timeToLastFlag < 20_000 && timeToLastFlag > 1500) {
      int vl = (meta.vl += 200) / 200;
      if (vl >= 2) flag(user, "missed attack packet", "vl: " + vl);
    }
    meta.lastFlag = now;
  }

  private boolean legacyCursorUponEntity(User user, Entity entity) {
    Player player = user.player();
    MovementMetadata movement = user.meta().movement();
    double reach = (player.getGameMode() == GameMode.CREATIVE ? 5.0F : 3.0F) - 0.005F;
    // The 1.8 mouse-delay fix changes which yaw the client used when picking.
    return Raytracing.blockConstraintEntityRaytrace(player, entity, true,
      movement.lastPositionX, movement.lastPositionY, movement.lastPositionZ,
      movement.rotationYaw % 360, movement.rotationPitch, 0.05F).reach() <= reach
      && Raytracing.blockConstraintEntityRaytrace(player, entity, true,
        movement.lastPositionX, movement.lastPositionY, movement.lastPositionZ,
        movement.lastRotationYaw % 360, movement.rotationPitch, 0.05F).reach() <= reach;
  }

  public static final class AttackRequiredMeta extends CheckCustomMetadata {
    public boolean expectedAttack;
    public boolean didAttack, didSwing;
    private boolean otherAction;
    private Entity swingTarget;
    private BoundingBox swingHitbox;
    private Position swingOrigin;
    private double swingReach;
    public long lastFlag;
    public int vl;
    public int ticksSinceFishingRodItemSwitch;
  }
}

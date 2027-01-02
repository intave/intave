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

package de.jpx3.intave.check.combat.killaura.rotation;

import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.check.combat.killaura.ClassicHeuristic;
import de.jpx3.intave.check.combat.killaura.HeuristicsClassicType;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.ArmSwing;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.contract.immutable.UseItemOnPacket;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.ClientMath;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AttackMetadata;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.world.raytrace.EntityRaytraceBlockConstraint;
import de.jpx3.intave.world.raytrace.Raytrace;
import de.jpx3.intave.world.raytrace.Raytracing;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockPlaceEvent;

import java.util.concurrent.atomic.AtomicLong;

import static de.jpx3.intave.check.movement.environment.MoveMetric.BLOCK_PLACEMENT;
import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerPriority.LATER;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.share.EntityUseAction.ATTACK;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_3;

public final class RotationSnapHeuristic extends ClassicHeuristic<RotationSnapHeuristic.RotationSnapHeuristicMeta> {
  // Defines how long after a block place, arm swing or attack the VL for mitigations should be increased. 
  private static final long VL_BOOST_MODIFIER_TIME = (1000 / 20) * 3; // Set to 3 ticks. (150ms)

  public RotationSnapHeuristic(Killaura parentCheck) {
    super(parentCheck, HeuristicsClassicType.ROTATION_SNAP, RotationSnapHeuristicMeta.class);
  }

  @OnReceive(priority = LATER, stage = BEFORE)
  public void receiveBlockUse(User user, UseItemOnPacket packet, PacketReceiveEvent event) {
    // From 26.3 the client sends Punch only for attack input.
    if (user.protocolVersion() >= VER_26_3 || packet.isDirectItemUseRequest() || !packet.hasDirection()) {
      return;
    }
    RotationSnapHeuristicMeta meta = metaOf(user);
    meta.blockUseNumber = event.incomingPacketNumber();
    meta.blockUseHand = packet.hand();
  }

  @OnReceive(priority = LATER, stage = BEFORE)
  public void receiveSwingPacket(User user, ArmSwing packet, PacketReceiveEvent event) {
    RotationSnapHeuristicMeta meta = metaOf(user);
    PlayerHand hand = user.protocolVersion() < VER_1_9 ? PlayerHand.MAIN_HAND : packet.hand();
    if (meta.blockUseNumber != 0 && event.incomingPacketNumber() == meta.blockUseNumber + 1
      && hand == meta.blockUseHand) {
      return;
    }
    // Holding attack on a block swings every tick. Entity attacks have their own timestamp.
    if (hand == PlayerHand.MAIN_HAND && user.meta().attack().inBreakProcess) {
      return;
    }
    meta.lastSwing = System.currentTimeMillis();
  }

  @BukkitEventSubscription
  public void on(BlockPlaceEvent place) {
    Player player = place.getPlayer();
    User user = userOf(player);
    RotationSnapHeuristicMeta meta = metaOf(user);
    meta.lastBlockPlace.set(System.currentTimeMillis());
  }

  @OnReceive(priority = LATER, stage = BEFORE)
  public void receiveAttackPacket(User user, EntityInteraction packet) {
    if (packet.action() == ATTACK) {
      metaOf(user).lastAttack = System.currentTimeMillis();
    }
  }

  private double keysToRotation(int strafe, int forward) {
    return Math.toDegrees(Math.atan2(strafe, forward)) - 90;
  }

  public static double computeYawMotion(float lastRotationYaw, float rotationYaw) {
    return Math.abs(lastRotationYaw - rotationYaw);
  }

  public static boolean isRotationSnapDetected(
    double previousYawMotion, double lastYawMotion, double currentYawMotion,
    boolean recentSwingOrAttack, int rotationPacketCounter, int ticksPastTeleport
  ) {
    boolean isSuspicious = previousYawMotion < 9 && lastYawMotion > 40 && currentYawMotion < 9;
    return isSuspicious && recentSwingOrAttack && rotationPacketCounter > 10 && ticksPastTeleport > 7;
  }

  private double floorModDouble(double x, double y) {
    return (x - Math.floor(x / y) * y);
  }

  @OnReceive(stage = AFTER, priority = EARLY)
  public void receiveMovementPacket(User user, PlayerMovement packet) {
    MovementMetadata movementData = user.meta().movement();
    MovementMetadata.IgnoredMovement reason = movementData.ignoredMovement(packet);
    if (reason == MovementMetadata.IgnoredMovement.SERVER_ROTATION) {
      // The client immediately echoes a server turn. Start the next comparison at that new view.
      prepareNextTick(metaOf(user), 0, user);
      return;
    }
    if (reason != null || packet.isVehicleMove()) return;
    RotationSnapHeuristicMeta meta = metaOf(user);
    if (packet.hasRotation()) meta.rotationPacketCounter++;
    if (movementData.isRiderLook(packet)) return;

    if (movementData.ticksPast(TELEPORT) == 0) {
      return;
    }

    if (movementData.offsetMotionX() != 0 && movementData.offsetMotionZ() != 0) {
      meta.internalViolation -= 0.01f;
      if (meta.internalViolation < 0)
        meta.internalViolation = 0;
    }

    double yawMotion = computeYawMotion(movementData.lastRotationYaw, movementData.rotationYaw);
    AttackMetadata attackData = user.meta().attack();

    if ((yawMotion > 40 && meta.yawMotions[1] < 9) || (yawMotion > 25 && meta.yawMotions[1] == 0)) {
      if (meta.lastKeyStrafe != movementData.keyStrafe || meta.lastKeyForward != movementData.keyForward) {
        double directionLast = movementData.rotationYaw + keysToRotation(meta.lastKeyStrafe, meta.lastKeyForward);
        double direction = movementData.lastRotationYaw + keysToRotation(movementData.keyStrafe, movementData.keyForward);

        direction = floorModDouble(direction, 360);
        directionLast = floorModDouble(directionLast, 360);

//      String key = resolveKeysFromInput(movementData.keyForward, movementData.keyStrafe);
//      String lastKey = resolveKeysFromInput(meta.lastKeyForward, meta.lastKeyStrafe);
        boolean silentMovement = (int) (ClientMath.wrapAngleTo180_double(directionLast - direction) / 45d) == 0;
        if (movementData.keyForward != meta.lastKeyForward || movementData.keyStrafe != meta.lastKeyStrafe) {
          if (silentMovement && (movementData.keyForward != 0 || movementData.keyStrafe != 0) && (meta.lastKeyForward != 0 || meta.lastKeyStrafe != 0)) {
            meta.silentMovements[0] = KeyStates.SILENTMOVE;
          } else {
            meta.silentMovements[0] = KeyStates.CHANGED;
          }
        }
      }

      Tick tick = new Tick(
        meta.lastLastPosX, meta.lastLastPosY, meta.lastLastPosZ,
        movementData.lastRotationYaw, movementData.lastRotationPitch
      );
      meta.movementAtTick[0] = tick;
    }

    boolean isSuspicious = (meta.yawMotions[1] == 0 && meta.yawMotions[0] > 25 && yawMotion < 9);
    boolean liteFlag = isSuspicious && meta.silentMovements[1] == KeyStates.SILENTMOVE && meta.rotationPacketCounter > 10 && movementData.ticksPast(TELEPORT) > 7;

    boolean snapDetected = isRotationSnapDetected(
      meta.yawMotions[1], meta.yawMotions[0], yawMotion,
      wasRecent(meta.lastSwing) || wasRecent(meta.lastAttack),
      meta.rotationPacketCounter,
      movementData.ticksPast(TELEPORT)
    );

    if (snapDetected) {
      double valueOfSnap = meta.yawMotions[0];
      String details = "yaw: ["
        + MathHelper.formatDouble(meta.yawMotions[1], 2)
        + "/" + MathHelper.formatDouble(meta.yawMotions[0], 2)
        + "/" + MathHelper.formatDouble(yawMotion, 2) + "]";

      if (meta.silentMovements[1] == KeyStates.SILENTMOVE) {
        details += ", movement: silent";
      } else if (meta.silentMovements[1] == KeyStates.CHANGED) {
        details += ", movement: changed";
      }

      boolean changedLookToEntity = false;
      if (attackData.lastAttackedEntity() != null && attackData.lastAttackedEntity().positionHistory.size() > 2) {
        Entity entity = attackData.lastAttackedEntity();

        Tick tick = meta.movementAtTick[1];
        Entity.EntityPositionContext lastEntityPosition = entity.lastPosition;

        if (lastEntityPosition != null && tick != null) {
          BoundingBox lastBoundingBox = Entity.entityBoundingBoxFrom(lastEntityPosition, entity);
          Raytrace last = Raytracing.entityRaytrace(
            user,
            lastBoundingBox,
            0,
            tick.posX, tick.posY, tick.posZ,
            tick.yaw, tick.pitch,
            0.1f,
            EntityRaytraceBlockConstraint.IGNORE_BLOCKS
          );

          Raytrace raytrace = Raytracing.entityRaytrace(
            user,
            entity.boundingBox(),
            0,
            movementData.lastPositionX, movementData.lastPositionY, movementData.lastPositionZ,
            movementData.lastRotationYaw, movementData.lastRotationPitch,
            0.1f,
            EntityRaytraceBlockConstraint.IGNORE_BLOCKS
          );

          changedLookToEntity = last.missed() != raytrace.missed();
          if (changedLookToEntity) {
            details += ", look changed to entity";
          }
        }
      }

      double vl = calculateViolation(valueOfSnap, changedLookToEntity, user, liteFlag);
      liteFlag = false;

      handleConfidence(user, (int) vl, "violation.snapped", details);
    }

    // Turning while changing strafe keys also happens during ordinary movement.
    // Use the same placement window as AngleSnap, with the Bukkit event as a fallback.
    if (liteFlag && (movementData.ticksPast(BLOCK_PLACEMENT) < 20 || wasRecent(meta.lastBlockPlace.get()))) {
      String details = "yaw: " + MathHelper.formatDouble(meta.yawMotions[0], 2);
      int addedViolationLevel = 30;
      handleConfidence(user, addedViolationLevel, "violation.scaffoldSnap", details);
    }

    prepareNextTick(meta, yawMotion, user);
  }

  private void handleConfidence(User user, int violationToAdd, String messageKey, String details) {
    RotationSnapHeuristicMeta meta = metaOf(user);

    meta.internalViolation += violationToAdd;

    if (meta.internalViolation >= 30) {
      meta.internalViolation -= 30;

      if (user.protocolVersion() > 47) {
        details += ", protocol: " + user.protocolVersion();
      }

      flag(user, messageKey, details);
    } else if (meta.internalViolation > 5) {
      // flag(user, message, details + ", debug");
    }
  }

  private double calculateViolation(double valueOfSnap, boolean changedLookToEntity, User user, boolean liteFlag) {
    RotationSnapHeuristicMeta meta = metaOf(user);
    double vl = 7;
    if (valueOfSnap > 360) {
      vl = 120;
    } else if (valueOfSnap > 178) {
      vl = 50;
    } else if (valueOfSnap > 90) {
      vl = 20;
    } else if (valueOfSnap > 50) {
      vl = 10;
    }
    if (wasRecent(meta.lastBlockPlace.get())) {
      vl *= 1.5;
    }
    if (changedLookToEntity) {
      vl *= 2;
    }
    if (meta.silentMovements[1] == KeyStates.SILENTMOVE) {
      vl *= 3;
    } else if (meta.silentMovements[1] == KeyStates.CHANGED) {
      vl *= 1.7;
    }
    if (liteFlag) {
      vl += 10;
    }
    // added the division because there are false flaggs when a player has less than 20 fps
    vl /= 3;
    if (vl > 160 && valueOfSnap < 360) {
      vl = 160;
    }
    return vl;
  }

  private boolean wasRecent(long milliseconds) {
    return System.currentTimeMillis() - milliseconds < VL_BOOST_MODIFIER_TIME;
  }

  private void prepareNextTick(RotationSnapHeuristicMeta meta, double yawMotion, User user) {
    MovementMetadata movementData = user.meta().movement();
    meta.lastKeyForward = movementData.keyForward;
    meta.lastKeyStrafe = movementData.keyStrafe;

    meta.lastLastPosX = movementData.lastPositionX;
    meta.lastLastPosY = movementData.lastPositionY;
    meta.lastLastPosZ = movementData.lastPositionZ;

    meta.yawMotions[1] = meta.yawMotions[0];
    meta.yawMotions[0] = yawMotion;

    meta.silentMovements[1] = meta.silentMovements[0];
    meta.silentMovements[0] = KeyStates.NONE;

    meta.movementAtTick[1] = meta.movementAtTick[0];
    meta.movementAtTick[0] = null;
  }

  enum KeyStates {
    NONE, CHANGED, SILENTMOVE
  }

  public static final class RotationSnapHeuristicMeta extends CheckCustomMetadata {
    //    Map<Integer, Po> entityPositions = new HashMap<>();
    private final Tick[] movementAtTick = new Tick[2];
    private final double[] yawMotions = new double[2];
    private final KeyStates[] silentMovements = new KeyStates[2];
    double lastLastPosX, lastLastPosY, lastLastPosZ;
    private float internalViolation;
    private int lastKeyForward;
    private int lastKeyStrafe;
    // used to disable the check on startup
    private int rotationPacketCounter;
    private long blockUseNumber;
    private PlayerHand blockUseHand;
    private long lastSwing;
    private long lastAttack;

    // AtomicLong is being used because it gets set in a Bukkit thread.
    private AtomicLong lastBlockPlace = new AtomicLong();
  }

  static class Tick {
    double posX, posY, posZ;
    float yaw, pitch;

    public Tick(double posX, double posY, double posZ, float yaw, float pitch) {
      this.posX = posX;
      this.posY = posY;
      this.posZ = posZ;

      this.yaw = yaw;
      this.pitch = pitch;
    }
  }
}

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

package de.jpx3.intave.module.dispatch;

import de.jpx3.intave.IntaveControl;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.accessbackend.player.PlayerAccessor;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.special.BedWakeupPositionSearch;
import de.jpx3.intave.block.tick.piston.PistonMovement;
import de.jpx3.intave.block.tick.piston.PistonTick;
import de.jpx3.intave.block.variant.BlockVariant;
import de.jpx3.intave.check.CheckService;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.update.SetOrAddMotion;
import de.jpx3.intave.check.movement.update.PistonActionUpdate;
import de.jpx3.intave.check.movement.update.ShulkerBoxActionUpdate;
import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.math.Hypot;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionContext;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.feedback.FeedbackOptions;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.module.test.PhysicsTestRecorder;
import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.module.test.record.TickRange;
import de.jpx3.intave.module.test.record.action.PistonAction;
import de.jpx3.intave.module.test.record.action.PistonSlimeAction;
import de.jpx3.intave.module.test.record.action.ShulkerBoxAction;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.CamelEntity;
import de.jpx3.intave.module.tracker.entity.Mountable;
import de.jpx3.intave.module.tracker.entity.StriderEntity;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.contract.immutable.AddEntityMotionPacket;
import de.jpx3.intave.packet.contract.immutable.ExplosionPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.player.ActionBar;
import de.jpx3.intave.player.FaultKicks;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.*;
import de.jpx3.intave.user.meta.MovementMetadata.IgnoredMovement;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.world.border.WorldBorder;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.UnaryOperator;

import static de.jpx3.intave.IntaveControl.DEBUG_MOVEMENT_IGNORE;
import static de.jpx3.intave.check.movement.environment.MoveMetric.*;
import static de.jpx3.intave.math.MathHelper.formatDouble;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static de.jpx3.intave.packet.ListenerPriority.*;
import static de.jpx3.intave.packet.ListenerStage.*;
import static de.jpx3.intave.user.MessageChannel.DEBUG_TELEPORT;
import static de.jpx3.intave.version.ProtocolVersions.*;

public final class MovementDispatcher extends Module {
  private static final Correction SNEAK_TOGGLE = Correction.builderFor(Movement.class)
    .withType(CorrectionType.PACKET_CANCELLATION)
    .withReason("sneak_toggle")
    .build();

  private static final Correction GROUND_STATE = Correction.builderFor(Movement.class)
    .withType(CorrectionType.PACKET_MODIFICATION)
    .withReason("ground_state")
    .build();

  private static final Correction LIMIT_VELOCITY = Correction.builderFor(Movement.class)
    .withType(CorrectionType.VELOCITY_MODIFICATION)
    .withReason("velocity_buffer")
    .build();

  private static final Correction DROP_VELOCITY = Correction.builderFor(Movement.class)
    .withType(CorrectionType.PACKET_CANCELLATION)
    .withReason("velocity_buffer")
    .build();

  private static final double GROUND_CONTACT_TOLERANCE = 1.0E-4;
  private static final double PISTON_SYNC_DISTANCE = 8;
  // A sticky retraction can start a twelve-block chain two cells from the base.
  private static final double MAX_PISTON_DISTANCE = PISTON_SYNC_DISTANCE + 13;
  private final PistonSnapshotCache pistonSnapshots = new PistonSnapshotCache();

	private Movement physicsCheck;
  private TeleportController teleportController;
  private Interaction interactionRaytraceCheck;
  private Timer timerCheck;

  @BukkitEventSubscription(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void capturePistonExtension(BlockPistonExtendEvent event) {
    if (event.isCancelled()) return;
    pistonSnapshots.capture(event.getBlock(), event.getBlocks(), true);
  }

  @BukkitEventSubscription(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void capturePistonRetraction(BlockPistonRetractEvent event) {
    if (event.isCancelled()) return;
    pistonSnapshots.capture(event.getBlock(), event.getBlocks(), false);
  }

  @Override
  public void enable() {
    CheckService checks = plugin.checks();
    this.physicsCheck = checks.searchCheck(Movement.class);
    this.interactionRaytraceCheck = checks.searchCheck(Interaction.class);
    this.timerCheck = checks.searchCheck(Timer.class);
    this.teleportController = new TeleportController();
    Modules.linker().packetPerfect().linkSubscriptionsIn(teleportController);
  }

  @BukkitEventSubscription(
    priority = EventPriority.MONITOR
  )
  public void receiveExternalTeleport(PlayerTeleportEvent event) {
    Player player = event.getPlayer();
    User user = UserRepository.userOf(player);
    MovementMetadata movementData = user.meta().movement();
    movementData.artificialFallDistance = 0;
  }

  @BukkitEventSubscription
  public void worldChange(PlayerChangedWorldEvent worldChange) {
    Player player = worldChange.getPlayer();
    User user = UserRepository.userOf(player);
    MetadataBundle meta = user.meta();
    MovementMetadata movementData = meta.movement();
    movementData.dismountRidingEntity();
  }

  @BukkitEventSubscription
  public void receiveRespawn(PlayerRespawnEvent event) {
    Player player = event.getPlayer();
    User user = UserRepository.userOf(player);
    MetadataBundle meta = user.meta();
    ConnectionMetadata connection = meta.connection();
    MovementMetadata movementData = meta.movement();
    movementData.artificialFallDistance = 0;
    movementData.dismountRidingEntity();
    connection.lastRespawn = System.currentTimeMillis();
  }

  @BukkitEventSubscription
  public void receiveWorldChange(PlayerChangedWorldEvent event) {
    Player player = event.getPlayer();
    User user = UserRepository.userOf(player);
    user.blockCache().invalidateAll();
    user.refreshSprintState();
  }

  @BukkitEventSubscription
  public void receiveVehicleMove(PlayerMoveEvent event) {
    Player player = event.getPlayer();
    User user = UserRepository.userOf(player);
    MetadataBundle meta = user.meta();
    MovementMetadata movementData = meta.movement();
    if (!movementData.isInVehicle()) {
      return;
    }
    Location location = event.getTo();
    if (meta.protocol().supportsVehicleMovePackets()) {
      return;
    }
    movementData.lastPositionX = movementData.positionX;
    movementData.lastPositionY = movementData.positionY;
    movementData.lastPositionZ = movementData.positionZ;
    movementData.positionX = location.getX();
    movementData.positionY = location.getY();
    movementData.positionZ = location.getZ();
    movementData.lastRotationYaw = movementData.rotationYaw;
    movementData.lastRotationPitch = movementData.rotationPitch;
    movementData.rotationYaw = location.getYaw();
//    movementData.rotationPitch = location.getPitch();
  }

  @OnSend(stage = AFTER, priority = LATER)
  public void sentJoinGame(User user, JoinGamePacket packet) {
    user.meta().connection().playerEntityId = packet.entityId();
    user.meta().movement().sentDimension = dimensionOf(packet);
    user.meta().connection().clearMovementColliders();
  }

  private String dimensionOf(DimensionChange packet) {
    return packet.isWorldKeyAvailable() ? packet.worldKey().fullKey() : Integer.toString(packet.legacyDimensionId());
  }

  @OnSend(stage = AFTER, priority = LATER)
  public void sentRespawn(User user, RespawnPacket packet, PacketSendEvent event) {
    if (event.isCancelled()) {
      return;
    }
    MetadataBundle meta = user.meta();
    MovementMetadata movement = meta.movement();
    String dimension = dimensionOf(packet);
    boolean newLevel = !dimension.equals(movement.sentDimension);
    movement.sentDimension = dimension;
    if (newLevel) {
      movement.sentRaining = false;
      meta.connection().clearMovementColliders();
    }
    boolean keepEntityData = !packet.isKeepMaskAvailable() || (packet.keepMask() & 2) != 0;
    movement.replaceRecoveryWithExternalTeleport();
    movement.discardPendingVelocity();
    ViolationMetadata violationLevelData = meta.violationLevel();
    violationLevelData.physicsVelocityVL = 0;
    violationLevelData.physicsVL = Math.max(0, violationLevelData.physicsVL - 10);

    Modules.feedback().synchronize(user, event, () -> {
      if (newLevel) applyRain(user, false);
      meta.attack().attackCooldown().respawn(user.protocolVersion());
      meta.connection().entityPistons.reset(meta.connection().clientEntities());
      movement.tickAmbiguousUpdates.removeIf(update -> update instanceof PistonActionUpdate);
      movement.setPistonSlimeMovements(Collections.emptyList());
      movement.pistonTick = PistonTick.EMPTY;
      movement.pistonMotionToleranceRemaining = 0;
      movement.pistonHorizontalAllowance = 0;
      movement.pistonVerticalAllowance = 0;
      movement.pistonCollisionArea = null;
      movement.acknowledgedRespawns++;
      if (user.protocolVersion() < VER_1_21_2) {
        meta.connection().noteDismount(user.entityId());
        movement.dismountRidingEntity("Respawn", false);
      }
      movement.lastPositionUpdate = 0;
      movement.resetPositionReport();
      movement.sneaking = false;
      movement.sleepingBedPosition = null;
      movement.setRiptideSpin(null);
      if (!keepEntityData) {
        movement.autoSpinAttack = false;
        if (movement.pose() == Pose.SPIN_ATTACK) movement.setPose(Pose.STANDING);
      }
      movement.setSprinting(false);
      movement.setSwimming(false);
      if (user.protocolVersion() >= VER_1_16) {
        user.refreshSprintState();
      }
      Synchronizer.synchronize(user, meta.inventory()::releaseItemNextTick);
      movement.baseMotionX = 0;
      movement.baseMotionY = 0;
      movement.baseMotionZ = 0;
      movement.clearPostTickMotionCandidates();
      user.blockCache().invalidateAll();
      meta.abilities().potions().clear();
    });
  }

  @OnSend(stage = AFTER)
  public void sentRotation(User user, ClientboundPlayerRotationPacket packet, PacketSendEvent event) {
    // Both feedback markers and the turn are handled together on the client thread.
    MovementMetadata movement = user.meta().movement();
    Modules.feedback().doubleSynchronize(user, event,
      () -> movement.expectedServerRotation = packet,
      () -> movement.expectedServerRotation = null);
  }

  @OnReceive(stage = BEFORE, priority = FIRST)
  public void classifyMovement(User user, PlayerMovement packet, PacketReceiveEvent event) {
    MovementMetadata movement = user.meta().movement();
    ClientboundPlayerRotationPacket expectedRotation = movement.expectedServerRotation;
    movement.expectedServerRotation = null;
    movement.beginMovementPacket();
    if (movement.movementCheckFailed) {
      movement.ignoreMovement(packet, IgnoredMovement.CANCEL);
      return;
    }
    if (event.isCancelled()) {
      movement.ignoreMovement(packet, IgnoredMovement.FORWARD);
      return;
    }
    if (user.isDead()) {
      movement.ignoreMovement(packet, user.isDeadOnServer() ? IgnoredMovement.FORWARD : IgnoredMovement.CANCEL);
      return;
    }
    Position position = packet.position();
    Rotation rotation = packet.rotation();
    boolean invalidPosition = position != null && (!Double.isFinite(position.getX())
      || !Double.isFinite(position.getY()) || !Double.isFinite(position.getZ()));
    boolean invalidRotation = rotation != null && (!Float.isFinite(rotation.yaw()) || !Float.isFinite(rotation.pitch()));
    if (FaultKicks.POSITION_FAULTS && (invalidPosition || invalidRotation)) {
      user.kick("NaN/infinite in server-bound movement packet");
      movement.ignoreMovement(packet, IgnoredMovement.CANCEL);
      return;
    }

    movement.recoverPendingTeleport();
    if (movement.expectedPassengerPosition != null) {
      if (teleportController.isPassengerPositionReply(user, packet, event.incomingPacketNumber())) {
        movement.ignoreMovement(packet, IgnoredMovement.PASSENGER_POSITION);
        return;
      }
      movement.expectedPassengerPosition = null;
    }
    if (packet.isVehicleMove() && movement.inRecovery && teleportController.confirmVehicleCorrection(user, position, rotation)) {
      movement.finishMovementPacket();
      movement.ignoreMovement(packet, teleportController.forwardMovementPackets(user) ? IgnoredMovement.FORWARD : IgnoredMovement.CANCEL);
      return;
    }
    boolean positionLook = !packet.isVehicleMove() && position != null && rotation != null;
    if (positionLook && !Boolean.TRUE.equals(packet.horizontalCollision())
      && teleportController.confirmTeleport(user, position, rotation, Boolean.TRUE.equals(packet.onGround()))) {
      movement.finishMovementPacket();
      movement.ignoreMovement(packet, IgnoredMovement.FORWARD);
      return;
    }
    if (!teleportController.processMovementPackets(user)) {
      // Confirmation matching above must remain reachable while movement is blocked.
      // The movement timeout can precede trailing feedback.
      if (--movement.teleportResendCountdown <= 0) {
        teleportController.onResendTimeout(user);
      }
      if (DEBUG_MOVEMENT_IGNORE) {
        System.out.println("[Intave] Teleport movement ignore " + movement.awaitTeleport + " " + movement.awaitOutgoingTeleport);
      }
      if (user.receives(DEBUG_TELEPORT)) {
        ActionBar.sendActionBar(user.player(), "Ignoring movement packet. Q: " + movement.pendingTeleports.get().size());
      }
      Modules.tracker().packetLogging().logSystemMessage(user, () -> "MOVEMENT IGNORED: Teleport movement ignore " + movement.awaitTeleport + " " + movement.awaitOutgoingTeleport);
      movement.ignoreMovement(packet, IgnoredMovement.CANCEL);
      return;
    }

    if (packet.isVehicleMove() && (movement.consumeBoatTeleportEcho(position) || movement.consumeMountTeleportEcho(position))
      && teleportController.forwardMovementPackets(user)) {
      movement.ignoreMovement(packet, IgnoredMovement.FORWARD);
      return;
    }
    if (expectedRotation != null && packet instanceof PlayerLookPacket && rotation != null
      && Boolean.FALSE.equals(packet.onGround()) && Boolean.FALSE.equals(packet.horizontalCollision())
      && expectedRotation.matchesReply(rotation)) {
      // handleRotatePlayer echoes the new view before LocalPlayer.tick. Its false ground
      // bit is part of the reply, and no movement or physics step has taken place.
      movement.setRotation(rotation.yaw(), rotation.pitch());
      movement.setLastRotation(rotation);
      movement.ignoreMovement(packet, IgnoredMovement.SERVER_ROTATION);
      return;
    }

    if (positionLook && user.meta().protocol().useItemMovementPacket() && movement.matchesItemUsePosition(position)) {
      // A stationary player's periodic position update looks like an item-use sync when they turn.
      movement.lastPositionUpdate = 0;
      movement.noteItemUseFacing(rotation);
      movement.ignoreMovement(packet, MinecraftVersions.VER1_9_0.atOrAbove()
        ? IgnoredMovement.RESET_POSITION : IgnoredMovement.CANCEL);
      return;
    }

    double distance = position == null ? 0 : movement.verifiedLastPosition().distance(position);
    if (distance > 50 && physicsCheck.enabled()) {
      movement.invalidMovement = true;
      movement.recoverPendingTeleport();
      if (DEBUG_MOVEMENT_IGNORE) {
        System.out.println("[Intave] Distance movement ignore: " + distance);
      }
      Modules.tracker().packetLogging().logSystemMessage(user, () -> "MOVEMENT REJECTED: Distance over limit: " + distance);
      movement.finishMovementPacket();

      String details = "moved " + MathHelper.formatDouble(distance, 2) + " blocks";
      Map<String, String> granulars = new HashMap<>();
      granulars.put("DIST", MathHelper.formatDouble(distance, 2));
      granulars.put("FROM", movement.verifiedLastPositionX + " " + movement.verifiedLastPositionY + " " + movement.verifiedLastPositionZ);
      granulars.put("FROM_ORIGIN", movement.verifiedPositionOrigin);
      granulars.put("TO", position.getX() + " " + position.getY() + " " + position.getZ());
      granulars.put("MOTION", movement.baseMotionX + " " + movement.baseMotionY + " " + movement.baseMotionZ);
      Violation violation = Violation.builderFor(physicsCheck)
        .forUser(user).withTranslatedMessage("violation.unsafePosition").withDetails(details)
        .withGranulars(granulars).withVL(25).build();
      Modules.violationProcessor().processViolation(violation);
      TrustFactor trustFactor = user.trustFactor();
      if (physicsCheck.enabled()
        && user.hasPlayer()
        && !movement.inRecovery
        && movement.pendingTeleports.get().isEmpty()
        && (trustFactor == null || !trustFactor.atLeast(TrustFactor.BYPASS))
        && org.bukkit.GameMode.SPECTATOR != user.player().getGameMode()
        && !Modules.physicsTestRecorder().isRecording(user)) {
        CorrectionType type = user.protocolVersion() >= VER_1_21_2 && movement.isInVehicle()
          ? CorrectionType.VEHICLE_SETBACK : CorrectionType.MOVEMENT_SETBACK;
        Correction correction = Correction.builderFor(Movement.class)
          .withType(type)
          .withReason("unsafe_position")
          .build();
        CorrectionContext context = Modules.correctionProcessor().processCorrection(user, correction);
        if (!context.isCancelled()) {
          teleportController.movementCorrection(
            user,
            PositionMoveRotation.withoutRotation(movement.verifiedLastPosition(), Motion.newEmpty()),
            null,
            context::applied
          );
          movement.finishMovementPacket();
        }
      }
      movement.ignoreMovement(packet, IgnoredMovement.CANCEL);
    }
  }

  @OnReceive(stage = MUTABLE, priority = FIRST)
  public void filterMovement(User user, MutablePlayerMovement packet, Cancellable cancellable) {
    MovementMetadata movement = user.meta().movement();
    IgnoredMovement reason = movement.ignoredMovement(packet);
    if (reason == IgnoredMovement.CANCEL) {
      cancellable.setCancelled(true);
    } else if (reason == IgnoredMovement.PASSENGER_POSITION) {
      packet.setPosition(movement.expectedPassengerPosition);
      movement.expectedPassengerPosition = null;
    } else if (reason == IgnoredMovement.RESET_POSITION) {
      packet.setPosition(movement.verifiedLastPosition());
    }
  }

  @OnReceive(stage = MUTABLE, priority = NORMAL)
  public void receiveMovement(User user, PlayerMovement packet, Cancellable cancellable) {
    MetadataBundle meta = user.meta();
    MovementMetadata movement = meta.movement();
    if (movement.ignoresMovement(packet)) {
      return;
    }

    Player player = user.player();
    PacketLogging logging = Modules.tracker().packetLogging();
    InventoryMetadata inventoryData = meta.inventory();
    ViolationMetadata violationLevelData = meta.violationLevel();
    ProtocolMetadata protocol = meta.protocol();
    Position position = packet.position();
    Rotation rotation = packet.rotation();
    boolean vehicleMove = packet.isVehicleMove();
    boolean hasMovement = position != null;
    boolean hasRotation = !vehicleMove && rotation != null;
    if (movement.isInVehicle() && !vehicleMove && hasRotation && !hasMovement) {
      movement.setLastRotation(movement.rotation());
      movement.setRotation(rotation.yaw(), rotation.pitch());
      timerCheck.receiveRiderLook(user);
      return;
    }

    if (movement.isInRidingVehicle() && !vehicleMove && protocol.supportsVehicleMovePackets()) {
      movement.dismountRidingEntity("Client vehicle movement");
    }

    if (movement.isInRidingVehicle() && !vehicleMove && hasMovement) {
      if (movement.invalidVehiclePositionTicks++ > 10) {
        movement.dismountRidingEntity("Lower client vehicle movement");
      }
    }

    boolean hasBypass = user.trustFactor().atLeast(TrustFactor.BYPASS);
    if (hasMovement || movement.isInVehicle() || movement.inRespawnScreen) {
      movement.lastPositionUpdate = 0;
    } else if (++movement.lastPositionUpdate > 20 && FaultKicks.MISSING_POSITION_UPDATE && !user.justJoined() && !hasBypass) {
      user.kick("Missing position update " + movement.vehicle());
    }

    // fix only works for 1.8
    if (movement.sprinting && movement.isSneaking() && movement.lastSneaking && !protocol.combatUpdate() && movement.acceptSneakFaults && FaultKicks.INVALID_PLAYER_ACTION && !user.justJoined() && !hasBypass) {
      movement.acceptSneakFaults = false;
      user.refreshSprintState(unused -> {
        movement.sprintSneakFaults++;
        movement.acceptSneakFaults = true;
      });
      if (movement.sprintSneakFaults > 1) {
        user.kick("Repeated player action faults");
      }
    }

    meta.connection().receiveMovement();
    movement.updateMovement(
      hasMovement ? position.getX() : movement.positionX, hasMovement ? position.getY() : movement.positionY,
      hasMovement ? position.getZ() : movement.positionZ,
      hasRotation ? rotation.yaw() : movement.rotationYaw, hasRotation ? rotation.pitch() : movement.rotationPitch,
      hasMovement, hasRotation
    );
    movement.recordRiderPosition(vehicleMove ? rotation : null);
    inventoryData.updateSlotSwitch();

    if (hasMovement) {
      logging.logSystemMessage(user, () -> "MOTION LOGIC: Received motion: " + movement.sentOffsetMotion());
    }

    Modules.debugBoxes().updateMovement(user, movement);

    if (!teleportController.forwardMovementPackets(user)) {
      logging.logSystemMessage(user, () -> "MOVEMENT IGNORED: Teleport forward ignore " + movement.awaitTeleport + " " + movement.awaitOutgoingTeleport);
      // Server delivery is withheld, but this is still an ordinary client tick.
      // Its post-tick motion and position are the base for a relative teleport.
      movement.movementWithheldForTeleport = true;

      int teleportResendCountdown = movement.teleportResendCountdown;
      movement.teleportResendCountdown = Math.max(0, teleportResendCountdown - 1);
      if (teleportResendCountdown <= 0) {
        teleportController.onResendTimeout(user);
      }
    }

    Entity attachedEntity = movement.ridingEntity();
    if (attachedEntity != null && !attachedEntity.isEntityAlive()
      && attachedEntity.hasTypeData() && attachedEntity.typeData().isLivingEntity()) {
      movement.dismountRidingEntity("Riding dead entity");
    }

    double distanceMoved = Hypot.fast(movement.offsetMotionX(), movement.offsetMotionZ());
    boolean wrappedItemUse = inventoryData.activatedItemThisTick
      && inventoryData.deactivatedItemThisTick;
    boolean repeatedItemUse = inventoryData.repeatedItemUseRequestThisTick();
    if ((wrappedItemUse || repeatedItemUse) && distanceMoved > 0.1) {
      if (violationLevelData.wrappedNoSlowdownVL++ > 5) {
        user.nerfPermanently(AttackNerfStrategy.DMG_HIGH, Movement.class, "No slowdown");
        user.nerfPermanently(AttackNerfStrategy.BLOCKING, Movement.class, "No slowdown");
        user.nerfPermanently(AttackNerfStrategy.RECEIVE_MORE_KNOCKBACK, Movement.class, "No slowdown");
        user.nerfPermanently(AttackNerfStrategy.APPLY_LESS_KNOCKBACK, Movement.class, "No slowdown");
        inventoryData.blockNextArrow = true;
        inventoryData.lastBlockArrowRequest = System.currentTimeMillis();
      }
    } else {
      violationLevelData.wrappedNoSlowdownVL = Math.max(0, violationLevelData.wrappedNoSlowdownVL - 0.08);
    }

    if (hasMovement && inventoryData.releaseItemNextTick) {
      Correction release = inventoryData.scheduledReleaseCorrection;
      if (release == null) {
        releaseScheduledItem(user, inventoryData);
      } else if (!Modules.correctionProcessor().apply(user, release, () -> releaseScheduledItem(user, inventoryData))) {
        inventoryData.discardScheduledItemRelease();
      }
    }

    inventoryData.clearItemUseTickTransitions();

    timerCheck.receiveMovement(user);
    movement.recoverPendingTeleport();
    if (movement.inRecovery) {
      cancellable.setCancelled(true);
      movement.finishMovementPacket();
      return;
    }
    if (interactionRaytraceCheck.receiveMovement(user)) {
      movement.compileSpecialBlocks();
      movement.recheckWebStateFromLastTick();
    }

    // I have neither the time nor the energy for a proper fix
    if (movement.sentOffsetMotion().length() > 0.5 && movement.ticksPast(VEHICLE_DETACHMENT) < 2) {
      movement.setBaseMotion(Motion.newEmpty());
      movement.physicsResetMotionX = true;
      movement.physicsResetMotionZ = true;
    }

    physicsCheck.receiveMovement(user, hasMovement, hasRotation);

    if (!hasMovement && !hasRotation && !movement.treatThisFlyPacketAsMovePacket) {
      logging.logSystemMessage(user, () -> "MOVEMENT IGNORED: No movement or rotation");
    }

    boolean clientOnGround = vehicleMove ? player.isOnGround() : Boolean.TRUE.equals(packet.onGround());
    boolean collidedWithEntity = movement.collidedWithEntity();

    if (movement.onGround && !clientOnGround && movement.step) {
      movement.onGround = false;
    }

    if (collidedWithEntity) {
      movement.onGround = clientOnGround;
    }

    meta.attack().updatePerfectRotation();

    // Invalid movement must never reach the server, even before a correction is sent.
    movement.recoverPendingTeleport();
    if (mustRejectMovement(movement)) {
      cancellable.setCancelled(true);
      movement.finishMovementPacket();
    }
  }

  @OnReceive(stage = MUTABLE, priority = LAST)
  public void receiveFinalMovement(
    User user,
    MutablePlayerMovement packet,
    Cancellable cancellable
  ) {
    MetadataBundle meta = user.meta();
    MovementMetadata movement = meta.movement();

    boolean vehicleMove = packet.isVehicleMove();
    boolean duplicateServerPosition = movement.serverReceivedPositionThisTick && !vehicleMove && packet.hasPosition()
      && !teleportController.isTranslatedTeleportReply(movement, packet);
    if (user.isDead() || movement.ignoresMovement(packet)) {
      if (duplicateServerPosition) {
        cancellable.setCancelled(true);
      }
      return;
    }

    if (!movement.isRiderLook(packet) && !vehicleMove && !movement.isSleeping() && !movement.invalidMovement && !movement.dropPostTickMotionProcessing) {
      boolean claimsToBeOnGround = Boolean.TRUE.equals(packet.onGround());
      if (claimsToBeOnGround != movement.onGround) {
        double requiredFallDistance = 0.1;
        boolean shulkerInteraction = movement.shulkerXToleranceRemaining > 0 || movement.shulkerYToleranceRemaining > 0 || movement.shulkerZToleranceRemaining > 0;
        if (shulkerInteraction) {
          requiredFallDistance = 3;
        } else if (movement.artificialFallDistance > requiredFallDistance
          && Collision.present(user, movement, movement.boundingBox().grow(0.1, 0.1, 0.1))) {
          requiredFallDistance = 0.5;
        }
        if (movement.artificialFallDistance > requiredFallDistance && !movement.onGround && claimsToBeOnGround) {
          if (!physicsCheck.enabled()) {
            return;
          }
          Violation violation = Violation.builderFor(physicsCheck)
            .forUser(user)
            .withTranslatedMessage("violation.midair")
            .withDetails("falling " + formatDouble(movement.artificialFallDistance, 2) + " blocks")
            .withVL(0.5)
            .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
            .build();
          Modules.violationProcessor().processViolation(violation);
          if (!physicsCheck.enabled()) {
            return;
          }
        }
        boolean correctGround = movement.artificialFallDistance > requiredFallDistance || Math.abs(movement.offsetMotionY()) > 0.01
          || (movement.onGround && !shulkerInteraction && hasStableFooting(user, movement));
        if (correctGround && !movement.movementWithheldForTeleport && !duplicateServerPosition) {
          Modules.correctionProcessor().apply(user, GROUND_STATE, () -> packet.setOnGround(movement.onGround));
        }
      }
    }

    if (movement.movementWithheldForTeleport || duplicateServerPosition) {
      // The client simulated this frame. Its position is the base for a relative teleport.
      cancellable.setCancelled(true);
      commitMovement(user, packet);
    }
  }

  private void releaseScheduledItem(User user, InventoryMetadata inventory) {
    org.bukkit.Material item = inventory.deferScheduledItemReleaseUntilTickEnd(true);
    if (item != null) {
      user.sendItemRelease(item);
      user.refreshInventory();
    }
  }

  private boolean hasStableFooting(User user, MovementMetadata movement) {
    if (movement.isInVehicle() || movement.flying() || movement.step || movement.collidedWithEntity()
      || movement.inRecovery || movement.inRespawnScreen || movement.ticksPast(TELEPORT) <= 1
      || movement.pistonMotionToleranceRemaining > 0) {
      return false;
    }
    // The wider fall-distance probe also sees walls and blocks just beyond a ledge.
    BoundingBox box = BoundingBox.fromPosition(user, movement, movement.positionX(), movement.positionY(), movement.positionZ());
    double inset = user.meta().protocol().flyingPacketUncertaintyRadius();
    return Collision.present(user, movement, new BoundingBox(
      box.minX + inset, box.minY - GROUND_CONTACT_TOLERANCE, box.minZ + inset,
      box.maxX - inset, box.minY, box.maxZ - inset
    ));
  }

  @OnReceive(stage = AFTER, priority = LATER)
  public void finishForwardedMovement(User user, PlayerMovement packet) {
    if (!user.meta().movement().ignoresMovement(packet)) {
      commitMovement(user, packet);
    }
  }

  private void commitMovement(User user, PlayerMovement packet) {
    MovementMetadata movement = user.meta().movement();
    boolean hasMovement = packet.hasPosition();
    boolean hasRotation = !packet.isVehicleMove() && packet.hasRotation();
    if (movement.isRiderLook(packet)) {
      movement.setVerifiedLastPosition(movement.position(), "Vehicle rotation only, blind copy from current");
    } else if (canCommitMovement(movement, movement.movementWithheldForTeleport)) {
      if (packet.isVehicleMove() && movement.vehicle() instanceof StriderEntity) {
        ((StriderEntity) movement.vehicle()).rememberFluidContact(user, movement);
      }
      physicsCheck.endMovement(user, hasMovement, hasRotation);
      if (packet.isVehicleMove() && movement.mount() != null) {
        if (movement.vehicle() instanceof CamelEntity) {
          ((CamelEntity) movement.vehicle()).updatePoseAfterInput(movement.mountInput().forward() > 0, movement.inWater());
        }
        movement.mount().finishMove(movement.lastOnGround, movement.onGround);
      }
      movement.lastOnGround = movement.onGround;
      movement.setVerifiedLastPosition(movement.position(), "Verification push");
    }

    movement.finishMovementPacket();
    movement.recordTickMovement(hasMovement, hasRotation);
    if (packet.countsAsClientTick(user.protocolVersion())) completeClientTick(user);
  }

  @OnReceive(stage = AFTER, priority = LATER)
  public void receiveClientTickEnd(User user, ClientTickEndPacket packet) {
    MovementMetadata movement = user.meta().movement();
    movement.expectedServerRotation = null;
    if (movement.hasSilentMotionReset() && !user.isDead()) {
      physicsCheck.advanceSilentMotionReset(user);
    }
    completeClientTick(user);
  }

  private void completeClientTick(User user) {
    if (user.isDead()) {
      return;
    }
    user.meta().completeClientTick();
    PlayerAccessor.of(user).completeClientTick();
  }

  @OnReceive(stage = MUTABLE)
  public void receiveSneakInput(User user, PlayerInputPacket packet, Cancellable cancellable) {
    // Through 1.21.5 the client sends a separate shift command, even with packed input.
    if (user.protocolVersion() < VER_1_21_6) return;
    Input input = packet.input();
    if (input == null || input.sneakKey() == user.meta().movement().sneaking) return;
    if (input.sneakKey()) {
      startSneak(user, cancellable);
    } else {
      stopSneak(user);
    }
    debugAction(user, input.sneakKey() ? PlayerAction.PRESS_SHIFT_KEY : PlayerAction.RELEASE_SHIFT_KEY, cancellable);
  }

  @OnReceive(stage = AFTER)
  public void onInput(User user, PlayerInputPacket packet) {
    MovementMetadata movement = user.meta().movement();
    Input input = packet.input();
    if (input == null) {
      if (!movement.isInVehicle()) {
        return;
      }
      int strafeKey = (int) (packet.strafe() / 0.98F);
      int forwardKey = (int) (packet.forward() / 0.98F);
      if ((Math.abs(strafeKey) > 1 || Math.abs(forwardKey) > 1) && FaultKicks.INVALID_KEY_INPUT) {
        user.kick("Invalid key input");
        return;
      }
      if (movement.mount() != null) {
        movement.steerMount(packet.strafe(), packet.forward());
      } else {
        movement.legacyVehicleKeyInput = true;
        movement.legacyVehicleStrafeKey = strafeKey;
        movement.legacyVehicleForwardKey = forwardKey;
      }
      movement.clientPressedJump = packet.jumping();
      return;
    }

    movement.lastInput = movement.input;
    movement.input = input;
  }

  @OnSend(priority = LAST)
  public void sentWeather(User user, GameStateChangePacket packet, PacketSendEvent event) {
    if (event.isCancelled()) return;
    GameStateChangeType type = packet.gameStateChangeType();
    float level;
    // ClientPacketListener starts the fade at 0 for rain and 1 for clearing skies.
    if (type == GameStateChangeType.BEGIN_RAIN) {
      level = 0.0F;
    } else if (type == GameStateChangeType.END_RAIN) {
      level = 1.0F;
    } else if (type == GameStateChangeType.RAIN_LEVEL_CHANGE) {
      level = packet.value();
      if (!Float.isFinite(level)) return;
    } else {
      return;
    }

    MovementMetadata movement = user.meta().movement();
    boolean raining = level > 0.2D;
    // Compare with the last level sent so a fade only queues feedback when crossing the threshold.
    if (movement.sentRaining == raining) return;
    movement.sentRaining = raining;
    Modules.feedback().synchronize(user, event, () -> applyRain(user, raining));
  }

  @OnReceive
  public void leavePlay(User user, ConfigurationAckPacket packet) {
    MovementMetadata movement = user.meta().movement();
    movement.sentDimension = null;
    user.meta().connection().clearMovementColliders();
    movement.sentRaining = false;
    applyRain(user, false);
  }

  private void applyRain(User user, boolean raining) {
    MovementMetadata movement = user.meta().movement();
    if (movement.raining == raining) return;
    movement.raining = raining;
    Modules.physicsTestRecorder().recordRain(user, raining);
  }

  @OnSend
  public void sentWorldBorderUpdate(User user, WorldBorderUpdate packet, PacketSendEvent event) {
    if (event.isCancelled()) return;
    UnaryOperator<WorldBorder> update = packet.copyBorderUpdate();
    if (update == null) return;
    MovementMetadata movement = user.meta().movement();
    Modules.feedback().synchronize(user, event, () -> movement.setWorldBorder(update.apply(movement.border())));
  }

  @OnSend(stage = AFTER)
  public void sentBedUse(User user, BedUsePacket packet, PacketSendEvent event) {
    if (packet.entityId() != user.entityId()) return;
    BlockPosition bed = packet.blockPosition();
    if (bed != null) {
      Modules.feedback().synchronize(user, event, () -> user.meta().movement().sleepingBedPosition = bed);
    }
  }

  @OnSend(stage = AFTER)
  public void sentWakeUp(User user, EntityAnimationPacket packet, PacketSendEvent event) {
    if (packet.animation() != EntityAnimation.WAKEUP || packet.entityId() != user.entityId()) return;
    MovementMetadata movement = user.meta().movement();
    Modules.feedback().synchronize(user, event, () -> {
      BlockPosition bed = movement.sleepingBedPosition;
      if (bed == null) return;
      BedWakeupPositionSearch.findStandUpPosition(user, bed, 0).ifPresent(position -> {
        movement.setPosition(position);
        movement.setVerifiedLastPosition(position, "Bed wakeup");
        movement.resetPositionReport();
      });
      movement.sleepingBedPosition = null;
    });
  }

  @OnSend(priority = LAST)
  public void sentVelocityPacket(User user, MutableEntityVelocityPacket packet, PacketSendEvent event, Cancellable cancellable) {
    if (event.isCancelled()) {
      return;
    }
    Player player = user.player();
    if (packet.entityId() == user.entityId()) {
      if (IntaveControl.DEBUG_VELOCITY_RECEIVE) {
        user.sendMessage("§a" + MathHelper.formatMotion(packet.copyMotion()));
      }
      MetadataBundle meta = user.meta();
      MovementMetadata movementData = meta.movement();
      /*
        Some players abuse "velocity buffering", giving them the ability to jump up to 40 - 50 blocks (provided they have external help).
        This fix is an attempt to decrease this bugs effectiveness, somewhat working
       */
      int pendingVelocityPackets = movementData.pendingVelocityPackets.get();
      if (pendingVelocityPackets > 1 && user.meta().attack().wasRecentlyAttackedByEntity() && physicsCheck.enabled()) {
        Violation violation = Violation.builderFor(physicsCheck)
          .forPlayer(player)
          .withTranslatedMessage("violation.velocity")
          .withDetails("pending: " + pendingVelocityPackets)
          .withVL(0.5)
          .build();

        Modules.violationProcessor().processViolation(violation);
        if (!physicsCheck.enabled()) {
          return;
        }
        if (pendingVelocityPackets < 6) {
          Motion motion = packet.copyMotion();
          if (motion.horizontalLength() > 0 || motion.motionY() > 0) {
            Modules.correctionProcessor().apply(user, LIMIT_VELOCITY, () -> {
              motion.setMotionX(motion.motionX() / pendingVelocityPackets);
              motion.setMotionY(Math.min(0, motion.motionY()));
              motion.setMotionZ(motion.motionZ() / pendingVelocityPackets);
              packet.setMotion(motion);
            });
          }
        } else if (Modules.correctionProcessor().apply(user, DROP_VELOCITY, () -> cancellable.setCancelled(true))) {
          return;
        }
      }

      movementData.pendingVelocityPackets.incrementAndGet();
      Motion finalVelocity = packet.copyMotion();
      if (movementData.sneaking) {
        movementData.sneakPatchVelocity = finalVelocity.copy();
      }

      ReentrantLock feedbackAndTeleportLock = user.meta().connection().feedbackAndTeleportLock;
      feedbackAndTeleportLock.lock();
      try {
        SetOrAddMotion velocity = SetOrAddMotion.pendingOverride(finalVelocity);
        movementData.queueVelocityUpdate(velocity);
        PhysicsTestRecorder recorder = Modules.physicsTestRecorder();
        AtomicReference<PhysicsTestRecorder.VelocityCapture> recordingVelocity = new AtomicReference<>(null);
        Modules.feedback().doubleSynchronize(user, event,
          () -> {
            velocity.activate(movementData);
            // other
            recordingVelocity.set(recorder.beginVelocity(user, finalVelocity));
          },
          () -> {
            velocity.canNotRunAfterThisTick(movementData);
            // other
            recorder.completeVelocity(recordingVelocity.get());
            movementData.pendingVelocityPackets.decrementAndGet();
          }, FeedbackOptions.COMPARE_BUNDLE
        );
      } finally {
        feedbackAndTeleportLock.unlock();
      }

      movementData.activeTick(RECEIVED_VELOCITY_PACKET);
    } else {
      Entity vehicle = user.meta().connection().serverEntityById(packet.entityId());
      if (vehicle != null && user.meta().movement().simulatedVehicle() == vehicle) {
        trackVehicleMotion(user, event, vehicle, packet.copyMotion(), SetOrAddMotion.Mode.REPLACE);
      }
    }
  }

  private void trackVehicleMotion(User user, PacketSendEvent event, Entity vehicle, Motion motion, SetOrAddMotion.Mode mode) {
    MovementMetadata movement = user.meta().movement();
    SetOrAddMotion update = SetOrAddMotion.pendingForVehicle(motion, mode, vehicle.entityId());
    AtomicReference<PhysicsTestRecorder.VelocityCapture> capture = new AtomicReference<>();
    Modules.feedback().doubleSynchronize(user, event,
      () -> {
        if (movement.vehicle() != vehicle) {
          return;
        }
        if (movement.isInBoat() && !user.meta().connection().isFirstPassenger(vehicle.entityId(), user.entityId())) {
          return;
        }
        update.activate(movement);
        capture.set(Modules.physicsTestRecorder().beginVelocity(user, motion, mode));
      },
      () -> {
        update.canNotRunAfterThisTick(movement);
        Modules.physicsTestRecorder().completeVelocity(capture.get());
      }
    );
  }

  @OnSend(priority = LAST)
  public void sentExplosion(User user, ExplosionPacket packet, PacketSendEvent event) {
    if (user == null || event.isCancelled()) {
      return;
    }
    trackAdditiveMotion(user, event, packet.copyMotion());
  }

  @OnSend(priority = LAST)
  public void sentAddEntityMotion(User user, AddEntityMotionPacket packet, PacketSendEvent event) {
    if (user == null || event.isCancelled()) {
      return;
    }
    if (packet.entityId() == user.entityId()) {
      trackAdditiveMotion(user, event, packet.copyMotion());
    } else {
      Entity vehicle = user.meta().connection().serverEntityById(packet.entityId());
      if (vehicle != null && user.meta().movement().simulatedVehicle() == vehicle) {
        Motion motion = packet.copyMotion();
        if (motion != null) {
          trackVehicleMotion(user, event, vehicle, motion, SetOrAddMotion.Mode.ADD);
        }
      }
    }
  }

  private void trackAdditiveMotion(User user, PacketSendEvent event, @Nullable Motion knockback) {
    if (knockback == null || knockback.isZero()) return;
    MovementMetadata movement = user.meta().movement();
    movement.pendingVelocityPackets.incrementAndGet();
    user.meta().connection().feedbackAndTeleportLock.lock();
    try {
      SetOrAddMotion update = SetOrAddMotion.pendingAddition(knockback);
      movement.queueVelocityUpdate(update);
      Modules.feedback().doubleSynchronize(user, event, knockback,
        () -> {
          update.activate(movement);
        },
        () -> {
          update.canNotRunAfterThisTick(movement);
          movement.pendingVelocityPackets.decrementAndGet();
        }
      );
    } finally {
      user.meta().connection().feedbackAndTeleportLock.unlock();
    }
  }

  @OnSend
  public void onBlockAction(User user, BlockActionPacket packet, PacketSendEvent event) {
    if (event.isCancelled()) return;
    Material block = packet.blockType();
    BlockPosition blockPosition = packet.blockPosition();
    if (block == null || blockPosition == null) {
      return;
    }

    if (block.name().endsWith("SHULKER_BOX")) {
      int openCount = packet.data();
      if (user.protocolVersion() < VER_1_11 || (openCount != 0 && openCount != 1)) return;
      BlockVariant variant = VolatileBlockAccess.variantAccess(user, blockPosition);
      Direction facing = variant.enumProperty(Direction.class, "facing");
      if (facing != null) {
        queueShulkerBoxAction(user, event, blockPosition, facing, openCount == 1);
      }
    } else if (block == Material.PISTON || block == Material.STICKY_PISTON) {
      int facingIndex = packet.data() & 7;
      if (facingIndex > 5) {
        return;
      }
      Direction facing = Direction.getFront(facingIndex);
      int action = packet.action();
      boolean explicitTicks = user.meta().protocol().sendsClientTickEnd();
      if (action != 0 && action != 1 && !(explicitTicks && action == 2)) {
        return;
      }

      boolean extending = action == 0;
      boolean sticky = block == Material.STICKY_PISTON;
      MovementMetadata movement = user.meta().movement();
      // A player may be close to a moved block even if the piston base is farther away.
      double dxToPiston = blockPosition.getX() + 0.5 - movement.positionX;
      double dyToPiston = blockPosition.getY() + 0.5 - movement.positionY;
      double dzToPiston = blockPosition.getZ() + 0.5 - movement.positionZ;
      double distanceSquared = dxToPiston * dxToPiston + dyToPiston * dyToPiston + dzToPiston * dzToPiston;
      boolean nearBase = distanceSquared <= PISTON_SYNC_DISTANCE * PISTON_SYNC_DISTANCE;
      if (distanceSquared > MAX_PISTON_DISTANCE * MAX_PISTON_DISTANCE) return;
      boolean movesBlocks = extending || (sticky && action == 1);
      PistonSnapshotCache.Snapshot snapshot = movesBlocks && user.protocolVersion() >= VER_1_9
        ? pistonSnapshots.lookup(user.meta().connection().playerWorldId, blockPosition, extending)
        : PistonSnapshotCache.Snapshot.EMPTY;
      if (!explicitTicks && !snapshot.slimeSources.isEmpty()) {
        queuePistonAction(user, event, snapshot.slimeSources, extending ? facing : facing.getOpposite());
      }
      PistonMovement piston = explicitTicks
        ? new PistonMovement(blockPosition, facing, extending, snapshot.blocks) : null;
      if (!nearBase && (piston == null || !piston.near(movement.position(), PISTON_SYNC_DISTANCE))) return;

      Modules.feedback().synchronize(user, event, () -> {
        // The block event and its trailing marker are handled in the same client bundle.
        // Keep this ordering even if several tick ends occur between position reports.
        if (piston != null) {
          movement.pistonTick = movement.pistonTick.start(piston);
          MovementRecording recording = Modules.physicsTestRecorder().recordingSessionOf(user);
          if (recording != null) recording.insertAction(new PistonAction(recording.ticks(), piston));
        }
        if (!nearBase) return;
        // The observer can see another entity pushed even when standing outside the piston.
        user.meta().connection().entityPistons.start(blockPosition, facing, extending, sticky, user.protocolVersion() < VER_1_9);
        // The explicit tick already accounts for this displacement. Only clients
        // without a tick-end packet need the legacy allowance as well as entity tracking.
        if (explicitTicks) return;
        BlockPosition head = blockPosition.offset(facing);

        RawVector3d directionVec = facing.directionVector();
        BoundingBox pistonCollisionArea = new BoundingBox(0, 0, 0, 1.1f, 1.1f, 1.1f);
        int expectedPistonX = head.getX();
        int expectedPistonY = head.getY();
        int expectedPistonZ = head.getZ();
        BoundingBox expandingBlockArea = pistonCollisionArea.offset(expectedPistonX, expectedPistonY, expectedPistonZ);
        boolean playerAffected = expandingBlockArea.intersectsWith(user.meta().movement().boundingBox());

        // Only do something if the player is actually affected
        if (playerAffected) {
          // Might seem like a high value, doesn't it?
          // Well this is fine as we constantly check if the player is inside the critical area
          // where he would get false-mitigated
          movement.pistonMotionToleranceRemaining = 10;
          movement.pistonCollisionArea = expandingBlockArea;

          float xOffset = (float) Math.abs(expectedPistonX - user.meta().movement().positionX);
          float yOffsetBottom = (float) Math.abs((expectedPistonY + 1) - user.meta().movement().boundingBox().minY);
          float yOffsetTop = (float) Math.abs(expectedPistonY - user.meta().movement().boundingBox().maxY);
          float zOffset = (float) Math.abs(expectedPistonZ - user.meta().movement().positionZ);
          switch (facing.axis()) {
            case X_AXIS: {
              // Magical hack to get the proper bounding box factor
              float horizontalBoundingBoxFactor = (float) (user.meta().movement().width() / 2f * directionVec.x());
              movement.pistonHorizontalAllowance = xOffset + horizontalBoundingBoxFactor + 0.05f;
              break;
            }
            case Z_AXIS: {
              // Magical hack to get the proper bounding box factor
              float horizontalBoundingBoxFactor = (float) (user.meta().movement().width() / 2f * directionVec.z());
              movement.pistonHorizontalAllowance = zOffset + horizontalBoundingBoxFactor + 0.05f;
              break;
            }
            case Y_AXIS: {
              // Cannot be done with directional vectors unfortunately :(
              switch (facing) {
                case UP:
                  movement.pistonVerticalAllowance = yOffsetBottom + 0.05f;
                  break;
                case DOWN:
                  movement.pistonVerticalAllowance = yOffsetTop + 0.05f;
                  break;
              }
              break;
            }
          }
        }
      });
    }
  }

  private void queueShulkerBoxAction(
    User user,
    PacketSendEvent event,
    BlockPosition position,
    Direction direction,
    boolean opening
  ) {
    MovementMetadata movement = user.meta().movement();
    AtomicReference<ShulkerBoxActionUpdate> update = new AtomicReference<>(null);
    AtomicLong recordingStart = new AtomicLong(-1);
    Modules.feedback().doubleSynchronize(user, event,
      () -> {
        update.set(ShulkerBoxActionUpdate.openEnded(
          position, direction, opening, movement
        ));
        movement.queueTickAmbiguousUpdate(update.get());
        applyShulkerTolerance(movement, position, direction);

        MovementRecording recording = Modules.physicsTestRecorder().recordingSessionOf(user);
        if (recording != null) {
          recordingStart.set(recording.ticks());
        }
      },
      () -> {
        ShulkerBoxActionUpdate shulkerAction = update.get();
        if (shulkerAction != null) {
          shulkerAction.canNotRunAfterThisTick(movement);
        }
        MovementRecording recording = Modules.physicsTestRecorder().recordingSessionOf(user);
        long start = recordingStart.get();
        if (recording != null && start >= 0) {
          recording.insertAction(new ShulkerBoxAction(
            position,
            direction,
            opening,
            TickRange.betweenInclusive(start, recording.ticks())
          ));
        }
      }
    );
  }

  private static void applyShulkerTolerance(
    MovementMetadata movement,
    BlockPosition position,
    Direction direction
  ) {
    double distanceToShulker = MathHelper.distanceOf(
      movement.positionX, movement.positionY, movement.positionZ,
      position.getX() + 0.5, position.getY() + 0.5, position.getZ() + 0.5
    );
    if (distanceToShulker > 4) {
      return;
    }

    movement.lowestShulkerY = Math.min(movement.lowestShulkerY, position.getY());
    movement.highestShulkerY = Math.max(movement.highestShulkerY, position.getY() + 1);
    switch (direction.axis()) {
      case X_AXIS:
        movement.shulkerXToleranceRemaining = 20;
        break;
      case Y_AXIS:
        movement.shulkerYToleranceRemaining = 20;
        break;
      case Z_AXIS:
        movement.shulkerZToleranceRemaining = 20;
        break;
    }
  }

  private static boolean withinDistanceOfAny(
    MovementMetadata movement, List<BlockPosition> positions, double distance
  ) {
    double maxDistanceSquared = distance * distance;
    for (BlockPosition position : positions) {
      double dx = position.getX() + 0.5 - movement.positionX;
      double dy = position.getY() + 0.5 - movement.positionY;
      double dz = position.getZ() + 0.5 - movement.positionZ;
      if (dx * dx + dy * dy + dz * dz <= maxDistanceSquared) {
        return true;
      }
    }
    return false;
  }

  private void queuePistonAction(
    User user,
    PacketSendEvent event,
    List<BlockPosition> slimeSources,
    Direction movementDirection
  ) {
    MovementMetadata movement = user.meta().movement();
    // Only players near the moved slime can be launched by it
    if (!withinDistanceOfAny(movement, slimeSources, PISTON_SYNC_DISTANCE)) {
      return;
    }
    AtomicReference<PistonActionUpdate> update = new AtomicReference<>(null);
    AtomicLong recordingStart = new AtomicLong(-1);
    Modules.feedback().doubleSynchronize(user, event,
      () -> {
        update.set(PistonActionUpdate.openEnded(
          movementDirection, slimeSources, movement
        ));
        movement.queueTickAmbiguousUpdate(update.get());
        MovementRecording recording = Modules.physicsTestRecorder().recordingSessionOf(user);
        if (recording != null) {
          recordingStart.set(recording.ticks());
        }
      },
      () -> {
        PistonActionUpdate pistonAction = update.get();
        if (pistonAction != null) {
          pistonAction.canNotRunAfterThisTick(movement);
        }
        MovementRecording recording = Modules.physicsTestRecorder().recordingSessionOf(user);
        long start = recordingStart.get();
        if (recording != null && start >= 0) {
          recording.insertAction(new PistonSlimeAction(
            movementDirection,
            slimeSources,
            TickRange.betweenInclusive(start, recording.ticks())
          ));
        }
      }
    );
  }

  @OnReceive(stage = MUTABLE, priority = LATER)
  public void receiveEntityActionPacket(User user, PlayerActionPacket packet, Cancellable cancellable) {
    MetadataBundle meta = user.meta();
    MovementMetadata movementData = meta.movement();
    ProtocolMetadata protocol = meta.protocol();
    PlayerAction action = packet.playerAction();
    switch (action) {
      case START_SPRINTING:
        if (allowSprinting(user)) {
          movementData.setSprinting(true);
        }
        break;
      case STOP_SPRINTING:
        movementData.setSprinting(false);
        break;
      case PRESS_SHIFT_KEY:
      case START_SNEAKING:
        startSneak(user, cancellable);
        break;
      case RELEASE_SHIFT_KEY:
      case STOP_SNEAKING:
        stopSneak(user);
        break;
      case START_RIDING_JUMP:
        Mountable mount = movementData.mount();
        if (mount != null) {
          mount.onRiderJump(packet.jumpCharge(), cancellable.isCancelled());
        }
        break;
      case START_FALL_FLYING:
        if (protocol.predictsFallFlyingStart()
          && meta.inventory().hasUsableGlider()
          && !movementData.onGround
          && !movementData.isInVehicle()
          && (!movementData.flying() || movementData.flyingDisablePending())) {
          movementData.gliding = true;
          if (IntaveControl.DEBUG_ELYTRA) {
            user.sendMessage(ChatColor.GREEN + "Activated elytra flying (START_FALL_FLYING)");
          }
        }
        break;
    }
    debugAction(user, action, cancellable);
  }

  private void debugAction(User user, PlayerAction action, Cancellable cancellable) {
    if (IntaveControl.DEBUG_PLAYER_ACTIONS || user.receives(MessageChannel.DEBUG_PLAYER_ACTIONS)) {
      Modules.debugBoxes().recordPlayerAction(user, action, cancellable.isCancelled());
    }
  }

  private void startSneak(User user, Cancellable cancelable) {
    PunishmentMetadata punishmentData = user.meta().punishment();
    MovementMetadata movementData = user.meta().movement();
    if (!cancelable.isCancelled() && System.currentTimeMillis() - punishmentData.timeLastSneakToggleCancel < 2000) {
      Modules.correctionProcessor().apply(user, SNEAK_TOGGLE, () -> cancelable.setCancelled(true));
    }
    movementData.activeTick(VEHICLE_EXIT);
    if (movementData.isInVehicle()) {
      movementData.dismountRidingEntity("Sneak exit");
      movementData.setSneaking(false);
    } else {
      boolean started = !movementData.isSneaking();
      movementData.setSneaking(true);
      if (started && user.receives(MessageChannel.DEBUG_INVENTORY) && !cancelable.isCancelled()) {
        Modules.debugBoxes().toggleInventory(user);
      }
    }
  }

  private void stopSneak(User user) {
    user.meta().movement().setSneaking(false);
  }

  private boolean allowSprinting(User user) {
    return !user.meta().inventory().inventoryOpen();
  }

  static boolean mustRejectMovement(MovementMetadata movement) {
    return movement.inRecovery || movement.invalidMovement;
  }

  static boolean canCommitMovement(MovementMetadata movement, boolean cancelled) {
    return !mustRejectMovement(movement)
      && !movement.dropPostTickMotionProcessing
      && (!cancelled || movement.movementWithheldForTeleport);
  }

  public TeleportController teleports() {
    return teleportController;
  }
}

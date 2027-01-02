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

package de.jpx3.intave.module.tracker.entity;

import ac.intave.samples.event.EntityEquipmentEvent;
import ac.intave.samples.event.EntityEquipmentEvent.Slot;
import ac.intave.samples.event.EntityMoveEvent;
import ac.intave.samples.event.EntityRemoveEvent;
import ac.intave.samples.event.EntityShieldBlockingEvent;
import ac.intave.samples.event.EntitySizeChangeEvent;
import ac.intave.samples.event.EntitySwingEvent;
import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.block.collision.entity.StaticEntityCollisions;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.debug.DebugBoxRenderer;
import de.jpx3.intave.module.feedback.EmptyFeedbackCallback;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.module.nayoro.SampleTypes;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.entity.EntityMetadataEntries;
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityPositionPath;
import de.jpx3.intave.packet.wire.entity.EntityPositionWirePacket.TeleportChange;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.packet.wire.entity.NamedEntitySpawnWirePacket;
import de.jpx3.intave.player.attribute.Attribute;
import de.jpx3.intave.player.attribute.AttributeInstance;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AttackMetadata;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import org.bukkit.ChatColor;

import javax.annotation.Nullable;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import static de.jpx3.intave.module.feedback.FeedbackOptions.*;
import static de.jpx3.intave.packet.ListenerPriority.*;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.version.ProtocolVersions.*;

public final class EntityTracker extends Module {
  /*
   TODO: maybe remove entities when their live gets below 0 for 20 ticks. Or debug if entities gets really removed in some kind of root command
   */
  private final EntityMountTracker mountTracker = new EntityMountTracker();
  private final PeriodicEntityCoverageSelector coverageSelector;

  public EntityTracker() {
    this.coverageSelector = PeriodicEntityCoverageSelector.builder()
      .withRefreshIntervalInSeconds(1)
      .withDistanceRequirement(16)
      .withMaxTracedEntities(8)
      .withMaxDoubleTracedEntities(1)
      .withEntityAdditionListener(this::nayoroEntitySpawn)
      .withEntityRemovalListener(this::nayoroEntityDespawn)
      .build();
  }

  @Override
  public void enable() {
    coverageSelector.enableTask();
  }

  @Override
  public void disable() {
    coverageSelector.disableTask();
  }

  @OnSend(stage = AFTER, priority = LATER)
  public void sendMountEntityPacket(User user, MountEntityPacket packet, PacketSendEvent event) {
    int vehicleId = packet.entityId();
    int[] passengers = packet.copyPassengerIds();
    boolean mountsPlayer = user.protocolVersion() < VER_1_21_2 && IntArrayList.wrap(passengers).contains(user.entityId());
    synchronizeMount(user, event, mountsPlayer, () -> mountTracker.applyPassengers(user, vehicleId, passengers));
  }

  @OnSend(stage = AFTER, priority = LATER)
  public void sendAttachEntityPacket(User user, AttachEntityPacket packet, PacketSendEvent event) {
    if (!packet.isMount()) {
      return;
    }
    int passengerId = packet.entityId();
    int vehicleId = packet.vehicleId();
    boolean mountsPlayer = packet.attached() && passengerId == user.entityId();
    synchronizeMount(user, event, mountsPlayer, () -> mountTracker.applyAttachment(user, passengerId, vehicleId));
  }

  private void synchronizeMount(User user, PacketSendEvent event, boolean mountsPlayer, EmptyFeedbackCallback apply) {
    if (!mountsPlayer) {
      Modules.feedback().synchronize(user, event, apply);
      return;
    }
    // A dismount or respawn can already be in flight when the client starts steering.
    MovementMetadata movement = user.meta().movement();
    movement.pendingVehicleMounts.incrementAndGet();
    Modules.feedback().synchronize(user, event, () -> {
      try {
        apply.success();
      } finally {
        movement.pendingVehicleMounts.decrementAndGet();
      }
    });
  }

  @OnSend(priority = LATER)
  public void sentPlayerProfiles(User user, PlayerInfoPacket packet) {
    ConnectionMetadata connection = user.meta().connection();
    packet.forEachAddedProfile(connection.playerProfileNames::put);
    if (packet.hasAction(PlayerInfoAction.REMOVE_PLAYER)) {
      packet.playerIds().forEach(connection.playerProfileNames::remove);
    }
  }

  @OnSend(priority = LATER)
  public void removedPlayerProfiles(User user, PlayerInfoRemovePacket packet) {
    packet.playerIds().forEach(user.meta().connection().playerProfileNames::remove);
  }

  @OnSend(priority = LATER)
  public void sendEntitySpawn(User user, EntitySpawnData packet, PacketSendEvent event) {
    if (event.isCancelled()) {
	    return;
    }
    EntityTypeData type = packet.typeData();
    if (type == null) {
      return;
    }
    boolean player = "Player".equals(type.name());
    UUID uuid = packet.entityUuid();
    String playerName = player ? user.meta().connection().playerProfileNames.get(uuid) : null;
    if (packet instanceof NamedEntitySpawnPacket) {
      String name = ((NamedEntitySpawnPacket) packet).profileName();
      if (name != null) {
	      playerName = name;
      }
    }
    Entity entity = Entity.create(packet.entityId(), type, player, user.protocolVersion(), uuid, playerName);
    if (entity instanceof MountEntity && MountInterpolation.supported(user.protocolVersion())
      && packet instanceof EntitySpawnWirePacket.WithSpawnMotion) {
      ((MountEntity) entity).setIdleMotion(((EntitySpawnWirePacket.WithSpawnMotion) packet).spawnMotion().toMotion());
    }
    if (type.isLargeFireball() && packet instanceof EntitySpawnWirePacket.WithLaunchVelocity) {
      entity.launchFireball(((EntitySpawnWirePacket.WithLaunchVelocity) packet).launchVelocity());
    }
    if (packet instanceof NamedEntitySpawnWirePacket.WithHeldItem && entity.entityId() != user.entityId()) {
      entity.setEquipment(Slot.MAIN_HAND, ((NamedEntitySpawnWirePacket.WithHeldItem) packet).initialHeldItem(user.protocolVersion()));
    }
    if (packet instanceof NamedEntitySpawnWirePacket.WithLivingFlags) {
      entity.setLivingFlags(((NamedEntitySpawnWirePacket.WithLivingFlags) packet).initialLivingFlags(user.protocolVersion()));
    }
    Rotation rotation = packet instanceof Rotated ? ((Rotated) packet).rotation() : null;
    Entity previous = beginSpawn(user, entity, packet.position(), rotation);
    ConnectionMetadata connection = user.meta().connection();
    // A destroy waits for the next reply. Reusing its ID needs a boundary before this spawn.
    if (connection.destroyedSinceLastFeedback(entity.entityId())) {
      Modules.feedback().synchronizeBefore(user, event, () -> confirmSpawn(user, entity, previous));
    } else {
      connection.feedbackQueue().afterLastRequest(() -> confirmSpawn(user, entity, previous));
    }
  }

  @OnSend(stage = AFTER)
  public void sentVelocity(User user, EntityVelocityPacket packet) {
    if (user.protocolVersion() > VER_1_8 || packet.entityId() == user.entityId()) {
      return;
    }
    Entity entity = user.meta().connection().serverEntityById(packet.entityId());
    if (entity != null && entity.hasTypeData() && entity.typeData().isLargeFireball()) {
      // The client can redirect the projectile before its next position update.
      entity.clientSynchronized = false;
    }
  }

  @OnSend(priority = LATER)
  public void receiveEntityDestroy(User user, EntityDestroyPacket packet, PacketSendEvent event) {
    if (event.isCancelled() || packet.entityCount() == 0) {
	    return;
    }
    ConnectionMetadata connection = user.meta().connection();
    List<Entity> removed = new ArrayList<>(packet.entityCount());
    boolean detachedRocket = false;
    for (int i = 0; i < packet.entityCount(); i++) {
      Entity entity = connection.removeServerEntity(packet.entityId(i));
      if (entity != null) {
        detachedRocket |= beginRemoval(user, entity);
        removed.add(entity);
      }
    }
    if (removed.isEmpty()) {
      return;
    }
    EmptyFeedbackCallback remove = () -> {
      for (Entity entity : removed) {
        confirmRemoval(user, entity);
      }
    };
    if (detachedRocket) {
      Modules.feedback().synchronize(user, event, remove);
    } else {
      Modules.feedback().synchronize(user, remove, APPEND);
    }
  }

  private boolean beginRemoval(User user, Entity entity) {
    if (entity.hasTypeData() && entity.typeData().isEndCrystal()) {
      nayoroEntityDespawn(user, entity);
    }
    return isFireworkRocket(entity.typeData()) && user.meta().movement().beginFireworkRocketDetachment(entity.entityId());
  }

  private void confirmRemoval(User user, Entity entity) {
    ConnectionMetadata connection = user.meta().connection();
    if (!connection.removeClientEntity(entity)) {
      return;
    }
    int entityId = entity.entityId();
    MovementMetadata movement = user.meta().movement();
    if (movement.ridingEntity() == entity) {
      movement.dismountRidingEntity("Entity removed", connection.serverEntityById(entityId) == null);
    }
    if (isFireworkRocket(entity.typeData())) {
      movement.confirmFireworkRocketDetachment(entityId);
    }
    StaticEntityCollisions.enterEntityDespawn(user, entity);
    AttackMetadata attack = user.meta().attack();
    if (attack.lastAttackedEntity() == entity) {
      attack.nullifyLastAttackedEntity();
    }
    mountTracker.removeEntity(connection, entityId, entity);
    if (connection.tracedEntities().remove(entity)) {
      entity.setResponseTracingEnabled(false);
      nayoroEntityDespawn(user, entity);
    }
    if (IntaveControl.DEBUG_ENTITY_TRACKING) {
      EntityTypeData typeData = entity.typeData();
      user.sendMessage(ChatColor.RED + typeData.name() + "/" + typeData.typeId() + " as " + entityId);
    }
  }

  @OnReceive(stage = BEFORE, priority = NORMAL)
  public void receiveMovement(User user, OncePerTick packet, PacketReceiveEvent event) {
    MovementMetadata movement = user.meta().movement();
    if (event.isCancelled() || !movement.ticksTrackedEntities(packet)) {
	    return;
    }
    ConnectionMetadata synchronizeData = user.meta().connection();
    Collection<Entity> entities = synchronizeData.entitiesForClientTick(user.entityId());
    for (Entity entity : entities) {
      boolean wasInterpolating = entity.isInterpolating();
      observeMovement(user, entity, wasInterpolating, () -> entity.onUpdate(synchronizeData.relativeEntityTickSpeed()));

      if (!movement.isRiding(entity.entityId())) {
        if (entity instanceof MountEntity && MountInterpolation.supported(user.protocolVersion())) {
          ((MountEntity) entity).tickIdleMotion(wasInterpolating);
        }
        continue;
      }
      if (!user.meta().protocol().supportsVehicleMovePackets()) {
        double originalX = entity.position.newPosX;
        double originalY = entity.position.newPosY;
        double originalZ = entity.position.newPosZ;
        if (Math.abs(originalX) < 0.1 && Math.abs(originalY) < 0.1 && Math.abs(originalZ) < 0.1) {
          originalX = entity.position.posX;
          originalY = entity.position.posY;
          originalZ = entity.position.posZ;
        }
        movement.positionX = movement.verifiedLastPositionX = movement.lastPositionX = originalX;
        movement.positionY = movement.verifiedLastPositionY = movement.lastPositionY = originalY;
        movement.positionZ = movement.verifiedLastPositionZ = movement.lastPositionZ = originalZ;
        movement.verifiedPositionOrigin = "Riding pos sync (1.8)";
        movement.setBaseMotion(Motion.newEmpty());
        movement.clearPostTickMotionCandidates();
      } else if (movement.simulatedVehicle() == entity
        && synchronizeData.isSecondaryPassenger(entity.entityId(), user.entityId())) {
        // A passenger sends only rotation until taking control, possibly long after boarding.
        movement.syncPassengerVehiclePosition(entity.position.toPosition());
      }
    }
    // The client ticks piston block entities after interpolating remote entities.
    synchronizeData.entityPistons.tick(entities);
  }

  @OnSend(priority = LATER)
  public void sendGameTime(User user, ClockUpdatePacket packet, PacketSendEvent event) {
    if (event.isCancelled() || user.protocolVersion() != VER_26_3) {
      return;
    }
    long gameTime = packet.gameTime();
    Modules.feedback().synchronize(user, event, () -> user.meta().movement().synchronizeGameTime(gameTime));
  }

  @OnSend(priority = LATER)
  public void sendTickingState(User user, TickingStatePacket packet, PacketSendEvent event) {
    if (event.isCancelled() || user.protocolVersion() < VER_26_3) {
	    return;
    }
    float rate = packet.tickRate();
    boolean frozen = packet.frozen();
    Modules.feedback().synchronize(user, event, () -> user.meta().connection().setEntityTickingState(rate, frozen));
  }

  @OnSend(priority = LATER)
  public void sendTickingStep(User user, TickingStepPacket packet, PacketSendEvent event) {
    if (event.isCancelled() || user.protocolVersion() < VER_26_3) {
	    return;
    }
    int ticks = packet.ticks();
    Modules.feedback().synchronize(user, event, () -> user.meta().connection().setFrozenTicksToRun(ticks));
  }

  @OnSend(priority = LATER)
  public void receiveEntityMovement(User user, EntityRelativeMovement packet, PacketSendEvent event) {
    if (event.isCancelled()) {
      return;
    }
    Entity entity = user.meta().connection().serverEntityById(packet.entityId());
    if (entity == null) {
      return;
    }
    int protocol = user.protocolVersion();
    boolean hasPosition = event.packetType() != ENTITY_LOOK;
    Rotation rotation = packet instanceof Rotated ? ((Rotated) packet).rotation() : null;
    EntityPositionPath.TimedDeltas timedDeltas = packet instanceof EntityPositionPath.TimedDeltas
      ? (EntityPositionPath.TimedDeltas) packet : null;
    int[] offsets = timedDeltas != null ? timedDeltas.copyTickOffsets() : null;
    boolean startImmediately = timedDeltas != null && timedDeltas.startImmediately();

    double before = distanceToPlayer(user, entity);
    // Delta moves use the packet base, which a local push cannot displace.
    trackMovement(user, event, entity, before, hasPosition && packet.stepCount() > 0,
      entity.prepareRelativeMove(packet.stepCount(), packet::delta, offsets, startImmediately, rotation, protocol, hasPosition));
  }

  @OnSend(priority = LATER)
  public void receiveEntityPosition(User user, EntityPositionUpdate packet, PacketSendEvent event) {
    if (event.isCancelled()) {
      return;
    }
    Entity entity = user.meta().connection().serverEntityById(packet.entityId());
    if (entity == null) {
      return;
    }
    boolean teleport = event.packetType() == ENTITY_TELEPORT;
    if (entity instanceof Mountable && (teleport || event.packetType() == ENTITY_POSITION_SYNC)
      && user.meta().movement().vehicle() == entity) {
      Mountable mount = (Mountable) entity;
      mount.beginTeleport();
      if (teleport && MountInterpolation.supported(user.protocolVersion()) && packet instanceof TeleportChange) {
        TeleportChange change = (TeleportChange) packet;
        UnaryOperator<PositionMoveRotation> apply = change.copyChange();
        boolean grounded = change.onGround();
        Modules.feedback().synchronize(user, event, () -> {
          mount.confirmTeleport();
          MovementMetadata rider = user.meta().movement();
          if (rider.vehicle() == entity && user.meta().connection().clientEntityById(entity.entityId()) == entity && rider.controlsMount()) {
            PositionMoveRotation current = new PositionMoveRotation(
              rider.verifiedLastPosition(), rider.mutableBaseMotionCopy(), rider.vehicleRotation());
            rider.beginMountTeleport(apply.apply(current), grounded);
          }
        });
      } else {
        Modules.feedback().synchronize(user, event, mount::confirmTeleport);
      }
    }
    int protocol = user.protocolVersion();
    EntityPositionPath.AbsoluteMovement movement = packet instanceof EntityPositionPath.AbsoluteMovement
      ? (EntityPositionPath.AbsoluteMovement) packet : null;
    EntityPositionPath path = movement == null ? null : movement.copyPath();
    UnaryOperator<Rotation> rotation = movement == null ? UnaryOperator.identity() : movement.copyRotationUpdate();
    UnaryOperator<Position> position = packet.copyPositionUpdate();
    double before = distanceToPlayer(user, entity);
    // A relative teleport can inherit the displaced position on one or more axes.
    trackMovement(user, event, entity, before, movement == null || !movement.hasRelativePosition(),
      entity.preparePosition(user, position, path, rotation, protocol, teleport));
  }

  private double distanceToPlayer(User user, Entity entity) {
    if (entity.distanceToPlayerCache > 8) {
	    return 10;
    }
    MovementMetadata movement = user.meta().movement();
    return entity.immediateServerPosition.distance(movement.positionX, movement.positionY, movement.positionZ);
  }

  private void trackMovement(
    User user, PacketSendEvent event, Entity entity, double before, boolean confirmsPosition, EmptyFeedbackCallback update
  ) {
    if (entity instanceof MountEntity && MountInterpolation.supported(user.protocolVersion()) && event.packet() instanceof EntityPositionPath.Grounded) {
      MountEntity mount = (MountEntity) entity;
      boolean grounded = ((EntityPositionPath.Grounded) event.packet()).onGround();
      EmptyFeedbackCallback positionUpdate = update;
      update = () -> {
        positionUpdate.success();
        if (user.meta().movement().vehicle() != mount) {
          mount.noteGround(grounded);
        }
      };
    }
    trackPosition(user, event, entity, before, confirmsPosition, update);
  }

  private void trackPosition(
    User user, PacketSendEvent event, Entity entity, double before, boolean confirmsPosition, EmptyFeedbackCallback update
  ) {
    boolean traced = entity.tracingEnabled();
    // Even outside normal tracing coverage, the client must confirm the new endpoint.
    if (!entity.typeData().isLivingEntity() || (!traced && !entity.pistonPositionUncertain())) {
      entity.untracedMovementGeneration++;
      observeHitboxChanges(user, entity, update::success);
      entity.clientSynchronized = false;
      return;
    }
    int options = entity.distanceToPlayerCache < 6 ? TRACER_ENTITY_IS_NEAR : TRACER_ENTITY_IS_FAR;
    if (before < 8) {
      double after = distanceToPlayer(user, entity);
      if (after < 8 && after != before) {
        options |= after < before ? TRACER_ENTITY_MOVED_CLOSER : TRACER_ENTITY_MOVED_FARTHER;
      }
    }
    boolean absolute = event.packetType() == ENTITY_TELEPORT || event.packetType() == ENTITY_POSITION_SYNC;
    long generation = entity.untracedMovementGeneration;
    Modules.feedback().synchronize(user, event, () -> {
      if (entity.untracedMovementGeneration != generation) {
	      return;
      }
      entity.verifiedPosition = false;
      observeMovement(user, entity, traced, () -> {
        update.success();
        if (confirmsPosition) {
	        entity.confirmPositionAfterPiston();
        }
        if (absolute) {
	        entity.clientSynchronized = true;
        }
      });
    }, entity.feedbackTracker(), options);
  }

  private void nayoroEntitySpawn(User user, Entity entity) {
    Nayoro nayoro = Modules.nayoro();
    if (!nayoro.recordingActiveFor(user) || user.meta().connection().serverEntityById(entity.entityId()) != entity) {
      return;
    }
    // Periodic coverage can start long after a living entity actually spawned.
    Boolean initialSnapshot = entity.typeData().isEndCrystal() ? Boolean.FALSE : null;
    SampleTypes.emitEntitySpawn(entity, initialSnapshot, event -> nayoro.emit(user, event));
  }

  private void nayoroEntityDespawn(User user, Entity entity) {
    Nayoro nayoro = Modules.nayoro();
    if (!nayoro.recordingActiveFor(user)) {
      return;
    }
    // A delayed removal of a traced entity must not remove a crystal reusing its ID.
    Entity current = user.meta().connection().serverEntityById(entity.entityId());
    if (!entity.typeData().isEndCrystal() && current != null && current.typeData().isEndCrystal()) {
      return;
    }
    EntityRemoveEvent event = new EntityRemoveEvent(entity.entityId());
    nayoro.emit(user, event);
  }

  private static void observeMovement(User user, Entity entity, boolean sample, Runnable update) {
    if (!sample || !recordingEntity(user, entity)) {
      observeHitboxChanges(user, entity, update);
      return;
    }
    // An acknowledgement can change only the interpolation target. Compare displayed values
    // across this update so a later packet never repeats the previous tick's change flags.
    Entity.EntityPositionContext position = entity.position;
    double x = position.posX, y = position.posY, z = position.posZ;
    Rotation before = entity.rotation();
    observeHitboxChanges(user, entity, update);
    Rotation after = entity.rotation();
    Modules.nayoro().emit(user, new EntityMoveEvent(
      entity.entityId(), position.posX, position.posY, position.posZ, x, y, z,
      after.yaw(), after.pitch(), before.yaw(), before.pitch()
    ));
  }

  Entity processEntitySpawn(User user, int entityId, EntityTypeData type, Position spawn, boolean player) {
    Entity entity = Entity.create(entityId, type, player, user.protocolVersion());
    Entity previous = beginSpawn(user, entity, spawn, null);
    confirmSpawn(user, entity, previous);
    return entity;
  }

  private @Nullable Entity beginSpawn(User user, Entity entity, Position spawn, @Nullable Rotation rotation) {
    entity.spawnAt(spawn, user.protocolVersion());
    entity.setSpawnRotation(rotation);
    Entity previous = user.meta().connection().enterServerEntity(entity);
    if (previous != null) {
      beginRemoval(user, previous);
    }
    if (entity.typeData().isEndCrystal()) {
      nayoroEntitySpawn(user, entity);
    }
    return previous;
  }

  private void confirmSpawn(User user, Entity entity, @Nullable Entity previous) {
    // The vanilla client discards a previous occupant of the ID even without a destroy packet.
    if (previous != null) {
      confirmRemoval(user, previous);
    }
    user.meta().connection().enterClientEntity(entity);
    StaticEntityCollisions.enterEntitySpawn(user, entity);
    if (user.receives(MessageChannel.DEBUG_HITBOX_CHANGES) && user.protocolVersion() >= VER_1_19_4) {
      DebugBoxRenderer debugBoxes = Modules.debugBoxes();
	    debugBoxes.recordHitboxChange(
		    user, entity,
		    new Entity.HitboxChange(null, entity.boundingBox(), Entity.HitboxChange.Cause.SPAWN, null)
	    );
    }
  }

  private static void observeHitboxChanges(User user, Entity entity, Runnable action) {
    EntityTypeData before = entity.typeData();
    DebugBoxRenderer debugBoxes = user.receives(MessageChannel.DEBUG_HITBOX_CHANGES)
      && user.protocolVersion() >= VER_1_19_4 ? Modules.debugBoxes() : null;
    if (debugBoxes == null) {
      action.run();
    } else {
      entity.observeHitboxChanges(change -> debugBoxes.recordHitboxChange(user, entity, change), action);
    }

    // refreshDimensions replaces the type data only when width or height changes.
    EntityTypeData after = entity.typeData();
    if (after != before && after != null && recordingEntity(user, entity)) {
      Modules.nayoro().emit(user, new EntitySizeChangeEvent(entity.entityId(), SampleTypes.hitboxSize(after.size())));
    }
  }

  private static void emitShieldChange(User user, Entity entity, @Nullable PlayerHand before) {
    PlayerHand after = entity.blockingHand();
    if (before != after && recordingEntity(user, entity)) {
      Modules.nayoro().emit(user, new EntityShieldBlockingEvent(entity.entityId(), SampleTypes.hand(after)));
    }
  }

  private static boolean recordingEntity(User user, Entity entity) {
    // Samples carry only an ID, so a delayed callback must still identify the same spawn in both views.
    ConnectionMetadata connection = user.meta().connection();
    return entity.tracingEnabled() && connection.serverEntityById(entity.entityId()) == entity
      && connection.clientEntityById(entity.entityId()) == entity
      && Modules.nayoro().recordingActiveFor(user);
  }

  @OnSend(priority = LATER)
  public void receiveEntityStatus(User user, EntityStatusPacket packet, PacketSendEvent event) {
    if (event.isCancelled()) {
	    return;
    }
    Byte status = packet.status();
    if (status == null || (status != 3 && status != 55)) {
	    return;
    }
    Entity entity = user.meta().connection().serverEntityById(packet.entityId());
    if (entity == null) {
	    return;
    }

    // Since 1.16 the server can send a hand swap in place of two equipment entries.
    if (status == 55) {
      if (entity.hasTypeData() && entity.typeData().isLivingEntity()
        && user.protocolVersion() >= VER_1_16 && entity.entityId() != user.entityId()) {
        synchronizeEquipment(user, event, entity, Arrays.asList(Slot.MAIN_HAND, Slot.OFF_HAND), entity::swapHandEquipment);
      }
      return;
    }

    if (entity.clientSynchronized && entity.tracingEnabled()) {
      Modules.feedback().synchronize(user, event, entity::applyDeathStatus, entity.feedbackTracker(), 0);
    } else {
      entity.applyDeathStatus();
    }
  }

  @OnSend(priority = LATER)
  public void sendEntityEquipment(User user, EntityEquipmentPacket packet, PacketSendEvent event) {
    if (event.isCancelled() || packet.entityId() == user.entityId()) {
      return;
    }
    Entity entity = user.meta().connection().serverEntityById(packet.entityId());
    if (entity == null || !entity.hasTypeData() || !entity.typeData().isLivingEntity()) {
      return;
    }

    if (!entity.isPlayer && user.protocolVersion() < VER_1_9) {
      return;
    }

    Map<Slot, ItemStack> changes = new LinkedHashMap<>();
    for (EntityEquipmentPacket.Entry entry : packet.equipment()) {
      EntityEquipmentPacket.Slot controlSlot = entity instanceof HappyGhastEntity
        ? EntityEquipmentPacket.Slot.BODY : EntityEquipmentPacket.Slot.SADDLE;
      if (entity instanceof Mountable && entry.slot() == controlSlot) {
        Mountable mount = (Mountable) entity;
        boolean saddled = !entry.empty();
        Modules.feedback().synchronize(user, event, () -> mount.setSaddled(saddled));
        continue;
      }
      Slot slot = SampleTypes.equipmentSlot(entry.slot());
      if (slot == null) {
        continue;
      }
      if (!entity.isPlayer && slot != Slot.MAIN_HAND && slot != Slot.OFF_HAND) {
        continue;
      }
      changes.put(slot, entry.item());
    }
    if (!changes.isEmpty()) {
      synchronizeEquipment(user, event, entity, changes.keySet(), () -> changes.forEach(entity::setEquipment));
    }
  }

  private void synchronizeEquipment(
    User user, PacketSendEvent event, Entity entity, Collection<Slot> slots, EmptyFeedbackCallback update
  ) {
    Modules.feedback().synchronize(user, event, () -> {
      PlayerHand before = entity.blockingHand();
      update.success();
      if (entity.isPlayer && recordingEntity(user, entity)) {
        for (Slot slot : slots) {
          Modules.nayoro().emit(user, new EntityEquipmentEvent(entity.entityId(), slot, entity.equipment(slot)));
        }
      }
      emitShieldChange(user, entity, before);
    });
  }

  @OnSend(priority = LATER)
  public void receiveEntityMetadata(User user, EntityMetadataPacket packet, PacketSendEvent event) {
    if (event.isCancelled() || packet.entityId() == user.entityId()) {
	    return;
    }
    Entity entity = user.meta().connection().serverEntityById(packet.entityId());
    if (entity == null) {
	    return;
    }

    EntityTypeData type = entity.typeData();
    if (type == null) {
	    return;
    }
    if (isFireworkRocket(type)) {
      handleFirework(user, packet, event);
    } else if (type.isLivingEntity()) {
      applyLivingMetadata(user, entity, packet, event);
      if (entity instanceof ItemSteeredEntity && packet instanceof EntityMetadataEntries) {
        ItemSteeredEntity mount = (ItemSteeredEntity) entity;
        Byte flags = packet.mobFlags();
        if (flags != null) {
          Modules.feedback().synchronize(user, event, () -> mount.setNoAi((flags & 1) != 0));
        }
        ((EntityMetadataEntries) packet).collectMetadata(user.protocolVersion(), type, (index, field, value, description) -> {
          if (field == null) {
            return;
          }
          if ("boost_time".equals(field.key) && value instanceof Integer) {
            mount.beginBoost();
            Modules.feedback().synchronize(user, event, () -> mount.confirmBoost((Integer) value));
          } else if ("saddle".equals(field.key) && value instanceof Boolean && user.protocolVersion() < VER_1_21_5) {
            Modules.feedback().synchronize(user, event, () -> mount.setSaddled((Boolean) value));
          }
        });
      } else if ((entity instanceof DashingMountEntity || entity instanceof HappyGhastEntity)
        && packet instanceof EntityMetadataEntries) {
        ((EntityMetadataEntries) packet).collectMetadata(user.protocolVersion(), type, (index, field, value, description) -> {
          if (field == null) {
            return;
          }
          if (entity instanceof CamelEntity && "last_pose_change_tick".equals(field.key) && value instanceof Long) {
            Modules.feedback().synchronize(user, event, () -> ((CamelEntity) entity).setLastPoseChange((Long) value));
          } else if (entity instanceof DashingMountEntity && "dash".equals(field.key) && value instanceof Boolean) {
            Modules.feedback().synchronize(user, event, () -> ((DashingMountEntity) entity).syncDashing((Boolean) value));
          } else if (entity instanceof HappyGhastEntity && "stays_still".equals(field.key) && value instanceof Boolean) {
            Modules.feedback().synchronize(user, event, () -> ((HappyGhastEntity) entity).setStaysStill((Boolean) value));
          }
        });
      } else if (entity instanceof HorseEntity) {
        HorseEntity horse = (HorseEntity) entity;
        HorsePassengerAttachment attachment = horse.horseAttachment();
        Boolean baby = packet.baby(type);
        Boolean rearing = packet.horseRearing();
        Boolean saddled = packet instanceof EntityMetadataWirePacket.WithHorseSaddleFlag
          ? ((EntityMetadataWirePacket.WithHorseSaddleFlag) packet).horseSaddled() : null;
        Byte mobFlags = packet.mobFlags();
        if (rearing != null || saddled != null || attachment != null && (baby != null || mobFlags != null)) {
          Modules.feedback().synchronize(user, event, () -> horse.updateHorseMetadata(saddled, rearing, baby, mobFlags));
        }
      }
    }
  }

  @OnSend(priority = LATER)
  public void sendLegacyBedUse(User user, BedUsePacket packet, PacketSendEvent event) {
    if (!event.isCancelled()) {
	    updateLegacySleep(user, packet.entityId(), true);
    }
  }

  @OnSend(priority = LATER)
  public void sendEntityAnimation(User user, EntityAnimationPacket packet, PacketSendEvent event) {
    if (event.isCancelled()) {
      return;
    }
    EntityAnimation animation = packet.animation();
    if (animation == EntityAnimation.WAKEUP) {
      updateLegacySleep(user, packet.entityId(), false);
    } else if (animation == EntityAnimation.SWING || animation == EntityAnimation.SWING_OFFHAND) {
      PlayerHand hand = animation == EntityAnimation.SWING ? PlayerHand.MAIN_HAND : PlayerHand.OFF_HAND;
      recordSwing(user, event, packet.entityId(), hand);
    }
  }

  @OnSend(priority = LATER)
  public void sendSwingAnimation(User user, SwingAnimationPacket packet, PacketSendEvent event) {
    if (!event.isCancelled() && packet.animation() != SwingAnimationPacket.Animation.NONE) {
      recordSwing(user, event, packet.entityId(), packet.hand());
    }
  }

  private void recordSwing(User user, PacketSendEvent event, int id, @Nullable PlayerHand hand) {
    if (hand == null || id == user.entityId()) {
      return;
    }
    Entity entity = user.meta().connection().serverEntityById(id);
    if (entity == null || !entity.isPlayer || !recordingEntity(user, entity)) {
      return;
    }
    Modules.feedback().synchronize(user, event, () -> {
      if (recordingEntity(user, entity)) {
        Modules.nayoro().emit(user, new EntitySwingEvent(id, SampleTypes.hand(hand)));
      }
    });
  }

  private void updateLegacySleep(User user, int id, boolean sleeping) {
    int protocol = user.protocolVersion();
    if (protocol >= VER_1_14 || id == user.entityId()) {
      return;
    }
    Entity entity = user.meta().connection().serverEntityById(id);
    if (entity != null && entity.isPlayer) {
      observeHitboxChanges(user, entity, () -> entity.updateLegacySleep(protocol, sleeping));
    }
  }

  @OnSend(priority = LATER)
  public void sendEntityScale(User user, EntityAttributesPacket packet, PacketSendEvent event) {
    if (event.isCancelled()) {
      return;
    }
    Entity entity = user.meta().connection().serverEntityById(packet.entityId());
    if (entity == null) {
      return;
    }
    List<Attribute> updates = packet.attributes();
    if (entity instanceof Mountable) {
      Mountable mount = (Mountable) entity;
      Modules.feedback().synchronize(user, event, () -> mount.attributes().updateWireAttributes(updates));
    }
    int protocol = user.protocolVersion();
    if (protocol < VER_1_20_5 || !entity.hasTypeData() || !entity.typeData().isLivingEntity()) {
      return;
    }
    for (Attribute attribute : updates) {
      if (AttributeType.byWireKey(attribute.attributeKey(), protocol) == AttributeType.SCALE) {
        double scale = AttributeInstance.fromSnapshot(AttributeType.SCALE, protocol, attribute).value();
        if (entity.isPlayer && scale < entity.interactionScale()) {
          Modules.feedback().synchronize(user, event, entity.retainInteractionScale());
        }
        observeHitboxChanges(user, entity, () -> entity.updateScale(protocol, scale));
        HorsePassengerAttachment attachment = entity instanceof HorseEntity ? ((HorseEntity) entity).horseAttachment() : null;
        if (attachment != null) {
          Modules.feedback().synchronize(user, event, () -> attachment.setScale(scale));
        }
      }
    }
  }

  @OnSend(priority = LATER)
  public void trackIdleMountVelocity(User user, EntityVelocityPacket packet, PacketSendEvent event) {
    if (!MountInterpolation.supported(user.protocolVersion()) || event.isCancelled()) {
      return;
    }
    Entity entity = user.meta().connection().serverEntityById(packet.entityId());
    if (entity instanceof MountEntity && user.meta().movement().vehicle() != entity) {
      Motion motion = packet.copyMotion();
      Modules.feedback().synchronize(user, event, () -> {
        if (user.meta().movement().vehicle() != entity) {
          ((MountEntity) entity).setIdleMotion(motion);
        }
      });
    }
  }

  public static void updateMount(User user, PacketSendEvent event, int entityId, Consumer<Mountable> update) {
    Entity entity = user.meta().connection().serverEntityById(entityId);
    if (entity instanceof Mountable) {
      Modules.feedback().synchronize(user, event, () -> update.accept((Mountable) entity));
    }
  }

  // AFTER/LAST sees the forwarded values and runs after the spawn creates its tracked entity.
  @OnSend(priority = LAST)
  public void collectEntityMetadata(User user, EntityMetadataEntries packet) {
    Entity entity = user.meta().connection().serverEntityById(packet.entityId());
    if (entity == null || !entity.hasTypeData()) {
      return;
    }
    observeHitboxChanges(user, entity, () -> entity.applyMetadataEntries(packet, user.protocolVersion()));
  }

  private void applyLivingMetadata(User user, Entity entity, EntityMetadataPacket packet, PacketSendEvent event) {
    MovementMetadata movement = user.meta().movement();
    boolean shulkerPeek = entity.typeData().isShulker() && packet.shulkerPeek() != null
      && entity.position.toPosition().distance(movement.positionX, movement.positionY, movement.positionZ) < 2;
    Float health = packet.health();
    Byte livingFlags = user.protocolVersion() >= VER_1_9 ? packet.livingFlags() : null;
    boolean traceHealth = health != null && entity.clientSynchronized && entity.tracingEnabled();
    if (health != null && !traceHealth) {
	    entity.health = health;
    }
    if (!traceHealth && !shulkerPeek && livingFlags == null) {
	    return;
    }

    Modules.feedback().synchronize(user, event, () -> {
      if (livingFlags != null) {
        PlayerHand before = entity.blockingHand();
        entity.setLivingFlags(livingFlags);
        emitShieldChange(user, entity, before);
      }
      if (traceHealth) {
	      entity.health = health;
      }
      if (shulkerPeek) {
        int y = (int) entity.position.posY;
        movement.lowestShulkerY = Math.min(movement.lowestShulkerY, y - 1);
        movement.highestShulkerY = Math.max(movement.highestShulkerY, y + 1);
        movement.shulkerXToleranceRemaining = 20;
        movement.shulkerYToleranceRemaining = 20;
        movement.shulkerZToleranceRemaining = 20;
      }
    }, traceHealth ? entity.feedbackTracker() : null, 0);
  }

  private static boolean isFireworkRocket(EntityTypeData type) {
    return type != null && type.name().contains("Firework");
  }

  private void handleFirework(User user, EntityMetadataPacket packet, PacketSendEvent event) {
    OptionalInt attached = packet.attachedEntityId();
    if (attached == null || !attached.isPresent() || attached.getAsInt() != user.entityId()) {
	    return;
    }
    MovementMetadata movement = user.meta().movement();
    if (movement.pose() != Pose.FALL_FLYING && !(user.protocolVersion() >= VER_1_14 && movement.gliding)) {
	    return;
    }

    int rocketId = packet.entityId();
    if (movement.beginFireworkRocketAttachment(rocketId)) {
      int power = user.meta().inventory().fireworkPower();
      Modules.feedback().synchronize(user, event, () -> {
        movement.confirmFireworkRocketAttachment(rocketId);
        movement.fireworkRocketsPower = power;
      });
    }
  }

}

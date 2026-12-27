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
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.block.collision.entity.StaticEntityCollisions;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.executor.task.Tasks;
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
import de.jpx3.intave.packet.wire.entity.EntityPositionPath;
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
import it.unimi.dsi.fastutil.ints.IntList;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import javax.annotation.Nullable;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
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
  private final EntityTypeResolver entityTypeResolver;
  private final EntityMountTracker mountTracker = new EntityMountTracker();
  private final PeriodicEntityCoverageSelector coverageSelector;
//  private final PeriodicTickedEntitySelector tickedEntitySelector;

  public EntityTracker() {
    this(new EntityTypeResolver());
  }

  EntityTracker(EntityTypeResolver entityTypeResolver) {
    this.entityTypeResolver = entityTypeResolver;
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
      user.meta().connection().pendingEntityMoves().remove(packet.entityId());
      return;
    }
    boolean player = "Player".equals(type.name());
    UUID uuid = packet.entityUuid();
    String playerName = player ? user.meta().connection().playerProfileNames.get(uuid) : null;
    if (packet instanceof NamedEntitySpawnPacket) {
      String name = ((NamedEntitySpawnPacket) packet).profileName();
      if (name != null) playerName = name;
    }
    Entity entity = new Entity(packet.entityId(), type, player, uuid, playerName);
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
    processEntitySpawn(user, entity, packet.position(), rotation);
  }

  @OnSend(stage = AFTER)
  public void sentVelocity(User user, EntityVelocityPacket packet) {
    if (user.protocolVersion() > VER_1_8 || packet.entityId() == user.entityId()) {
      return;
    }
    Entity entity = entityByIdentifier(user, packet.entityId());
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
    Entity.Destroyed marker = new Entity.Destroyed();
    int[] markedIds = new int[packet.entityCount()];
    IntList detachedRockets = new IntArrayList();
    ConnectionMetadata connection = user.meta().connection();
    for (int i = 0; i < markedIds.length; i++) {
      int id = packet.entityId(i);
      Entity removed = connection.markForDeletion(id, marker);
      markedIds[i] = id;
      processEntityDestroy(user, id, removed, detachedRockets);
    }
    if (!detachedRockets.isEmpty()) {
      Modules.feedback().synchronize(user, event, () -> {
        for (int i = 0; i < detachedRockets.size(); i++) {
          user.meta().movement().confirmFireworkRocketDetachment(detachedRockets.getInt(i));
        }
      });
    }
    scheduleFeedback(user, () -> scheduleFeedback(user, () -> connection.removeEntitiesIfMarked(markedIds, marker)));
  }

  private void scheduleFeedback(User user, EmptyFeedbackCallback callback) {
    Synchronizer.synchronize(user, () -> Modules.feedback().synchronize(user, callback));
  }

  private void processEntityDestroy(User user, int entityId, Entity entity, IntList detachedRockets) {
    AttackMetadata attackData = user.meta().attack();
    ConnectionMetadata connection = user.meta().connection();
    MovementMetadata movementData = user.meta().movement();

    if (entity != null && movementData.ridingEntity() == entity) {
      movementData.dismountRidingEntity("Entity Destroy");
    }
    if (entity != null && isFireworkRocket(entity.typeData())
      && movementData.beginFireworkRocketDetachment(entityId)) {
      detachedRockets.add(entityId);
    }

    if (entity != null) {
      StaticEntityCollisions.enterEntityDespawn(user, entity);
    }

    if (attackData.lastAttackedEntity() != null && attackData.lastAttackedEntityID() == entityId) {
      attackData.nullifyLastAttackedEntity();
    }

    mountTracker.removeEntity(connection, entityId, entity);

    if (IntaveControl.DEBUG_ENTITY_TRACKING && entity != null) {
      EntityTypeData typeData = entity.typeData();
      user.sendMessage(ChatColor.RED + typeData.name() + "/" + typeData.typeId() + " as " + entity.entityId());
    }
  }

  @OnReceive(stage = BEFORE, priority = NORMAL)
  public void receiveMovement(User user, OncePerTick packet, PacketReceiveEvent event) {
    MovementMetadata movement = user.meta().movement();
    if (event.isCancelled() || !movement.ticksTrackedEntities(packet)) {
	    return;
    }
    ConnectionMetadata synchronizeData = user.meta().connection();
    Collection<Entity> entities = synchronizeData.entitiesForClientTick();
    for (Entity entity : entities) {
      observeMovement(user, entity, entity.isInterpolating(), () -> entity.onUpdate(synchronizeData.relativeEntityTickSpeed()));

      if (!movement.isRiding(entity.entityId())) continue;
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
      } else if (entity.hasTypeData() && entity.typeData().isBoat()
        && synchronizeData.isSecondaryPassenger(entity.entityId(), user.entityId())) {
        // Only the first rider sends vehicle moves. The other rider may take over on the next tick.
        movement.syncBoatPassengerPosition(entity.position.toPosition());
      }
    }
    // The client ticks piston block entities after interpolating remote entities.
    synchronizeData.entityPistons.tick(entities);
  }

  @OnSend(priority = LATER)
  public void sendTickingState(User user, TickingStatePacket packet, PacketSendEvent event) {
    if (event.isCancelled() || user.protocolVersion() < VER_26_3) return;
    float rate = packet.tickRate();
    boolean frozen = packet.frozen();
    Modules.feedback().synchronize(user, event, () -> user.meta().connection().setEntityTickingState(rate, frozen));
  }

  @OnSend(priority = LATER)
  public void sendTickingStep(User user, TickingStepPacket packet, PacketSendEvent event) {
    if (event.isCancelled() || user.protocolVersion() < VER_26_3) return;
    int ticks = packet.ticks();
    Modules.feedback().synchronize(user, event, () -> user.meta().connection().setFrozenTicksToRun(ticks));
  }

  @OnSend(priority = LATER)
  public void discardPositionRecoveries(User user, RespawnPacket packet, PacketSendEvent event) {
    if (!event.isCancelled()) {
	    user.meta().connection().pendingEntityMoves().clear();
    }
  }

  @OnSend(priority = LATER)
  public void receiveEntityMovement(User user, EntityRelativeMovement packet, PacketSendEvent event) {
    if (event.isCancelled()) {
	    return;
    }
    Entity entity = entityByIdentifier(user, packet.entityId());
    int protocol = user.protocolVersion();
    boolean hasPosition = event.packetType() != ENTITY_LOOK;
    if (entity instanceof Entity.Destroyed) return;
    Rotation rotation = packet instanceof Rotated ? ((Rotated) packet).rotation() : null;
    EntityPositionPath.TimedDeltas timedDeltas = packet instanceof EntityPositionPath.TimedDeltas
      ? (EntityPositionPath.TimedDeltas) packet : null;
    int[] offsets = timedDeltas != null ? timedDeltas.snapshotTickOffsets() : null;
    boolean startImmediately = timedDeltas != null && timedDeltas.startImmediately();
    if (entity == null) {
      Queue<Consumer<Entity>> moves = user.meta().connection().pendingEntityMoves().get(packet.entityId());
      if (moves == null) {
	      return;
      }
      RawVector3d[] deltas = new RawVector3d[packet.stepCount()];
      for (int i = 0; i < deltas.length; i++) {
	      deltas[i] = packet.delta(i);
      }
      moves.add(recovered -> recovered.prepareRelativeMove(deltas.length, i -> deltas[i], offsets,
        startImmediately, rotation, protocol, hasPosition).success());
      return;
    }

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
    Entity entity = entityByIdentifier(user, packet.entityId());
    if (entity instanceof Entity.Destroyed) return;
    boolean teleport = event.packetType() == ENTITY_TELEPORT;
    int protocol = user.protocolVersion();
    EntityPositionPath.AbsoluteMovement movement = packet instanceof EntityPositionPath.AbsoluteMovement
      ? (EntityPositionPath.AbsoluteMovement) packet : null;
    EntityPositionPath path = movement == null ? null : movement.snapshotPath();
    UnaryOperator<Rotation> rotation = movement == null ? UnaryOperator.identity() : movement.snapshotRotationUpdate();
    UnaryOperator<Position> position = packet.snapshotPositionUpdate();
    Function<Entity, EmptyFeedbackCallback> prepare = target -> target.preparePosition(user, position, path, rotation, protocol, teleport);
    if (entity == null) {
      if (packet.entityId() >= 0) {
        prepareEntityPosition(user, packet.entityId(), prepare);
      }
      return;
    }
    double before = distanceToPlayer(user, entity);
    // A relative teleport can inherit the displaced position on one or more axes.
    trackMovement(user, event, entity, before, movement == null || !movement.hasRelativePosition(), prepare.apply(entity));
  }

  private void prepareEntityPosition(User user, int id, Function<Entity, EmptyFeedbackCallback> prepare) {
    ConnectionMetadata connection = user.meta().connection();
    int protocol = user.protocolVersion();
    Queue<Consumer<Entity>> moves = connection.pendingEntityMoves().computeIfAbsent(id, ignored -> new ArrayDeque<>());
    moves.add(entity -> prepare.apply(entity).success());
    if (moves.size() > 1) {
	    return;
    }

    CompletableFuture.supplyAsync(
      () -> readServerEntity(user.player(), id, protocol), task -> Synchronizer.synchronize(user, task)
    ).thenCompose(result -> result).whenCompleteAsync((entity, failure) -> {
      if (!connection.pendingEntityMoves().remove(id, moves)) {
	      return;
      }
      if (failure != null) {
        IntaveLogger.logger().error("Unable to recover entity " + id, failure);
        return;
      }
      if (entity == null || connection.entityBy(id) != null) {
	      return;
      }
      for (Consumer<Entity> move : moves) {
	      move.accept(entity);
      }
      entity.initializeRecoveredAttachment();
      entity.clientSynchronized = false;
      registerEntity(user, entity);
    }, user.binding().eventLoop());
  }

  private CompletableFuture<Entity> readServerEntity(Player observer, int id, int protocol) {
    if (!observer.isOnline()) {
	    return CompletableFuture.completedFuture(null);
    }
    World world = observer.getWorld();
    org.bukkit.entity.Entity target = entityTypeResolver.findServerEntity(world, id);
    if (target == null) {
	    return CompletableFuture.completedFuture(null);
    }
    return Tasks.readOnEntityRegion(target, () -> {
      if (!target.isValid() || target.getWorld() != world) {
	      return null;
      }
      EntityTypeData type = entityTypeResolver.entityTypeDataOfBukkitEntity(target, protocol);
      if (type == null) return null;
      boolean player = target instanceof Player;
      Entity entity = new Entity(id, type, player, target.getUniqueId(), player ? target.getName() : null);
      Location location = target.getLocation();
      entity.spawnAt(Position.of(location), protocol);
      entity.setSpawnRotation(new Rotation(location.getYaw(), location.getPitch()));
      entityTypeResolver.recoverDimensions(target, entity, protocol);
      if (target instanceof LivingEntity) {
	      entity.health = (float) ((LivingEntity) target).getHealth();
      }
      return entity;
    });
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
        if (confirmsPosition) entity.confirmPositionAfterPiston();
        if (absolute) entity.clientSynchronized = true;
      });
    }, entity.feedbackTracker(), options);
  }

  private void nayoroEntitySpawn(User user, Entity entity) {
    Nayoro nayoro = Modules.nayoro();
    if (!nayoro.recordingActiveFor(user)) {
      return;
    }
    SampleTypes.emitEntitySpawn(entity, event -> nayoro.emit(user, event));
  }

  private void nayoroEntityDespawn(User user, Entity entity) {
    Nayoro nayoro = Modules.nayoro();
    if (!nayoro.recordingActiveFor(user)) {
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
    return processEntitySpawn(user, new Entity(entityId, type, player), spawn, null);
  }

  private Entity processEntitySpawn(User user, Entity entity, Position spawn, @Nullable Rotation rotation) {
    entity.spawnAt(spawn, user.protocolVersion());
    entity.setSpawnRotation(rotation);
    registerEntity(user, entity);
    if (user.receives(MessageChannel.DEBUG_HITBOX_CHANGES) && user.protocolVersion() >= VER_1_19_4) {
      DebugBoxRenderer debugBoxes = Modules.debugBoxes();
      if (debugBoxes != null) {
        debugBoxes.recordHitboxChange(
          user, entity,
          new Entity.HitboxChange(null, entity.boundingBox(), Entity.HitboxChange.Cause.SPAWN, null)
        );
      }
    }
    return entity;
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
    // A pending acknowledgement may belong to a previous spawn with the same id.
    return entity.tracingEnabled() && entityByIdentifier(user, entity.entityId()) == entity
      && Modules.nayoro().recordingActiveFor(user);
  }

  private void registerEntity(User user, Entity entity) {
    user.meta().connection().enterEntity(entity);
    StaticEntityCollisions.enterEntitySpawn(user, entity);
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
    Entity entity = entityByIdentifier(user, packet.entityId());
    if (entity == null || entity instanceof Entity.Destroyed) {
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
    Entity entity = entityByIdentifier(user, packet.entityId());
    if (entity == null || !entity.hasTypeData() || !entity.typeData().isLivingEntity()) {
      return;
    }

    if (!entity.isPlayer && user.protocolVersion() < VER_1_9) {
      return;
    }

    Map<Slot, ItemStack> changes = new LinkedHashMap<>();
    for (EntityEquipmentPacket.Entry entry : packet.equipment()) {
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
    Entity entity = entityByIdentifier(user, packet.entityId());
    if (entity == null || entity instanceof Entity.Destroyed) {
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
      Boolean baby = packet.baby(type);
      HorsePassengerAttachment attachment = entity.horseAttachment();
      if (attachment != null) {
        Boolean rearing = packet.horseRearing();
        Byte mobFlags = packet.mobFlags();
        if (rearing != null || baby != null || mobFlags != null) {
          Modules.feedback().synchronize(user, event, () -> attachment.updateMetadata(rearing, baby, mobFlags));
        }
      }
    }
  }

  @OnSend(priority = LATER)
  public void sendLegacyBedUse(User user, BedUsePacket packet, PacketSendEvent event) {
    if (!event.isCancelled()) updateLegacySleep(user, packet.entityId(), true);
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
    Entity entity = entityByIdentifier(user, id);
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
    if (protocol >= VER_1_14 || id == user.entityId()) return;
    Entity entity = entityByIdentifier(user, id);
    if (entity != null) {
      observeHitboxChanges(user, entity, () -> entity.updateLegacySleep(protocol, sleeping));
    } else {
      Queue<Consumer<Entity>> recovery = user.meta().connection().pendingEntityMoves().get(id);
      if (recovery != null) recovery.add(target -> target.updateLegacySleep(protocol, sleeping));
    }
  }

  @OnSend(priority = LATER)
  public void sendEntityScale(User user, EntityAttributesPacket packet, PacketSendEvent event) {
    int protocol = user.protocolVersion();
    if (event.isCancelled() || protocol < VER_1_20_5) return;
    Entity entity = entityByIdentifier(user, packet.entityId());
    if (entity != null && (!entity.hasTypeData() || !entity.typeData().isLivingEntity())) return;
    Queue<Consumer<Entity>> recovery = user.meta().connection().pendingEntityMoves().get(packet.entityId());
    if (entity == null && recovery == null) return;
    for (Attribute attribute : packet.attributes()) {
      if (AttributeType.byWireKey(attribute.attributeKey(), protocol) == AttributeType.SCALE) {
        double scale = AttributeInstance.fromSnapshot(AttributeType.SCALE, protocol, attribute).value();
        if (entity == null) {
          recovery.add(target -> target.updateScale(protocol, scale));
          continue;
        }
        if (entity.isPlayer && scale < entity.interactionScale()) {
          Modules.feedback().synchronize(user, event, entity.retainInteractionScale());
        }
        observeHitboxChanges(user, entity, () -> entity.updateScale(protocol, scale));
        HorsePassengerAttachment attachment = entity.horseAttachment();
        if (attachment != null) Modules.feedback().synchronize(user, event, () -> attachment.setScale(scale));
      }
    }
  }

  // AFTER/LAST sees the forwarded values and runs after the spawn creates its tracked entity.
  @OnSend(priority = LAST)
  public void collectEntityMetadata(User user, EntityMetadataEntries packet) {
    Entity entity = entityByIdentifier(user, packet.entityId());
    int protocol = user.protocolVersion();
    if (entity == null) {
      Queue<Consumer<Entity>> recovery = user.meta().connection().pendingEntityMoves().get(packet.entityId());
      if (recovery != null) {
        EntityMetadataEntries snapshot = packet.snapshot(protocol);
        recovery.add(target -> target.applyMetadataEntries(snapshot, protocol));
      }
    } else if (!(entity instanceof Entity.Destroyed) && entity.hasTypeData()) {
      observeHitboxChanges(user, entity, () -> entity.applyMetadataEntries(packet, protocol));
    }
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

  @Nullable
  public static Entity entityByIdentifier(User user, int entityID) {
    return user.meta().connection().entityBy(entityID);
  }
}

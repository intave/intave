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

import ac.intave.samples.event.EntityMoveEvent;
import ac.intave.samples.event.EntityRemoveEvent;
import ac.intave.samples.event.EntitySpawnEvent;
import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.block.collision.entity.StaticEntityCollisions;
import de.jpx3.intave.check.movement.physics.environment.Pose;
import de.jpx3.intave.entity.size.HitboxSize;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.feedback.EmptyFeedbackCallback;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.module.nayoro.SampleTypes;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.entity.EntityPositionPath;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AttackMetadata;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import de.jpx3.intave.user.meta.InventoryMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.world.Particles;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import org.bukkit.ChatColor;
import org.bukkit.World;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.List;
import java.util.OptionalInt;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import static de.jpx3.intave.check.movement.physics.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.module.feedback.FeedbackOptions.*;
import static de.jpx3.intave.packet.ListenerPriority.LATER;
import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_14;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_26_3;

public final class EntityTracker extends Module {
  /*
   TODO: maybe remove entities when their live gets below 0 for 20 ticks. Or debug if entities gets really removed in some kind of root command
   */
  private final EntityTypeResolver entityTypeResolver;
  private final EntityMountTracker mountTracker = new EntityMountTracker();
  private final PeriodicEntityCoverageSelector coverageSelector;
//  private final PeriodicTickedEntitySelector tickedEntitySelector;

  private final boolean NEW_POSITION_PROCESSING_1_9 = MinecraftVersions.VER1_9_0.atOrAbove();

  public EntityTracker() {
    this(new EntityTypeResolver());
  }

  EntityTracker(EntityTypeResolver entityTypeResolver) {
    this.entityTypeResolver = entityTypeResolver;
    this.coverageSelector = PeriodicEntityCoverageSelector.builder()
      .withRefreshIntervalInSeconds(1)
      .withDistanceRequirement(16)
      .withMaxTracedEntities(4)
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

  @OnSend(priority = LATER)
  public void sendMountEntityPacket(User user, MountEntityPacket packet, PacketSendEvent event) {
    if (event.isCancelled()) {
	    return;
    }
    int vehicleId = packet.entityId();
    int[] passengers = packet.copyPassengerIds();
    Modules.feedback().synchronize(user, event, () -> mountTracker.applyPassengers(user, vehicleId, passengers));
  }

  @OnSend(priority = LATER)
  public void sendAttachEntityPacket(User user, AttachEntityPacket packet, PacketSendEvent event) {
    if (event.isCancelled() || !packet.isMount()) {
	    return;
    }
    int passengerId = packet.entityId();
    int vehicleId = packet.vehicleId();
    Modules.feedback().synchronize(user, event, () -> mountTracker.applyAttachment(user, passengerId, vehicleId));
  }

  @OnSend(priority = LATER)
  public void sendEntitySpawn(User user, EntitySpawnPacket packet, PacketSendEvent event) {
    if (event.isCancelled()) {
	    return;
    }
    EntityTypeData type = packet.typeData();
    if (type == null) {
      user.meta().connection().pendingEntityMoves().remove(packet.entityId());
      return;
    }
    boolean player = "Player".equals(type.name());
    boolean small = packet.initiallySmall(user.protocolVersion());
    Entity entity = processEntitySpawn(user, packet.entityId(), type, packet.position(), player);
    if (packet instanceof Rotated) entity.setSpawnRotation(((Rotated) packet).rotation());
    if (small) {
	    entity.setTypeData(type.scaled(0.5));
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

    if (NEW_POSITION_PROCESSING_1_9) {
      List<Integer> sitters = connection.sittingOn(entityId);
      for (Integer sitter : sitters) {
        Entity sitterEntity = connection.entityBy(sitter);
        if (sitterEntity != null) {
          sitterEntity.unmountFromEntity();
        }
      }
    }

    if (IntaveControl.DEBUG_ENTITY_TRACKING && entity != null) {
      EntityTypeData typeData = entity.typeData();
      user.sendMessage(ChatColor.RED + typeData.name() + "/" + typeData.typeId() + " as " + entity.entityId());
    }
  }

  @OnReceive(stage = BEFORE, priority = NORMAL)
  public void receiveMovement(User user, OncePerTick packet, PacketReceiveEvent event) {
    if (event.isCancelled() || !user.meta().movement().countsAsClientTick(packet)) {
	    return;
    }
    ConnectionMetadata synchronizeData = user.meta().connection();
    MovementMetadata movement = user.meta().movement();
    if (user.protocolVersion() < VER_26_3 && movement.ticksPast(TELEPORT) == 0) {
      return;
    }
    for (Entity entity : synchronizeData.entitiesForClientTick()) {
      boolean interpolating = entity.isInterpolating();
      entity.onUpdate(synchronizeData.relativeEntityTickSpeed());
      if (entity.tracingEnabled() && interpolating) {
        nayoroEntityPositionUpdate(user, entity);
      }

      if (user.receives(MessageChannel.DEBUG_HITBOXES)) {
        for (Position vertex : entity.boundingBox().vertices()) {
          Particles.spawnVillagerHappyParticleAt(user, vertex);
        }
      }

      if (movement.isRiding(entity.entityId()) && !MinecraftVersions.VER1_9_0.atOrAbove()) {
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
      }
    }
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
  public void receiveEntityMovement(User user, EntityRelativeMovePacket packet, PacketSendEvent event) {
    if (event.isCancelled()) {
	    return;
    }
    Entity entity = entityByIdentifier(user, packet.entityId());
    int protocol = user.protocolVersion();
    boolean hasPosition = event.packetType() != ENTITY_LOOK;
    if (entity instanceof Entity.Destroyed) return;
    Rotation rotation = packet instanceof Rotated ? ((Rotated) packet).rotation() : null;
    int[] offsets = packet instanceof EntityPositionPath.TimedDeltas
      ? ((EntityPositionPath.TimedDeltas) packet).snapshotTickOffsets() : null;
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
        rotation, protocol, hasPosition).success());
      return;
    }

    double before = distanceToPlayer(user, entity);
    trackMovement(user, event, entity, before,
      entity.prepareRelativeMove(packet.stepCount(), packet::delta, offsets, rotation, protocol, hasPosition));
  }

  @OnSend(priority = LATER)
  public void receiveEntityPosition(User user, EntityPositionPacket packet, PacketSendEvent event) {
    if (event.isCancelled()) {
	    return;
    }
    Entity entity = entityByIdentifier(user, packet.entityId());
    if (entity instanceof Entity.Destroyed) return;
    boolean teleport = event.packetType() == ENTITY_TELEPORT;
    int protocol = user.protocolVersion();
    EntityPositionPath.AbsoluteMovement movement = protocol >= VER_26_3
      && packet instanceof EntityPositionPath.AbsoluteMovement ? (EntityPositionPath.AbsoluteMovement) packet : null;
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
    trackMovement(user, event, entity, before, prepare.apply(entity));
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
      EntityTypeData type = entityTypeResolver.entityTypeDataOfBukkitEntity(target);
      Entity entity = new Entity(id, type, target.getType() == EntityType.PLAYER);
      entity.spawnAt(Position.of(target.getLocation()), protocol);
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
    User user, PacketSendEvent event, Entity entity, double before, EmptyFeedbackCallback update
  ) {
    if (!entity.typeData().isLivingEntity() || !entity.tracingEnabled()) {
      entity.untracedMovementGeneration++;
      update.success();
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
      update.success();
      if (absolute) {
	      entity.clientSynchronized = true;
      }
      nayoroEntityPositionUpdate(user, entity);
    }, entity.feedbackTracker(), options);
  }

  private void nayoroEntitySpawn(User user, Entity entity) {
    Nayoro nayoro = Modules.nayoro();
    if (!nayoro.recordingActiveFor(user)) {
      return;
    }
    EntitySpawnEvent event = new EntitySpawnEvent(
      null, entity.entityId(),
      entity.entityName(),
      SampleTypes.hitboxSize(entity.typeData().size()),
      null,
      SampleTypes.position(entity.position.toPosition())
    );
    nayoro.emit(user, event);
  }

  private void nayoroEntityDespawn(User user, Entity entity) {
    Nayoro nayoro = Modules.nayoro();
    if (!nayoro.recordingActiveFor(user)) {
      return;
    }
    EntityRemoveEvent event = new EntityRemoveEvent(entity.entityId());
    nayoro.emit(user, event);
  }

  private void nayoroEntityPositionUpdate(User user, Entity entity) {
    Nayoro nayoro = Modules.nayoro();
    if (!nayoro.recordingActiveFor(user)) {
      return;
    }
    Entity.EntityPositionContext position = entity.position;
    Entity.EntityPositionContext lastPosition = entity.lastPosition;
    EntityMoveEvent event = new EntityMoveEvent(
      entity.entityId(),
      SampleTypes.position(position.toPosition()), SampleTypes.position(lastPosition.toPosition()),
      new ac.intave.samples.share.Rotation(0, 0),
      new ac.intave.samples.share.Rotation(0, 0)
    );
    nayoro.emit(user, event);
  }

  Entity processEntitySpawn(User user, int entityId, EntityTypeData type, Position spawn, boolean player) {
    Entity entity = new Entity(entityId, type, player);
    entity.spawnAt(spawn, user.protocolVersion());
    registerEntity(user, entity);
    return entity;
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
    if (status == null || status != 3) {
	    return;
    }
    Entity entity = entityByIdentifier(user, packet.entityId());
    if (entity == null || entity instanceof Entity.Destroyed) {
	    return;
    }

    if (entity.clientSynchronized && entity.tracingEnabled()) {
      Modules.feedback().synchronize(user, event, entity::applyDeathStatus, entity.feedbackTracker(), 0);
    } else {
      entity.applyDeathStatus();
    }
  }

  @OnSend(priority = LATER)
  public void receiveEntityMetadata(User user, EntityMetadataPacket packet, PacketSendEvent event) {
    if (event.isCancelled() || packet.entityId() == user.player().getEntityId()) {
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
      long revision = entity.applyMetadataAge(packet.baby(type));
      refreshServerDimensions(user, entity, revision);
    }
  }

  private void applyLivingMetadata(User user, Entity entity, EntityMetadataPacket packet, PacketSendEvent event) {
    MovementMetadata movement = user.meta().movement();
    boolean shulkerPeek = entity.typeData().isShulker() && packet.shulkerPeek() != null
      && entity.position.toPosition().distance(movement.positionX, movement.positionY, movement.positionZ) < 2;
    Float health = packet.health();
    boolean traceHealth = health != null && entity.clientSynchronized && entity.tracingEnabled();
    if (health != null && !traceHealth) {
	    entity.health = health;
    }
    if (!traceHealth && !shulkerPeek) {
	    return;
    }

    Modules.feedback().synchronize(user, event, () -> {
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

  private void refreshServerDimensions(User user, Entity entity, long revision) {
    if (entity.entityId() < 0) {
	    return;
    }
    int chunkX = (int) Math.floor(entity.immediateServerPosition.getX()) >> 4;
    int chunkZ = (int) Math.floor(entity.immediateServerPosition.getZ()) >> 4;
    Synchronizer.synchronize(user, () -> {
      Player player = user.player();
      if (!player.isOnline() || !entity.isCurrentSizeRevision(revision)) {
	      return;
      }
      World world = player.getWorld();
      if (Tasks.isFoliaServer()) {
        Synchronizer.synchronize(world, chunkX, chunkZ, () -> readServerDimensions(user, world, entity, revision));
      } else {
        readServerDimensions(user, world, entity, revision);
      }
    });
  }

  private void readServerDimensions(User user, World world, Entity entity, long revision) {
    if (!entity.isCurrentSizeRevision(revision) || entityByIdentifier(user, entity.entityId()) != entity) {
	    return;
    }
    HitboxSize size = entityTypeResolver.serverDimensions(world, entity.entityId());
    if (size == null) {
	    return;
    }
    user.binding().eventLoop().execute(() -> {
      if (entity.isCurrentSizeRevision(revision) && entityByIdentifier(user, entity.entityId()) == entity) {
        entity.setTypeData(entity.spawnTypeData().withSize(size));
      }
    });
  }

  private static boolean isFireworkRocket(EntityTypeData type) {
    return type != null && type.name().contains("Firework");
  }

  private void handleFirework(User user, EntityMetadataPacket packet, PacketSendEvent event) {
    OptionalInt attached = packet.attachedEntityId();
    if (attached == null || !attached.isPresent() || attached.getAsInt() != user.player().getEntityId()) {
	    return;
    }
    MovementMetadata movement = user.meta().movement();
    if (movement.pose() != Pose.FALL_FLYING && !(user.protocolVersion() >= VER_1_14 && movement.gliding)) {
	    return;
    }

    int rocketId = packet.entityId();
    InventoryMetadata inventory = user.meta().inventory();
    int handSlot = inventory.handSlot();
    long revision = movement.nextFireworkPowerRevision();
    Synchronizer.synchronize(user, () -> {
      if (!user.player().isOnline() || !movement.isCurrentFireworkPowerRevision(revision)) {
	      return;
      }
      int power = inventory.fireworkPower(handSlot);
      user.binding().eventLoop().execute(() -> {
        if (movement.isCurrentFireworkPowerRevision(revision)) {
	        movement.fireworkRocketsPower = power;
        }
      });
    });
    if (movement.beginFireworkRocketAttachment(rocketId)) {
      Modules.feedback().synchronize(user, event, () -> movement.confirmFireworkRocketAttachment(rocketId));
    }
  }

  @Nullable
  public static Entity entityByIdentifier(User user, int entityID) {
    return user.meta().connection().entityBy(entityID);
  }
}

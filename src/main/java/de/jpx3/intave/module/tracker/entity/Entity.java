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

import ac.intave.samples.event.EntityEquipmentEvent.Slot;
import ac.intave.samples.share.Item;
import de.jpx3.intave.access.IntaveInternalException;
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.entity.type.RideableEntityType;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.math.Hypot;
import de.jpx3.intave.module.feedback.EmptyFeedbackCallback;
import de.jpx3.intave.module.feedback.FeedbackObserver;
import de.jpx3.intave.module.feedback.PendingCountingFeedbackObserver;
import de.jpx3.intave.module.nayoro.SampleTypes;
import de.jpx3.intave.packet.wire.entity.EntityMetadataEntries;
import de.jpx3.intave.packet.wire.entity.EntityPositionPath;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.ProtocolVersions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import static de.jpx3.intave.math.MathHelper.formatDouble;

public class Entity {
  /*
  Dead entities are used to identify recently removed entities.
  Some packets are synchronized and some are processed immediately so
  this type of entity ensures that the synchrosized packets are handled correctly.
  */
  private static Entity DESTROYED_ENTITY;
  private static final int PROTOCOL_1_16_2 = 751;
  private static final MinecraftKey SHIELD = MinecraftKey.withDefaultNamespace("shield");
  private volatile EntityTypeData typeData;
  private final EntityTypeData spawnTypeData;
  private SteppedEntityInterpolation interpolation;
  private float yaw, pitch, targetYaw, targetPitch;
  private PistonPosition pistonPosition = PistonPosition.TRACKED;
  private LegacyFireballFlight fireballFlight;
  private boolean blockAlignedShulker;
  private EntityDimensions dimensions;
  private float pendingInteractionScale;
  private int scaleRevision;
  private SortedMap<Integer, Supplier<String>> metadataFields;
  private Map<Integer, String> metadataSnapshot;
  private String metadataDescription;
  private boolean mainHandShield;
  private boolean offHandShield;
  private EnumMap<Slot, Item> equipment;
  private byte livingFlags;

  private final int entityId;
  private final UUID entityUuid;
  private final String scoreboardEntry;
  private @Nullable Boolean recordedTeamAllowsPush;

  public void restoreTeamAllowsPush(boolean allowsPush) {
    recordedTeamAllowsPush = allowsPush;
  }

  public boolean teamAllowsPush(User observer) {
    if (recordedTeamAllowsPush != null) {
      return recordedTeamAllowsPush;
    }
    return observer.meta().connection().clientScoreboard().permitsEntityPush(observer.name(), scoreboardEntry);
  }

  /**
   * Indicates if the entity position is synchronized with the client
   */
  public volatile boolean clientSynchronized = true;

  /**
   * Indicates that the entity should endure double-verification
   */
  public volatile boolean doubleVerification = false;

  /**
   * This value is used to interpolate the positions of the Entity
   */
  public long serverPosX, serverPosY, serverPosZ;

  // Immediate values
  public long immServerPosX, immServerPosY, immServerPosZ;
  public final Position immediateServerPosition = Position.mutableEmpty();

  public EntityPositionContext position;
  public EntityPositionContext lastPosition;
  public EntityPositionContext alternativePosition;
  public final Deque<PositionChange> positionChanges = new ArrayDeque<>(11);
  public final ReentrantLock debugPushLock = new ReentrantLock();

  public PositionDeltaCodec immediateCodec = new PositionDeltaCodec();
  public PositionDeltaCodec codec = new PositionDeltaCodec();

  public HistoryWindow<EntityPositionContext> positionHistory = new HistoryWindow<>(25);
  public boolean dead, fakeDead;
  public boolean verifiedPosition;
  public float health;
  public int ticksAlive;
  public final boolean isPlayer;
  private int deathTime;
  private Entity vehicle;
  private List<Entity> passengers = new ArrayList<>();
  private BoundingBox boundingBox;
  private BoundingBox hitboxShape;
  private boolean enabledResponseTracing;
  private boolean wasTracedLastCycle;
  // An untraced move applies immediately and supersedes older pending movement callbacks.
  long untracedMovementGeneration;
  private Consumer<HitboxChange> hitboxChangeObserver;

  /**
   * Internal value - do not change
   */
  public double distanceToPlayerCache;

  private final PendingCountingFeedbackObserver feedbackTracker;

  public static Entity create(int entityId, EntityTypeData type, boolean player, int protocol) {
    return create(entityId, type, player, protocol, null, null);
  }

  static Entity create(int entityId, EntityTypeData type, boolean player, int protocol, @Nullable UUID uuid, @Nullable String playerName) {
    RideableEntityType rideable = type.rideableType();
    if (!player && protocol >= ProtocolVersions.VER_1_9 && rideable != null) {
      if (protocol == ProtocolVersions.VER_26_3) {
        switch (rideable) {
          case CAMEL:
          case CAMEL_HUSK:
            return new CamelEntity(entityId, type, uuid, protocol);
          case HAPPY_GHAST:
            return new HappyGhastEntity(entityId, type, uuid, protocol);
          case NAUTILUS:
          case ZOMBIE_NAUTILUS:
            return new NautilusEntity(entityId, type, uuid, protocol);
          default:
            break;
        }
      }
      if (rideable.isHorseFamily()) {
        return new HorseEntity(entityId, type, uuid, protocol);
      }
      if (rideable == RideableEntityType.PIG) {
        return new PigEntity(entityId, type, uuid, protocol);
      }
      if (rideable == RideableEntityType.STRIDER && protocol >= ProtocolVersions.VER_1_16) {
        return new StriderEntity(entityId, type, uuid, protocol);
      }
    }
    return new Entity(entityId, type, player, uuid, playerName);
  }

  public Entity(
    int entityId,
    @NotNull EntityTypeData typeData,
    boolean isPlayer
  ) {
    this(entityId, typeData, isPlayer, null, null);
  }

  Entity(int entityId, EntityTypeData typeData, boolean isPlayer, @Nullable UUID entityUuid, @Nullable String playerName) {
    this.entityUuid = entityUuid;
    this.scoreboardEntry = isPlayer ? playerName : Objects.toString(entityUuid, null);
    this.isPlayer = isPlayer;
    this.entityId = entityId;
    this.spawnTypeData = typeData;
    this.typeData = typeData;

    this.position = new EntityPositionContext();
    this.lastPosition = new EntityPositionContext();
    this.alternativePosition = new EntityPositionContext();
    this.feedbackTracker = new PendingCountingFeedbackObserver();
  }

  public boolean hasTypeData() {
    return typeData != null;
  }

  void setLivingFlags(byte flags) {
    livingFlags = flags;
  }

  @Nullable
  public Item equipment(Slot slot) {
    return equipment == null ? null : equipment.get(slot);
  }

  void setEquipment(Slot slot, @Nullable ItemStack stack) {
    if (slot == Slot.MAIN_HAND) {
      mainHandShield = stack != null && SHIELD.equals(stack.type());
    } else if (slot == Slot.OFF_HAND) {
      offHandShield = stack != null && SHIELD.equals(stack.type());
    }
    if (!isPlayer || (equipment == null && stack == null)) {
      return;
    }
    // Keep only the visible item snapshot for recordings that start after this update.
    if (equipment == null) {
      equipment = new EnumMap<>(Slot.class);
    }
    equipment.put(slot, SampleTypes.wireItem(stack));
  }

  void swapHandEquipment() {
    boolean previousMainHand = mainHandShield;
    mainHandShield = offHandShield;
    offHandShield = previousMainHand;
    if (equipment != null) {
      Item main = equipment.get(Slot.MAIN_HAND);
      equipment.put(Slot.MAIN_HAND, equipment.get(Slot.OFF_HAND));
      equipment.put(Slot.OFF_HAND, main);
    }
  }

  public boolean isHoldingShield() {
    return mainHandShield || offHandShield;
  }

  /** The viewer sees item use in the hand equipped with a shield. */
  public boolean isShieldRaised() {
    return blockingHand() != null;
  }

  @Nullable
  public PlayerHand blockingHand() {
    if ((livingFlags & 1) == 0) return null;
    if ((livingFlags & 2) != 0) return offHandShield ? PlayerHand.OFF_HAND : null;
    return mainHandShield ? PlayerHand.MAIN_HAND : null;
  }

  void applyMetadataEntries(EntityMetadataEntries update, int protocol) {
    EntityDimensions dimensions = dimensions(protocol);
    BoundingBox before = currentBoxIfObserving();
    update.collectMetadata(protocol, typeData, (index, field, value, description) -> {
      dimensions.update(field, value);
      if (this instanceof Mountable && field != null && "no_gravity".equals(field.key) && value instanceof Boolean) {
        ((Mountable) this).setNoGravity((Boolean) value);
      }
      if (metadataFields == null) metadataFields = new TreeMap<>();
      metadataFields.put(index, description);
      metadataSnapshot = null;
      metadataDescription = null;
    });
    refreshDimensions(HitboxChange.Cause.METADATA_DIMENSIONS, before);
  }

  /** Latest outbound value of each metadata index for this particular viewer and spawn. */
  public Map<Integer, String> metadataSnapshot() {
    if (metadataFields == null) return Collections.emptyMap();
    if (metadataSnapshot == null) {
      Map<Integer, String> values = new LinkedHashMap<>();
      metadataFields.forEach((index, field) -> values.put(index, field.get()));
      metadataSnapshot = Collections.unmodifiableMap(values);
    }
    return metadataSnapshot;
  }

  public String describeMetadata() {
    if (metadataFields == null) return "No metadata entries received";
    if (metadataDescription == null) {
      StringBuilder text = new StringBuilder("Metadata (").append(metadataFields.size()).append(')');
      metadataSnapshot().forEach((index, value) -> text.append("\n#").append(index).append(' ').append(value));
      metadataDescription = text.toString();
    }
    return metadataDescription;
  }

  public EntityTypeData typeData() {
    return typeData;
  }

  private EntityDimensions dimensions(int protocol) {
    if (dimensions == null) {
      dimensions = new EntityDimensions(spawnTypeData, protocol);
    }
    return dimensions;
  }

  void updateScale(int protocol, double scale) {
    BoundingBox before = currentBoxIfObserving();
    dimensions(protocol).setScale(scale);
    refreshDimensions(HitboxChange.Cause.SCALE_ATTRIBUTE, before);
  }

  /** A click can still refer to the larger box until the client acknowledges a shrink. */
  public float interactionScale() {
    return Math.max(pendingInteractionScale, dimensions == null ? 1.0F : dimensions.scale());
  }

  EmptyFeedbackCallback retainInteractionScale() {
    pendingInteractionScale = interactionScale();
    int revision = ++scaleRevision;
    return () -> {
      if (revision == scaleRevision) pendingInteractionScale = 0;
    };
  }

  void updateLegacySleep(int protocol, boolean sleeping) {
    if (!isPlayer || !hasTypeData()) return;
    BoundingBox before = currentBoxIfObserving();
    dimensions(protocol).setLegacySleeping(sleeping);
    refreshDimensions(HitboxChange.Cause.LEGACY_SLEEP, before);
  }

  private void refreshDimensions(HitboxChange.Cause cause, BoundingBox before) {
    if (typeData == null || !dimensions.needsRefresh()) return;
    HitboxSize size = dimensions.compute();
    if (size.width() != typeData.size().width() || size.height() != typeData.size().height()) {
      applyTypeData(spawnTypeData.withSize(size));
      emitHitboxChange(cause, null, before);
    } else if (spawnTypeData.isShulker()) {
      // Changing the opening direction can move the box without changing its dimensions.
      boundingBox = null;
      hitboxShape = null;
      emitHitboxChange(cause, null, before);
    }
  }

  public boolean isBaby() {
    return dimensions != null && dimensions.baby();
  }

  public void setTypeData(EntityTypeData typeData) {
    BoundingBox before = currentBoxIfObserving();
    applyTypeData(typeData);
    if (typeData != null) {
      emitHitboxChange(HitboxChange.Cause.TYPE_CHANGE, null, before);
    }
  }

  private void applyTypeData(EntityTypeData typeData) {
    boundingBox = null;
    hitboxShape = null;
    this.typeData = typeData;
  }

  public void observeHitboxChanges(Consumer<HitboxChange> observer, Runnable action) {
    Consumer<HitboxChange> previous = hitboxChangeObserver;
    hitboxChangeObserver = observer;
    try {
      action.run();
    } finally {
      hitboxChangeObserver = previous;
    }
  }

  private BoundingBox currentBoxIfObserving() {
    return hitboxChangeObserver == null || !hasTypeData() ? null : boundingBox();
  }

  private void emitHitboxChange(HitboxChange.Cause cause, String detail, BoundingBox before) {
    if (hitboxChangeObserver == null || !hasTypeData()) return;
    BoundingBox after = boundingBox();
    if (before == null || !after.equals(before)) {
      hitboxChangeObserver.accept(new HitboxChange(before, after, cause, detail));
    }
  }

  public static final class HitboxChange {
    private final BoundingBox previousBox;
    private final BoundingBox newBox;
    private final Cause cause;
    private final String detail;

    public HitboxChange(BoundingBox previousBox, BoundingBox newBox, Cause cause, String detail) {
      this.previousBox = previousBox;
      this.newBox = Objects.requireNonNull(newBox, "newBox");
      this.cause = Objects.requireNonNull(cause, "cause");
      this.detail = detail;
    }

    public BoundingBox previousBox() {
      return previousBox;
    }

    public BoundingBox newBox() {
      return newBox;
    }

    public Cause cause() {
      return cause;
    }

    public String detail() {
      return detail;
    }

    public enum Cause {
      LERP("Lerp (client tick)"),
      SNAP_RECONCILE("Snap reconcile (client tick)"),
      CLIENT_TICK_DIMENSIONS("Dimensions (client tick)"),
      RELATIVE_MOVE("Relative move"),
      TELEPORT("Teleport"),
      POSITION_SYNC("Position sync"),
      METADATA_DIMENSIONS("Metadata resize"),
      SCALE_ATTRIBUTE("Scale attribute"),
      LEGACY_SLEEP("Legacy sleep"),
      SPAWN("Spawn"),
      TYPE_CHANGE("Type change");

      private final String label;

      Cause(String label) {
        this.label = label;
      }

      public String label() {
        return label;
      }
    }
  }

  public static class EntityPositionContext implements Cloneable {
    public double prevPosX, prevPosY, prevPosZ;
    public double posX, posY, posZ;
    public double newPosX, newPosY, newPosZ;
    public int newPosRotationIncrements;
    private double alternativeY, alternativeTargetY;
    private BoundingBox hitboxShape;

    public final long created = System.currentTimeMillis();

    @Override
    public EntityPositionContext clone() {
      try {
        return (EntityPositionContext) super.clone();
      } catch (CloneNotSupportedException exception) {
        throw new IntaveInternalException(exception);
      }
    }

    @Override
    public String toString() {
      return "[" + posX + "," + posY + "," + posZ + "]";
    }

    public Position toPosition() {
      return new Position(posX, posY, posZ);
    }
  }

  public void onUpdate() {
    onUpdate(1f);
  }

  void onUpdate(float tickSpeed) {
    this.ticksAlive++;
    if (fireballFlight != null && clientSynchronized) {
      fireballFlight.tick();
    }
    if (dimensions != null) {
      BoundingBox before = currentBoxIfObserving();
      dimensions.tick();
      refreshDimensions(HitboxChange.Cause.CLIENT_TICK_DIMENSIONS, before);
    }
    this.onEntityUpdate();
    this.onLivingUpdate(tickSpeed);
    if (pistonPosition == PistonPosition.INTERPOLATING && !isInterpolating()) {
      clearPistonContact();
    }
  }

  // A client-side push changes the displayed position without changing the packet delta base.
  private enum PistonPosition { TRACKED, UNCERTAIN, INTERPOLATING }

  void checkPistonContact(BoundingBox area) {
    // A confirmed lerp still converges if a push occurs before its final step. A push
    // on that last step is checked after onUpdate has cleared the previous contact.
    if (pistonPositionUncertain()) return;
    if (!hasTypeData() || !typeData.isLivingEntity() || typeData.isShulker() || isInVehicle()) return;
    if (area.intersectsWith(boundingBox())) pistonPosition = PistonPosition.UNCERTAIN;
  }

  void confirmPositionAfterPiston() {
    if (pistonPositionUncertain()) {
      pistonPosition = isInterpolating() ? PistonPosition.INTERPOLATING : PistonPosition.TRACKED;
    }
  }

  public boolean pistonPositionUncertain() {
    return pistonPosition != PistonPosition.TRACKED;
  }

  void clearPistonContact() {
    pistonPosition = PistonPosition.TRACKED;
  }

  /**
   * Updated after a player sends his movement.
   * This method is required because the client is using a player's rotationYaw and rotationPitch
   * which will be sent in the next tick and therefore is not accessible at this moment.
   */
  public void entityPlayerMoveUpdate() {
  }

  /**
   * Interpolates the position of the entity between the position and the new position to make the entity move smoothly.
   * This method applies if the given entity has an instance of LivingEntity. Packets: (All types of movement packets)
   * FLYING, LOOK, POSITION, POSITION_LOOK
   */
  void onLivingUpdate(float tickSpeed) {
    if (interpolation != null) {
      if (interpolation.active()) {
        boolean reconciledSnap = interpolation.hasPendingSnap();
        BoundingBox before = currentBoxIfObserving();
        Position sample = interpolation.tick(tickSpeed);
        setMovementEndpoint(interpolation.targetOr(sample));
        setPosition(sample.getX(), sample.getY(), sample.getZ());
        setShiftedPositionY(sample.getY());
        pushDebug("LERP", -1, sample.getX(), sample.getY(), sample.getZ());
        String detail = !interpolation.active() ? "final" : formatDouble(interpolation.remaining(), 1) + "t left";
        emitHitboxChange(reconciledSnap ? HitboxChange.Cause.SNAP_RECONCILE : HitboxChange.Cause.LERP, detail, before);
      }
      return;
    }
    if (typeData().isLivingEntity() && position.newPosRotationIncrements > 0) {
      BoundingBox before = currentBoxIfObserving();
      double newPosX = position.posX + (position.newPosX - position.posX) / (double) position.newPosRotationIncrements;
      double newPosY = position.posY + (position.newPosY - position.posY) / (double) position.newPosRotationIncrements;
      double shiftedNewY = alternativePosition.posY + (alternativePosition.newPosY - alternativePosition.posY) / (double) position.newPosRotationIncrements;
      double newPosZ = position.posZ + (position.newPosZ - position.posZ) / (double) position.newPosRotationIncrements;

      setPosition(newPosX, newPosY, newPosZ);
      setShiftedPositionY(shiftedNewY);
      int steps = position.newPosRotationIncrements;
      yaw = steps == 1 ? targetYaw : yaw + ClientMath.wrapAngleTo180_float(targetYaw - yaw) / steps;
      pitch = steps == 1 ? targetPitch : pitch + (targetPitch - pitch) / steps;
      --position.newPosRotationIncrements;
      pushDebug("LERP", position.newPosRotationIncrements, newPosX, newPosY, newPosZ);
      String detail = position.newPosRotationIncrements == 0 ? "final" : position.newPosRotationIncrements + " left";
      emitHitboxChange(HitboxChange.Cause.LERP, detail, before);
    }
  }

  /**
   * Records a position change; the message is only formatted when {@link #positionChanges()} is read.
   *
   * @param steps interpolation steps shown as {@code kind(steps)}, or -1 to omit them
   */
  private void pushDebug(String kind, int steps, double x, double y, double z) {
    PositionChange change = new PositionChange(kind, steps, x, y, z);
    try {
      debugPushLock.lock();
      if (positionChanges.size() > 10) {
        positionChanges.removeFirst();
      }
      positionChanges.add(change);
    } finally {
      debugPushLock.unlock();
    }
  }

  private static final class PositionChange {
    private final String kind;
    private final int steps;
    private final double x, y, z;

    private PositionChange(String kind, int steps, double x, double y, double z) {
      this.kind = kind;
      this.steps = steps;
      this.x = x;
      this.y = y;
      this.z = z;
    }

    @Override
    public String toString() {
      return (steps < 0 ? kind : kind + "(" + steps + ")")
        + " to " + formatDouble(x, 3) + " " + formatDouble(y, 3) + " " + formatDouble(z, 3);
    }
  }

  private void onEntityUpdate() {
    if (this.health <= 0.0) {
      onDeathUpdate();
    }
  }

  private void onDeathUpdate() {
    ++this.deathTime;
    if (this.deathTime == 20) {
      this.dead = true;
    }
  }

  void applyDeathStatus() {
    fakeDead = true;
    health = 0f;
  }

  private static long fixedCoordinate(double coordinate, int protocol) {
    if (protocol < ProtocolVersions.VER_1_9) return ClientMath.floor_double_long(coordinate * 32);
    if (protocol >= ProtocolVersions.VER_1_19_3) return Math.round(coordinate * 4096);
    return ClientMath.positionLong(coordinate);
  }

  void spawnAt(Position spawn, int protocol) {
    Consumer<HitboxChange> observer = hitboxChangeObserver;
    hitboxChangeObserver = null;
    try {
      dimensions(protocol);
      refreshDimensions(HitboxChange.Cause.METADATA_DIMENSIONS, null);
      blockAlignedShulker = protocol >= ProtocolVersions.VER_26_3 && "Shulker".equals(entityName());
      if (protocol >= ProtocolVersions.VER_26_3 && typeData.isLivingEntity() && !blockAlignedShulker) {
        int updateInterval = isPlayer || "Allay".equals(entityName()) || "Mannequin".equals(entityName()) ? 2 : 3;
        boolean weighted = protocol >= ProtocolVersions.VER_26_4;
        int interpolationSteps = weighted && isPlayer ? 3 : updateInterval;
        interpolation = new SteppedEntityInterpolation(updateInterval, interpolationSteps, weighted);
      }
      if (protocol < ProtocolVersions.VER_1_9) {
        spawn = new Position(fixedCoordinate(spawn.getX(), protocol) / 32.0,
          fixedCoordinate(spawn.getY(), protocol) / 32.0, fixedCoordinate(spawn.getZ(), protocol) / 32.0);
      }
      updateImmediatePosition(spawn, protocol, false);
      setConfirmedBase(spawn, protocol);
      if (blockAlignedShulker) spawn = shulkerPosition(spawn);
      setPositionAndRotationSpawnMob(spawn.getX(), spawn.getY(), spawn.getZ(), spawn.getY());
    } finally {
      hitboxChangeObserver = observer;
    }
    emitHitboxChange(HitboxChange.Cause.SPAWN, null, null);
  }

  void setSpawnRotation(Rotation rotation) {
    if (rotation == null) return;
    if (interpolation != null) interpolation.setDisplayedRotation(rotation);
    else setRotationTarget(rotation);
  }

  /** The angles currently displayed by the observing client, including partial turns. */
  public Rotation rotation() {
    return interpolation == null ? new Rotation(yaw, pitch) : interpolation.displayedRotation().copy();
  }

  private void setRotationTarget(Rotation rotation) {
    targetYaw = Float.isFinite(rotation.yaw()) ? rotation.yaw() % 360f : yaw;
    targetPitch = Float.isFinite(rotation.pitch()) ? Math.max(-90f, Math.min(90f, rotation.pitch() % 360f)) : pitch;
    if (position.newPosRotationIncrements == 0) {
      yaw = targetYaw;
      pitch = targetPitch;
    }
  }

  @Nullable MountInterpolation boardingPath() {
    if (!isInterpolating()) {
      return null;
    }
    Position current = position.toPosition();
    if (interpolation == null) {
      return MountInterpolation.straight(current, linearTarget(), position.newPosRotationIncrements);
    }
    return interpolation.hasPendingSnap() ? null : interpolation.snapshot(current, current);
  }

  private Position linearTarget() {
    if (position.newPosRotationIncrements == 0) {
      return position.toPosition();
    }
    return new Position(position.newPosX, position.newPosY, position.newPosZ);
  }

  private boolean repeatsMountTarget(Position end, @Nullable Rotation angles) {
    if (!(this instanceof MountEntity) || !isInterpolating()) {
      return false;
    }
    int protocol = ((MountEntity) this).protocol;
    if (protocol < ProtocolVersions.VER_1_21_9 || !MountInterpolation.supported(protocol)) {
      return false;
    }
    if (interpolation != null) {
      return interpolation.targetOr(end).equals(end) && interpolation.rotation().equals(angles);
    }
    return linearTarget().equals(end) && (angles == null || targetYaw == angles.yaw() && targetPitch == angles.pitch());
  }

  boolean isInterpolating() {
    return interpolation != null ? interpolation.active() : position.newPosRotationIncrements > 0;
  }

  private void setConfirmedBase(Position target, int protocol) {
    serverPosX = fixedCoordinate(target.getX(), protocol);
    serverPosY = fixedCoordinate(target.getY(), protocol);
    serverPosZ = fixedCoordinate(target.getZ(), protocol);
    codec.setBase(target);
  }

  void updateImmediatePosition(Position target, int protocol, boolean teleport) {
    // Since 1.21.2 only position sync resets the delta codec on an absolute update.
    if (!teleport || protocol < ProtocolVersions.VER_1_21_2) {
      immServerPosX = fixedCoordinate(target.getX(), protocol);
      immServerPosY = fixedCoordinate(target.getY(), protocol);
      immServerPosZ = fixedCoordinate(target.getZ(), protocol);
      immediateCodec.setBase(target);
    }
    if (teleport && protocol < ProtocolVersions.VER_1_16
      && isSmallTeleport(immediateServerPosition.getX(), immediateServerPosition.getY(), immediateServerPosition.getZ(), target)) {
      return;
    }
    immediateServerPosition.setX(target.getX());
    immediateServerPosition.setY(target.getY());
    immediateServerPosition.setZ(target.getZ());
  }

  private boolean isSmallTeleport(double x, double y, double z, Position target) {
    return Math.abs(x - target.getX()) < 0.03125 && Math.abs(y - target.getY()) < 0.015625
      && Math.abs(z - target.getZ()) < 0.03125;
  }

  EmptyFeedbackCallback prepareRelativeMove(int steps, IntFunction<RawVector3d> delta, int[] offsets,
                                          Rotation rotation, int protocol, boolean hasPosition) {
    return prepareRelativeMove(steps, delta, offsets, false, rotation, protocol, hasPosition);
  }

  EmptyFeedbackCallback prepareRelativeMove(int steps, IntFunction<RawVector3d> delta, int[] offsets,
                                          boolean startImmediately, Rotation rotation, int protocol, boolean hasPosition) {
    List<EntityPositionPath.Step> path = interpolation != null && offsets != null ? new ArrayList<>(steps) : null;
    Position target = immediateServerPosition;
    if (steps == 0 && protocol < PROTOCOL_1_16_2) target = applyImmediateDelta(RawVector3d.ZERO, protocol);
    for (int i = 0; i < steps; i++) {
      target = applyImmediateDelta(delta.apply(i), protocol);
      if (path != null) path.add(new EntityPositionPath.Step(target, offsets[i]));
    }
    Position end = target.immutable();
    EntityPositionPath timed = path == null ? null : new EntityPositionPath(true, path, startImmediately);
    return () -> {
      if (hasPosition) setConfirmedBase(end, protocol);
      if (interpolation != null) {
        Position current = position.toPosition();
        Position destination = hasPosition ? end : interpolation.targetOr(current);
        enqueueMovement(current, timed == null ? EntityPositionPath.linear(destination) : timed,
          rotation == null ? interpolation.rotation() : rotation);
      } else if (blockAlignedShulker) {
        if (rotation != null) setRotationTarget(rotation);
        if (hasPosition) {
          BoundingBox before = currentBoxIfObserving();
          setShulkerPosition(end);
          emitHitboxChange(HitboxChange.Cause.RELATIVE_MOVE, "shulker", before);
        }
      } else {
        Position destination = end;
        Rotation angles = rotation;
        if (this instanceof MountEntity && MountInterpolation.supported(protocol)) {
          // 1.21.5 through 1.21.8 fill missing fields from the displayed pose.
          boolean useDisplayed = protocol >= ProtocolVersions.VER_1_21_5 && protocol < ProtocolVersions.VER_1_21_9;
          if (!hasPosition) {
            destination = useDisplayed ? position.toPosition() : linearTarget();
          }
          if (angles == null && useDisplayed) {
            angles = rotation();
          }
          if (repeatsMountTarget(destination, angles)) {
            return;
          }
        }
        BoundingBox before = currentBoxIfObserving();
        setRelativeMoveTarget(destination.getX(), destination.getY(), destination.getZ());
        if (angles != null) {
          setRotationTarget(angles);
        }
        emitHitboxChange(HitboxChange.Cause.RELATIVE_MOVE, null, before);
      }
    };
  }

  private Position applyImmediateDelta(RawVector3d delta, int protocol) {
    Position target;
    if (protocol >= ProtocolVersions.VER_1_19_3) {
      target = immediateCodec.decode(Math.round(delta.x() * 4096), Math.round(delta.y() * 4096),
        Math.round(delta.z() * 4096), Position::new);
    } else {
      double scale = protocol < ProtocolVersions.VER_1_9 ? 32 : 4096;
      boolean keepUnmovedAxes = protocol >= PROTOCOL_1_16_2;
      target = new Position(
        keepUnmovedAxes && delta.x() == 0 ? immediateServerPosition.getX() : immServerPosX / scale + delta.x(),
        keepUnmovedAxes && delta.y() == 0 ? immediateServerPosition.getY() : immServerPosY / scale + delta.y(),
        keepUnmovedAxes && delta.z() == 0 ? immediateServerPosition.getZ() : immServerPosZ / scale + delta.z()
      );
    }
    updateImmediatePosition(target, protocol, false);
    return target;
  }

  private void enqueueMovement(Position current, EntityPositionPath path, Rotation rotation) {
    if (repeatsMountTarget(path.endPosition(), rotation)) {
      return;
    }
    interpolation.enqueue(current, path, rotation);
    setMovementEndpoint(path.endPosition());
  }

  private void setMovementEndpoint(Position end) {
    position.newPosX = end.getX();
    position.newPosY = alternativePosition.newPosY = end.getY();
    position.newPosZ = end.getZ();
  }

  private Position shulkerPosition(Position end) {
    return isInVehicle() ? end : new Position(Math.floor(end.getX()) + 0.5,
      Math.floor(end.getY() + 0.5), Math.floor(end.getZ()) + 0.5);
  }

  private void setShulkerPosition(Position end) {
    Position sample = shulkerPosition(end);
    setMovementEndpoint(sample);
    setPosition(sample.getX(), sample.getY(), sample.getZ());
    setShiftedPositionY(sample.getY());
  }

  EmptyFeedbackCallback preparePosition(User observer, UnaryOperator<Position> update, EntityPositionPath path,
                                       UnaryOperator<Rotation> rotation, int protocol, boolean teleport) {
    Position sent = update.apply(immediateServerPosition);
    updateImmediatePosition(sent, protocol, teleport);
    return () -> {
      if (interpolation == null) {
        Rotation angles = rotation.apply(new Rotation(targetYaw, targetPitch));
        if (blockAlignedShulker) {
          if (!teleport) {
            setConfirmedBase(sent, protocol);
          }
          BoundingBox before = currentBoxIfObserving();
          setShulkerPosition(teleport ? update.apply(position.toPosition()) : sent);
          emitHitboxChange(teleport ? HitboxChange.Cause.TELEPORT : HitboxChange.Cause.POSITION_SYNC, "shulker", before);
        } else {
          boolean useTarget = teleport && this instanceof MountEntity && MountInterpolation.supported(protocol);
          Position end = useTarget ? update.apply(linearTarget()) : sent;
          if (repeatsMountTarget(end, angles)) {
            if (!teleport) {
              setConfirmedBase(end, protocol);
            }
            return;
          }
          confirmPosition(end, protocol, teleport);
        }
        setRotationTarget(angles);
        return;
      }
      Position current = position.toPosition();
      Position base = teleport ? interpolation.targetOr(current) : current;
      Position end = teleport ? update.apply(base) : sent;
      Rotation angles = rotation.apply(interpolation.rotation());
      if (!teleport) setConfirmedBase(end, protocol);
      if (base.distanceSquared(end) > 4096) {
        BoundingBox before = currentBoxIfObserving();
        interpolation.snap(current, end, angles, shifted -> Collision.nonePresent(observer, observer.meta().movement(),
          hitboxShape().offset(shifted.getX(), shifted.getY(), shifted.getZ())));
        setMovementEndpoint(end);
        setPosition(end.getX(), end.getY(), end.getZ());
        setShiftedPositionY(end.getY());
        emitHitboxChange(teleport ? HitboxChange.Cause.TELEPORT : HitboxChange.Cause.POSITION_SYNC, "snap", before);
      } else {
        enqueueMovement(current, path == null ? EntityPositionPath.linear(end) : path, angles);
      }
    };
  }

  private void confirmPosition(Position target, int protocol, boolean teleport) {
    if (!teleport) {
      handleEntityPositionSync(target);
      return;
    }
    if (protocol < ProtocolVersions.VER_1_21_2) setConfirmedBase(target, protocol);
    double newPosX = target.getX(), newPosY = target.getY(), newPosZ = target.getZ();
    double distanceSquared = this instanceof MountEntity && MountInterpolation.supported(protocol)
      ? linearTarget().distanceSquared(target) : squaredDistanceTo(newPosX, newPosY, newPosZ);
    boolean immediateTeleport = protocol >= ProtocolVersions.VER_1_21_2 && distanceSquared > 4096;
    BoundingBox before = currentBoxIfObserving();
    if (immediateTeleport) {
      position.newPosRotationIncrements = 0;
      setPosition(newPosX, newPosY, newPosZ);
      pushDebug("TP(Set position)", -1, newPosX, newPosY, newPosZ);
    } else {
      if (protocol < ProtocolVersions.VER_1_16 && isSmallTeleport(position.posX, position.posY, position.posZ, target)) {
        setPositionAndRotationEntityLiving(position.posX, position.posY, position.posZ, 3);
      } else {
        setPositionAndRotationEntityLiving(newPosX, newPosY, newPosZ, 3);
      }
      pushDebug("TP(Set lerp target)", -1, newPosX, newPosY, newPosZ);
    }
    emitHitboxChange(HitboxChange.Cause.TELEPORT, immediateTeleport ? "snap" : null, before);
    double alternativeNewPosY = protocol < ProtocolVersions.VER_1_9 ? newPosY + 0.015625 : newPosY;
    if (Math.abs(position.posX - newPosX) < 0.03125d &&
      Math.abs(alternativePosition.posY - alternativeNewPosY) < 0.015625d &&
      Math.abs(position.posZ - newPosZ) < 0.03125d) {
      setAlternativeYPosition(alternativePosition.posY);
    } else {
      setAlternativeYPosition(alternativeNewPosY);
    }
  }

  /**
   * Applies an absolute position sync (e.g. ClientboundEntityPositionSyncPacket), decoupled from packet decoding
   * so it can be replayed from recorded ground-truth data.
   */
  public void handleEntityPositionSync(Position position) {
    double newPosX = position.getX();
    double newPosY = position.getY();
    double newPosZ = position.getZ();
    setConfirmedBase(position, ProtocolVersions.VER_1_21_2);
    boolean instantTeleport = squaredDistanceTo(newPosX, newPosY, newPosZ) > 4096;
    BoundingBox before = currentBoxIfObserving();
    if (instantTeleport) {
      this.position.newPosRotationIncrements = 0;
      setPosition(newPosX, newPosY, newPosZ);
      pushDebug("TP(Set position)", -1, newPosX, newPosY, newPosZ);
    } else {
      setPositionAndRotationEntityLiving(newPosX, newPosY, newPosZ, 3);
      pushDebug("TP(Set lerp target)", -1, newPosX, newPosY, newPosZ);
    }
    emitHitboxChange(HitboxChange.Cause.POSITION_SYNC, instantTeleport ? "snap" : null, before);
  }

  private double squaredDistanceTo(double newX, double newY, double newZ) {
    double d = newX - position.posX;
    double e = newY - position.posY;
    double f = newZ - position.posZ;
    return d * d + e * e + f * f;
  }

  public void applyImmediateRelativeMove(long dx, long dy, long dz, double divisor) {
    this.immServerPosX += dx;
    this.immServerPosY += dy;
    this.immServerPosZ += dz;
    double newPosX = (double) immServerPosX / divisor;
    double newPosY = (double) immServerPosY / divisor;
    double newPosZ = (double) immServerPosZ / divisor;
    immediateServerPosition.setX(newPosX);
    immediateServerPosition.setY(newPosY);
    immediateServerPosition.setZ(newPosZ);
  }

  /**
   * Applies a relative move delta (e.g. Pos/PosRot packets), decoupled from packet decoding so it can be
   * replayed from recorded ground-truth data. {@code divisor} is the fixed-point scale of the protocol's
   * move packet (4096 on 1.9+, 32 before that).
   */
  public void applyRelativeMove(long dx, long dy, long dz, double divisor) {
    this.serverPosX += dx;
    this.serverPosY += dy;
    this.serverPosZ += dz;
    double newPosX = (double) serverPosX / divisor;
    double newPosY = (double) serverPosY / divisor;
    double newPosZ = (double) serverPosZ / divisor;

    setRelativeMoveTarget(newPosX, newPosY, newPosZ);
  }

  private void setRelativeMoveTarget(double newPosX, double newPosY, double newPosZ) {
    // 3 is used to interpolate the entity position in new client ticks
    setPositionAndRotationEntityLiving(newPosX, newPosY, newPosZ, 3);
    setAlternativeYPosition(newPosY);
    pushDebug("REL(Set lerp target)", -1, newPosX, newPosY, newPosZ);
  }

  /**
   * Used to set the position of an entity and moves its {@link BoundingBox}. On the client side this is also
   * applied for rotation changes.
   */
  public void setPositionAndRotationSpawnMob(double x, double y, double z, double alternativeY) {
    position.prevPosX = position.posX = x;
    position.prevPosY = position.posY = y;
    alternativePosition.prevPosY = alternativePosition.posY = alternativeY;
    position.prevPosZ = position.posZ = z;

    setPosition(position.posX, position.posY, position.posZ);
    setShiftedPositionY(alternativePosition.posY);
  }

  /**
   * Sets the position of the entity.
   */
  public void setPosition(double x, double y, double z) {
    updatePositionHistory();
    lastPosition.posX = position.posX;
    lastPosition.posY = position.posY;
    lastPosition.posZ = position.posZ;
    position.posX = x;
    position.posY = y;
    position.posZ = z;
    boundingBox = null;
  }

  private void updatePositionHistory() {
    EntityPositionContext snapshot = position.clone();
    snapshot.hitboxShape = hasTypeData() ? hitboxShape() : null;
    snapshot.alternativeY = alternativePosition.posY;
    snapshot.alternativeTargetY = alternativePosition.newPosY;
    positionHistory.add(snapshot);
  }

  public double serverClientPositionOffset() {
    return distance(
      immediateServerPosition.getX(),
      immediateServerPosition.getY(),
      immediateServerPosition.getZ()
    );
  }

  public void setShiftedPositionY(double alternativeNewPosY) {
    alternativePosition.posY = alternativeNewPosY;
  }

  public double distance(double x, double y, double z) {
    double deltaX = Math.abs(x - position.posX);
    double deltaY = Math.abs(y - position.posY);
    double deltaZ = Math.abs(z - position.posZ);
    return Math.sqrt(deltaX * deltaX + deltaY * deltaY + deltaZ * deltaZ);
  }

  public double distanceTo(Position position) {
    return distance(position.getX(), position.getY(), position.getZ());
  }

  /**
   * Sets the position of the entity and the newPosRotationIncrements which is used to interpolate the entity position
   * in new ticks (Client side it also updates the rotation of the entity)
   *
   * @param newPosRotationIncrements the value which is used to interpolate the movement of the entity in new ticks
   */
  public void setPositionAndRotationEntityLiving(double x, double y, double z, int newPosRotationIncrements) {
    if (interpolation != null) {
      enqueueMovement(position.toPosition(), EntityPositionPath.linear(new Position(x, y, z)), interpolation.rotation());
      return;
    }
    if (!typeData().isLivingEntity()) {
      setPosition(x, y, z);
      return;
    }
    updatePositionHistory();
    position.newPosX = x;
    position.newPosY = y;
    position.newPosZ = z;
    position.newPosRotationIncrements = newPosRotationIncrements;
  }

  public void setAlternativeYPosition(double alternativeY) {
    if (!typeData().isLivingEntity()) {
      setShiftedPositionY(alternativeY);
      return;
    }
    alternativePosition.newPosY = alternativeY;
  }

  public boolean moving(double distance) {
    EntityPositionContext positions = this.position;
    return Hypot.fast(positions.newPosX - positions.posX, positions.newPosZ - positions.posZ) >= distance;
  }

  public boolean isEntityAlive() {
    return !this.dead && (this.health > 0.0f || Float.isNaN(this.health));
  }

  public List<Entity> passengers() {
    return passengers;
  }

  public void clearPassengers() {
    passengers.clear();
  }

  public void addPassenger(Entity entity) {
    passengers.add(entity);
  }

  public void removePassenger(Entity passenger) {
    passengers.remove(passenger);
  }

  public void mountToEntity(Entity mountedOnEntity) {
    this.vehicle = mountedOnEntity;
  }

  public void unmountFromEntity() {
    vehicle = null;
  }

  public Entity vehicle() {
    return vehicle;
  }

  public boolean isInVehicle() {
    return vehicle != null;
  }

  public boolean tracingEnabled() {
    return enabledResponseTracing;
  }

  public boolean wasTracedLastCycle() {
    return wasTracedLastCycle;
  }

  public void setResponseTracingEnabled(boolean enabledResponseTracing) {
    this.wasTracedLastCycle = this.enabledResponseTracing;
    this.enabledResponseTracing = enabledResponseTracing;
  }

  public FeedbackObserver feedbackTracker() {
    return feedbackTracker;
  }

  public long pendingFeedbackPackets() {
    return feedbackTracker.pending();
  }

  public List<String> positionChanges() {
    List<String> messages = new ArrayList<>(positionChanges.size());
    try {
      debugPushLock.lock();
      for (PositionChange change : positionChanges) {
        messages.add(change.toString());
      }
    } finally {
      debugPushLock.unlock();
    }
    return messages;
  }

  /**
   * Returns the type name of this entity.
   */
  public String entityName() {
    return typeData().name();
  }

  public int entityId() {
    return entityId;
  }

  @Nullable
  public UUID entityUuid() {
    return entityUuid;
  }

  /** Profile name captured at spawn. Non-player scoreboard entries contain UUIDs instead. */
  @Nullable
  public String playerName() {
    return isPlayer ? scoreboardEntry : null;
  }

  /**
   * Resolves the current {@link BoundingBox} of the entity.
   *
   * @return the {@link BoundingBox}
   */
  public BoundingBox boundingBox() {
    if (boundingBox != null) {
      return boundingBox;
    }
    boundingBox = entityBoundingBoxFrom(position, this);
    return boundingBox;
  }

  void launchFireball(RawVector3d velocity) {
    fireballFlight = new LegacyFireballFlight(velocity.normalize());
  }

  private static final class LegacyFireballFlight {
    private final RawVector3d direction;
    private double speed;
    private double distance;

    private LegacyFireballFlight(RawVector3d direction) {
      this.direction = direction;
    }

    private void tick() {
      // The launch vector supplies acceleration. Air drag gives the furthest possible travel.
      distance += speed;
      speed = (speed + 0.1) * 0.95F;
    }

    private BoundingBox possiblePositions(BoundingBox spawn) {
      // The spawn is not acknowledged, so the client may be behind the tracked tick.
      return spawn.expand(direction.scale(distance));
    }
  }

  public BoundingBox reachHitbox(boolean useAlternativeY) {
    BoundingBox box = boundingBox();
    if (fireballFlight != null && clientSynchronized) {
      return fireballFlight.possiblePositions(box);
    }
    double shift = alternativePosition.posY - position.posY;
    return useAlternativeY && shift != 0 ? box.addJustMaxY(shift) : box;
  }

  public BoundingBox historicalHitbox(EntityPositionContext snapshot, int step, boolean useAlternativeY) {
    double fraction = step == 0 ? 0 : (double) step / snapshot.newPosRotationIncrements;
    double x = snapshot.posX + (snapshot.newPosX - snapshot.posX) * fraction;
    double y = snapshot.posY + (snapshot.newPosY - snapshot.posY) * fraction;
    double z = snapshot.posZ + (snapshot.newPosZ - snapshot.posZ) * fraction;
    double topY = useAlternativeY
      ? snapshot.alternativeY + (snapshot.alternativeTargetY - snapshot.alternativeY) * fraction : y;
    BoundingBox shape = snapshot.hitboxShape == null ? hitboxShape() : snapshot.hitboxShape;
    BoundingBox box = shape.offset(x, y, z);
    return topY == y ? box : box.addJustMaxY(topY - y);
  }

  public static BoundingBox entityBoundingBoxFrom(EntityPositionContext position, Entity entity) {
    double x = position.posX;
    double y = position.posY;
    double z = position.posZ;
    if (entity == null) {
      return new BoundingBox(x, y, z, x, y, z);
    }
    BoundingBox shape = position.hitboxShape == null ? entity.hitboxShape() : position.hitboxShape;
    return shape.offset(x, y, z);
  }

  private BoundingBox hitboxShape() {
    if (hitboxShape == null) {
      if (typeData.isLivingEntity() && typeData.isShulker() && dimensions != null) {
        hitboxShape = dimensions.shulkerShape();
      } else {
        double half = typeData.size().width() / 2.0;
        hitboxShape = new BoundingBox(-half, 0, -half, half, typeData.size().height(), half);
      }
    }
    return hitboxShape;
  }

  public static void setup() {
    /*
      Avoid possible class order deadlock
     */
    DESTROYED_ENTITY = new Destroyed();
  }

  /*
  Dead entities are used to identify recently removed entities.

  Some packets are synchronized and some are processed immediately so
  this type of entity ensures that the synchrosized packets are handled correctly.
   */
  public static Entity destroyedEntity() {
    return DESTROYED_ENTITY;
  }

  public static final class Destroyed extends Entity {
    private static final EntityTypeData TYPE = new EntityTypeData("destroyed", HitboxSize.zero(), -1, false, 8);

    public Destroyed() {
      super(0, TYPE, false);
    }

    @Override
    void onLivingUpdate(float tickSpeed) {
    }
  }

  @Override
  public String toString() {
    if (this instanceof Destroyed) {
      return "E[Destroyed]";
    }
    if (typeData == null) {
      return "E[" + entityId + "]";
    }
    return "E[" + entityId + "/" + typeData.name() + "]";
  }
}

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

package de.jpx3.intave.user.meta;

import de.jpx3.intave.check.movement.update.SetOrAddMotion;
import de.jpx3.intave.player.effect.Effects;
import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.annotate.DispatchTarget;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.physics.BlockProperties;
import de.jpx3.intave.block.tick.ShulkerBox;
import de.jpx3.intave.block.tick.piston.PistonSlimeMovement;
import de.jpx3.intave.block.tick.piston.PistonTick;
import de.jpx3.intave.block.type.BlockTypeAccess;
import de.jpx3.intave.check.interaction.interaction.BlockTrustChain;
import de.jpx3.intave.check.movement.config.MovementConfiguration;
import de.jpx3.intave.check.movement.environment.*;
import de.jpx3.intave.check.movement.evaluation.LegacyWebContact;
import de.jpx3.intave.check.movement.evaluation.MaskedMotionTolerance;
import de.jpx3.intave.check.movement.simulator.BoatSimulator;
import de.jpx3.intave.check.movement.simulator.Simulation;
import de.jpx3.intave.check.movement.simulator.Simulator;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.check.movement.update.Reduce;
import de.jpx3.intave.check.movement.update.TickAmbiguousUpdate;
import de.jpx3.intave.executor.RateLimiter;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.tracker.entity.CamelEntity;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.MountInterpolation;
import de.jpx3.intave.module.tracker.entity.Mountable;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.packet.contract.immutable.ClientboundPlayerRotationPacket;
import de.jpx3.intave.packet.contract.immutable.OncePerTick;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.player.effect.Effect;
import de.jpx3.intave.player.attribute.AttributeModifier;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.player.collider.complex.SimulationResult;
import de.jpx3.intave.share.*;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.share.opt.ElasticRingDeque;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.world.border.WorldBorder;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import static de.jpx3.intave.IntaveControl.REPLACE_JOAP_SETBACK_WITH_CM;
import static de.jpx3.intave.check.movement.environment.MoveMetric.*;
import static de.jpx3.intave.check.movement.environment.MovementCharacteristics.resolveFriction;
import static de.jpx3.intave.player.attribute.AttributeModifier.Operation.ADD_PERCENTAGE;
import static de.jpx3.intave.share.ClientMath.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_15;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_6;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_11;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_3;

public final class MovementMetadata implements SimulationEnvironment {
  private static final double ENTITY_COLLISION_DISTANCE = 1.8;
  public static final AttributeModifier SPRINTING_MODIFIER = AttributeModifier.newBuilder(
    UUID.fromString("662A6B8D-DA3E-4C1C-8813-96EA6097278D")
  ).withAmount(0.3F).withOperation(ADD_PERCENTAGE).withName("Sprint Boost").build();
  private final Player player;
  private final User user;
  public final BlockTrustChain placementTrustChain = new BlockTrustChain();
  public final List<TickAmbiguousUpdate> tickAmbiguousUpdates = new LinkedList<>();
  public final List<SetOrAddMotion> pendingVelocityUpdates = new ArrayList<>();
  public float width = 0.6f, height = 1.8f;
  public float stepHeight = 0.6f;
  public double stepHeightThisMove = 0d;
  public double widthRounded, heightRounded;
  public volatile boolean gliding;
  public volatile boolean autoSpinAttack;
  public volatile boolean raining;
  public volatile boolean sentRaining;
  public volatile @Nullable String sentDimension;
  private @Nullable Boolean simulatedFlying;
  private @Nullable Boolean simulatedFlyingDisablePending;
  private volatile boolean legacyItemUseSlotSwitchPending;
  private volatile boolean legacyItemUseReleaseUncertain;
  private volatile boolean legacyItemUseForcedReleaseApplied;
  public volatile @Nullable BlockPosition sleepingBedPosition;
  public int fireworkRocketsPower = 1;
  public boolean onGround, lastOnGround, step, onGroundWithRiptide;
  public boolean collidedHorizontally, collidedVertically;
  public float artificialFallDistance;
  public boolean dealCustomFallDamage;
  public double gravity = 0.08;
  public boolean outsideBorder = true;
  public RawVector3d lookVector = RawVector3d.ZERO;
  public double verifiedLastPositionX, verifiedLastPositionY, verifiedLastPositionZ;
  public String verifiedPositionOrigin;
  public double lastPositionX, lastPositionY, lastPositionZ;
  private Position lastReportedPosition;
  public double positionX, positionY, positionZ;
  private Position riderPosition, lastRiderPosition;
  public boolean sprinting, lastSprinting, hasSprintSpeed, sneaking, lastSneaking;
  public int sprintSneakFaults;
  public boolean acceptSneakFaults = true;
  public float rotationYaw, rotationPitch;
  public float lastRotationYaw, lastRotationPitch;
  public long invalidVehiclePositionTicks = 0;
  // Timestamps
  public long lastTimeSneaking, lastTimeJumped, lastRotation;
  public Motion sneakPatchVelocity;
  public Motion lastVelocity = Motion.newEmpty();
  public float frictionMultiplier = 0.09998f;
  public int lastPositionUpdate;
  // Packets in flight when the server sends respawn still belong to the previous player state.
  public int acknowledgedRespawns;
  @Nullable
  public Fluid interactingFluid;
  public boolean inRespawnScreen;
  public boolean inWater;
  public boolean inWeb;
  public @Nullable LegacyWebContact reportedWebContact;
  public boolean checkWebStateAgainNextTick = false;
  public int reduceTicks = 0;
  public boolean onLadderLast;
  public boolean aquaticUpdateInLava;
  public double aquaticUpdateLavaDepth;
  public AtomicInteger pendingVelocityPackets = new AtomicInteger();
  public final AtomicInteger pendingVehicleMounts = new AtomicInteger();
  public int physicsPacketRelinkFlyVL; // In Air
  public boolean invalidMovement, suspiciousMovement;
  public boolean movementCheckFailed;
  public boolean treatThisFlyPacketAsMovePacket;
  public double baseMotionX, baseMotionY, baseMotionZ; // base or last motion, exclusively for the physics check
  public double baseMotionXBeforeVelocity, baseMotionYBeforeVelocity, baseMotionZBeforeVelocity;
  private List<PostTickSimulation> postTickSimulations = Collections.emptyList();
  private List<PistonSlimeMovement> pistonSlimeMovements = Collections.emptyList();
  public PistonTick pistonTick = PistonTick.EMPTY;
  private PistonTick simulatedPistonTick;
  private Map<BlockPosition, ShulkerBox> shulkerBoxes = Collections.emptyMap();
  public double endMotionXOverride = Double.NaN, endMotionYOverride = Double.NaN, endMotionZOverride = Double.NaN;
  public int highestLocalRiptideLevel = 0;
  private MountInterpolation mountInterpolation;
  private RiptideSpin riptideSpin;
  public boolean physicsResetMotionX, physicsResetMotionZ;
  public int keyForward, keyStrafe;
  public int lastKeyForward, lastKeyStrafe;
  public boolean ignoredAttackReduce = false;
  public int shulkerXToleranceRemaining;
  public int shulkerYToleranceRemaining;
  public int shulkerZToleranceRemaining;
  public int lowestShulkerY = Integer.MAX_VALUE, highestShulkerY = Integer.MIN_VALUE;
  public int pistonMotionToleranceRemaining;
  public double pistonHorizontalAllowance;
  public double pistonVerticalAllowance;
  public BoundingBox pistonCollisionArea;
  // Will be set to true if the player sends a flying packet and receives server velocity later
  public boolean physicsUnpredictableVelocityExpected;
  // Jump prevention
  public boolean physicsJumped;
  public double physicsJumpedOverrideVL;
  public boolean currentlyInBlock;
  // Entity collision
  public boolean enforceBoatStep;
  public float boatGlide;
  public double waterLevel;
  public BoatSimulator.Status boatStatus = BoatSimulator.Status.ON_LAND,
    previousBoatStatus = BoatSimulator.Status.ON_LAND;
  public boolean dropPostTickMotionProcessing;
  public boolean movementWithheldForTeleport;
  public @Nullable ClientboundPlayerRotationPacket expectedServerRotation;

  public volatile boolean awaitTeleport = false, awaitOutgoingTeleport = false;
  public int outgoingTeleportCountdown = 5;
  public enum IgnoredMovement { FORWARD, CANCEL, RESET_POSITION, SERVER_ROTATION, PASSENGER_POSITION }

  // Forwarded replies and item-use syncs still have to be excluded by later observers.
  private PlayerMovement ignoredMove;
  private IgnoredMovement ignoredMovement;
  private long movementReceivedAt;
  private Rotation itemUseFacing;
  public boolean tickHadPosition;
  private boolean tickHadRotation;
  private boolean tickHadMovement;
  private static final int TELEPORT_RESEND_TIMEOUT_TICKS = 40;
  public volatile int teleportResendCountdown = Integer.MAX_VALUE;

  public AtomicReference<Deque<Teleport>> pendingTeleports = new AtomicReference<>(new ElasticRingDeque<>(16));
  public final Map<Long, Teleport> expectedTeleportPositionReplies = new LinkedHashMap<>();
  public long splitTeleportAcceptPacketNumber;
  public @Nullable Position expectedPassengerPosition;
  public boolean awaitingTranslatedTeleportPosition;
  public boolean serverReceivedPositionThisTick;
  public volatile boolean inRecovery;
  public volatile boolean sentTeleportIdBefore = false;
  public volatile int lastTeleportAcceptId = -1;
  public volatile long teleportSequence = 0;
  private OptionalInt serverTeleportId = OptionalInt.empty();
  private boolean serverTeleportAcknowledged;
  private @Nullable Position lateServerTeleportPosition;
  private long recoveryGeneration;
  private long recoveryFinalTeleportSequence = Long.MAX_VALUE;

  public long lastSimulationSprintResetAttempt;
  // States if an external entity push onto the player is estimated
  public boolean pushedByEntity;
  // Key inputs sent by the client
  public boolean legacyVehicleKeyInput = false;
  public int legacyVehicleForwardKey = 0;
  public int legacyVehicleStrafeKey = 0;
  public boolean clientPressedJump = false;
  public boolean forceCorrectReduce = false;
  // Count resets on start item-usage and increases if the simulation suspects the player ignored item-usage slowdown
  public int handItemSimulationFails = 0;
  private boolean hasJumpFactor;
  private double resetMotion, frictionPosSubtraction;
  private double motionX, motionY, motionZ;
  private boolean sprintingAllowed;
  private float yawSine = 0;
	private float yawCosine = 1;
	private volatile Pose pose = Pose.STANDING;
  private Simulator simulator = Simulators.PLAYER;
  @Nullable
  public BlockPosition mainSupportingBlockPos = null;
  public boolean onGroundNoBlocks = false;
	private Material frictionMaterial = Material.AIR, previousFrictionMaterial = Material.AIR;
  private Material collideMaterial = Material.AIR, previousCollideMaterial = Material.AIR;

  private SimulationResult beforeMoveCollider = SimulationResult.invalid();
  private MovementConfiguration lastMovementConfiguration = MovementConfiguration.blank();

  private volatile BoundingBox boundingBox = BoundingBox.fromBounds(0, 0, 0, 0, 0, 0);
  private boolean boundingBoxSetup = false;
  @Nullable
  private RawVector3d motionMultiplier = null;
  private double jumpMotion;
  private double aiMoveSpeed;
  private float rawJumpMovementFactor;
  private boolean eyesInWater;
  private boolean swimming;
  // Vehicle
  private Entity vehicle;
  private final Rotation vehicleRotation = Rotation.zero();
  private @Nullable Position expectedBoatTeleportEcho;
  private @Nullable Position expectedMountTeleportEcho;
  private boolean vehicleCanBeRidden;
  private double attachMoveDistance;
  // Flight disallow protection
  public int criticalFlyingDisallowStacks;
  public int criticalFlyingBlockMovementStacks;
  public boolean criticalFlyingDisallowWasTeleported;
  public double criticalEnterPosX, criticalEnterPosY, criticalEnterPosZ;
  public final RateLimiter criticalTeleportRateLimiter = new RateLimiter(10, 2, TimeUnit.SECONDS);
  public final RateLimiter simulationRateLimiter = new RateLimiter(100_000, 1_000, TimeUnit.SECONDS);
  private volatile Position verifiedPosition;
  public volatile Input input = Input.none();
  public volatile Input lastInput = Input.none();
  public Input boatInput = Input.none();
  private Input mountInput = Input.none();
  private boolean receivedMountMove;
  private float steeringStrength;
  private float mountKeyStrength = 0.98F;
  private @NotNull WorldBorder worldBorder = WorldBorder.createDefault();
  public final MaskedMotionTolerance maskedMotionTolerance = new MaskedMotionTolerance();

  // tick for causal constraint solving
  // must always be a client position packet
  // must not be implied flying or client_tick_end
  private long currentTick = 0;
  private long gameTimeOffset = Long.MIN_VALUE;
  private long currentSequence = 0;
  private long activeSequence = 0;

  private final Map<MoveMetric, Integer> activeTracker = new EnumMap<>(MoveMetric.class);
  private final Map<MoveMetric, Integer> pastTracker = new EnumMap<>(MoveMetric.class);
  private final Set<Integer> observedAttachedFireworkRockets = new HashSet<>();
  private final Set<Integer> clientAttachedFireworkRockets = new HashSet<>();

  public final Long2LongOpenHashMap branchFrequency = new Long2LongOpenHashMap();
  public long branchFrequencyTrimCounter = 0;

  {
    for (MoveMetric value : MoveMetric.values()) {
      activeTracker.put(value, value.activeDefault());
      pastTracker.put(value, value.pastDefault());
    }
  }

  public LongAdder activeTicks = new LongAdder();
  public LongAdder passiveTicks = new LongAdder();

  public MovementMetadata(Player player, User user) {
    this.player = player;
    this.user = user;
  }

  public void setup() {
    if (player != null) {
      if (player.hasMetadata("intave.testplayer.gliding")) {
        this.gliding = player.getMetadata("intave.testplayer.gliding").get(0).asBoolean();
      } else if (MinecraftVersions.VER1_9_0.atOrAbove() && user.meta().protocol().canUseElytra()) {
        Synchronizer.synchronize(user, () -> this.gliding = player.isGliding());
      }
    }
    applyPlayerStats();
    applyPlayerLocation();
  }

  public void setupDefaults() {
    ProtocolMetadata clientData = user.meta().protocol();
    int version = clientData.protocolVersion();
    this.resetMotion = version <= VER_1_8 ? 0.005 : 0.003;
    this.frictionMultiplier = version <= VER_1_15 ? 0.16277136f : 0.16277137F;
    this.frictionPosSubtraction = version <= VER_1_15 ? 1.0 : 0.500001;
    this.hasJumpFactor = version >= VER_1_15;
    if (!boundingBoxSetup) {
      Location location = player == null ? new Location(null, verifiedLastPositionX, verifiedLastPositionY, verifiedLastPositionZ) : player.getLocation();
      boundingBox = BoundingBox.fromPosition(user, this, location.getX(), location.getY(), location.getZ());
      boundingBoxSetup = true;
    }
  }

  private void applyPlayerLocation() {
    Location location;
    if (player == null) {
      World world = null;
      if (Bukkit.getServer() != null) {
        world = Bukkit.getWorlds().get(0);
      }
      location = new Location(world, 0, 0, 0);
    } else {
      location = player.getLocation();
      artificialFallDistance = player.getFallDistance();
    }
    verifiedPosition = Position.of(location);
    lastReportedPosition = verifiedPosition;
    positionX = location.getX();
    positionY = location.getY();
    positionZ = location.getZ();
    lastPositionX = positionX;
    lastPositionY = positionY;
    lastPositionZ = positionZ;
    verifiedLastPositionX = positionX;
    verifiedLastPositionY = positionY;
    verifiedLastPositionZ = positionZ;
    verifiedPositionOrigin = "initial";
    setRotation(0, 0);
    updateSize();
  }

  private void applyPlayerStats() {
    if (player == null) {
      return;
    }
    setSprinting(player.isSprinting());
    setSneaking(player.isSneaking());
  }

  @DispatchTarget
  public void updateMovement(
    double newPositionX, double newPositionY, double newPositionZ,
    float newRotationYaw, float newRotationPitch,
    boolean hasMovement, boolean hasRotation
  ) {
    // Another movement can arrive before the client's tick-end packet.
    if (ticks(ATTACK_REDUCE_APPLIED) > 0) {
      inactiveTick(ATTACK_REDUCE_APPLIED);
    }
    if (!boundingBoxSetup) {
      setupDefaults();
    }
    jumpMotion = MovementCharacteristics.jumpMotionFor(body(), jumpUpwardsMotion());
    lastPositionX = positionX;
    lastPositionY = positionY;
    lastPositionZ = positionZ;
    if (hasMovement) {
      positionX = newPositionX;
      positionY = newPositionY;
      positionZ = newPositionZ;
    } else {
      setPast(FLYING_PACKET_CLIENT, 0);
    }

    lastRotationYaw = rotationYaw;
    lastRotationPitch = rotationPitch;
    if (hasRotation) {
      setRotation(newRotationYaw, newRotationPitch);
    }

    if (hasMovement || hasRotation) {
      motionX = positionX - verifiedLastPositionX;
      motionY = positionY - verifiedLastPositionY;
      motionZ = positionZ - verifiedLastPositionZ;
      double baseGravity = user.meta().protocol().supportsGravityAttribute()
        ? body().gravity()
        : 0.08D;
      if (mount() != null && mount().noGravity()) {
        baseGravity = 0.0D;
      }
      boolean falling = offsetMotionY() <= 0.0D;
      boolean slowFalling = falling && user.meta().protocol().aquaticUpdate()
        && body().potions().has(Effect.SLOW_FALLING);
      if (slowFalling) {
        artificialFallDistance = 0f;
      }
      gravity = resolveGravity(baseGravity, falling, slowFalling);
      updateEntityActionStates();
      updateMovementMetaData();
    }

    if (!user.meta().protocol().trailsAndTailsUpdate()) {
      compileSpecialBlocks();
    }

    recheckWebStateFromLastTick();
  }

  static double resolveGravity(double gravity, boolean falling, boolean slowFalling) {
    return falling && slowFalling ? Math.min(gravity, 0.01D) : gravity;
  }

  @Override
  public void setPosition(double x, double y, double z) {
    lastPositionX = positionX;
    lastPositionY = positionY;
    lastPositionZ = positionZ;
    positionX = x;
    positionY = y;
    positionZ = z;
    setBoundingBox(BoundingBox.fromPosition(user, this, x, y, z));
  }

  @Override
  public void setRotation(float newRotationYaw, float newRotationPitch) {
    itemUseFacing = null;
    rotationYaw = newRotationYaw;
    rotationPitch = newRotationPitch;
    lookVector = RawVector3d.fromRotation(rotationYaw, rotationPitch);
    float rotationYawInRadians = rotationYaw * (float) Math.PI / 180.0F;
    yawSine = sin(rotationYawInRadians);
    yawCosine = cos(rotationYawInRadians);
  }

  public void recheckWebStateFromLastTick() {
    if (!checkWebStateAgainNextTick) {
      return;
    }
    checkWebStateAgainNextTick = false;
    // only check if we missed ticks
    if (!receivedFlyingPacketIn(3)) {
      return;
    }
    // boundingbox from last tick!
    int blockPositionStartX = floor(boundingBox.minX + 0.001);
    int blockPositionStartY = floor(boundingBox.minY + 0.001);
    int blockPositionStartZ = floor(boundingBox.minZ + 0.001);
    int blockPositionEndX = floor(boundingBox.maxX - 0.001);
    int blockPositionEndY = floor(boundingBox.maxY - 0.001);
    int blockPositionEndZ = floor(boundingBox.maxZ - 0.001);

    inWeb = false;
    for (int x = blockPositionStartX; x <= blockPositionEndX; x++) {
      for (int y = blockPositionStartY; y <= blockPositionEndY; y++) {
        for (int z = blockPositionStartZ; z <= blockPositionEndZ; z++) {
          Material material = VolatileBlockAccess.typeAccess(user, x, y, z);
          if (material == BlockTypeAccess.WEB) {
            inWeb = true;
          }
        }
      }
    }
  }

  @Override
  public boolean areEyesInWater() {
    return this.eyesInWater;
  }

  @Override
  public void setEyesInWater(boolean eyesInWater) {
    this.eyesInWater = eyesInWater;
  }

  @Override
  public void setInteractingFluid(Fluid interactingFluid) {
    this.interactingFluid = interactingFluid;
  }

  @Override
  public void setPose(Pose pose) {
    this.pose = pose;
    refreshDimensions();
  }

  public void refreshDimensions() {
    updateSize();
    if (boundingBoxSetup) {
      boundingBox = BoundingBox.fromPosition(user, this, position());
    }
  }

  private float jumpUpwardsMotion() {
    float jumpStrength = (float) body().jumpStrength();
    if (Float.isNaN(jumpStrength) || jumpStrength < 0 || jumpStrength > 32) {
      jumpStrength = 0.42f;
    }
    return hasJumpFactor ? jumpStrength * jumpFactor() : jumpStrength;
  }

  private float jumpFactor() {
    float f = jumpFactorOf(VolatileBlockAccess.typeAccess(user, positionX, positionY, positionZ));
    float f1 = jumpFactorOf(frictionMaterial());
    return (double) f == 1.0D ? f1 : f;
  }

  private float jumpFactorOf(Material material) {
    return BlockProperties.of(material).jumpFactor();
  }

  @Override
  public void setSimulationResult(SimulationResult result) {
    this.beforeMoveCollider = result;
  }

  @Override
  public SimulationResult simulationResult() {
    return beforeMoveCollider;
  }

  @Override
  public MovementConfiguration lastMovementConfiguration() {
    return lastMovementConfiguration;
  }

  @Override
  public void setLastMovementConfiguration(MovementConfiguration configuration) {
    this.lastMovementConfiguration = configuration;
  }

  @Override
  public boolean collidedWithEntity() {
    for (Entity entity : user.meta().connection().movementColliders()) {
      if (entity.typeData().isBoat()) {
        if (entity.distance(verifiedLastPositionX, verifiedLastPositionY, verifiedLastPositionZ) < ENTITY_COLLISION_DISTANCE) {
          return true;
        }
      } else if (user.protocolVersion() >= VER_1_21_6 && !entity.isBaby() && nearTopSurface(entity.boundingBox())) {
        return true;
      }
    }
    return false;
  }

  private boolean nearTopSurface(BoundingBox box) {
    double dy = verifiedLastPositionY - box.maxY;
    if (dy < -1.0E-7 || dy >= ENTITY_COLLISION_DISTANCE) {
      return false;
    }
    double dx = verifiedLastPositionX - clamp_double(verifiedLastPositionX, box.minX, box.maxX);
    double dz = verifiedLastPositionZ - clamp_double(verifiedLastPositionZ, box.minZ, box.maxZ);
    return dx * dx + dy * dy + dz * dz < ENTITY_COLLISION_DISTANCE * ENTITY_COLLISION_DISTANCE;
  }

  /** Pair each vehicle position with the seat and mount rotation from that movement packet. */
  public void recordRiderPosition(@Nullable Rotation vehicleRotation) {
    lastRiderPosition = riderPosition;
    riderPosition = null;
    receivedMountMove = vehicleRotation != null && mount() != null;
    if (vehicleRotation == null || vehicle == null) {
	    return;
    }
    setVehicleRotation(vehicleRotation);
    if (mount() != null) {
      riderPosition = mount().riderPosition(position(), vehicleRotation.yaw(), pose(), pose().scale(user));
    }
  }

  public Position interactionPosition() {
    return riderPosition == null ? position() : riderPosition;
  }

  public Position lastInteractionPosition() {
    return lastRiderPosition == null ? lastPosition() : lastRiderPosition;
  }

  public float eyeHeight() {
    return eyeHeight(pose);
  }

  public float eyeHeight(Pose pose) {
    float output;
    switch (pose) {
      case SWIMMING:
      case FALL_FLYING:
      case SPIN_ATTACK:
        output = 0.4f;
        break;
      case SLEEPING:
        output = 0.2f;
        break;
      case CROUCHING:
        output = 1.62f - user.meta().protocol().cameraSneakOffset();
        break;
      default:
        output = 1.62f;
        if (user.meta().movement().isInRidingVehicle()) {
          Entity vehicle = user.meta().movement().vehicle;
          if (vehicle.hasTypeData() && vehicle.typeData().isBoat()) {
	          output = (float) (output - (vehicle.typeData().mountedYOffset() + 0.35));
          }
        }
        break;
    }
    return output * pose.scale(user);
  }

  private void updateMovementMetaData() {
    MetadataBundle meta = user.meta();
    AbilityMetadata abilityData = meta.abilities();
    rawJumpMovementFactor = 0.02f;
    aiMoveSpeed = abilityData.movementSpeedWithoutSprinting();
  }

  public boolean blockOnPositionSoulSpeedAffected() {
    return BlockProperties.of(frictionMaterial()).soulSpeedAffected();
  }

  @Override
  public double fallDistance() {
    return artificialFallDistance;
  }

  @Override
  public void resetFallDistance() {
    artificialFallDistance = 0;
  }

  @Override
  public void addFallDistance(double fallDistance) {
    artificialFallDistance += (float) fallDistance;
  }

  private void updateEntityActionStates() {
    MetadataBundle meta = user.meta();
    AbilityMetadata abilities = meta.abilities();
    ProtocolMetadata protocol = meta.protocol();
    InventoryMetadata inventoryData = meta.inventory();
    sprintingAllowed = sprinting;
    if (sneaking && !protocol.canSprintWhileSneaking()) {
      sprintingAllowed = false;
    }
    // Swim sprint can start underwater and continue after only the eyes leave the water.
    boolean preventWaterSprint = protocol.aquaticUpdate()
      && inWater()
      && !shouldHaveSwimmingPose()
      && !areEyesInWater()
      && ticksPast(SPRINT_CHANGE) > 2;
    if (inventoryData.inventoryOpen() || abilities.foodLevel <= 6) {
      sprintingAllowed = false;
    }
  }

  public boolean inLava() {
    ProtocolMetadata clientData = user.meta().protocol();
    if (clientData.aquaticUpdate()) {
      return aquaticUpdateInLava;
    } else {
      BoundingBox lavaBoundingBox = boundingBox().grow(
        -0.1f,
        -0.4000000059604645D,
        -0.1f
      );
      return Collision.rasterizedLiquidSearch(user, lavaBoundingBox, Fluid::isOfLava);
    }
  }

  @Override
  public void setInLava(boolean inLava) {
    aquaticUpdateInLava = inLava;
    if (!inLava) {
      aquaticUpdateLavaDepth = 0.0;
    }
  }

  @Override
  public double lavaDepth() {
    return aquaticUpdateLavaDepth;
  }

  @Override
  public void setLavaDepth(double lavaDepth) {
    aquaticUpdateLavaDepth = Math.max(0.0, lavaDepth);
    if (aquaticUpdateLavaDepth > 0.0) {
      aquaticUpdateInLava = true;
    }
  }

  @Override
  public boolean inWeb() {
    return inWeb;
  }

  @Override
  public void setInWeb(boolean inWeb) {
    this.inWeb = inWeb;
  }

  @Override
  public void resetInWeb() {
    inWeb = false;
  }

  @Override
  public boolean onGround() {
    return onGround;
  }

  @Override
  public void setOnGround(boolean onGround) {
    this.onGround = onGround;
  }

  @Override
  public boolean lastOnGround() {
    return lastOnGround;
  }

  @Override
  public void setLastOnGround(boolean lastOnGround) {
    this.lastOnGround = lastOnGround;
  }

  @Override
  public boolean collidedHorizontally() {
    return collidedHorizontally;
  }

  @Override
  public boolean collidedVertically() {
    return collidedVertically;
  }

  public boolean receivedFlyingPacketIn(int ticks) {
    ProtocolMetadata protocol = user.meta().protocol();
    if (!protocol.flyingPacketsCausePositionUncertainty()) {
      return false;
    }
    if (protocol.emptyFlyingPacketsAreExplicitlySent()) {
      return ticksPast(FLYING_PACKET_CLIENT) <= ticks && ticksPast(FLYING_PACKET_ACCURATE) <= ticks;
    } else {
      return ticksPast(FLYING_PACKET_ACCURATE) <= ticks;
    }
  }

  @Deprecated
  @Override
  public boolean denyJump() {
    InventoryMetadata inventoryData = user.meta().inventory();
    if (inventoryData.inventoryOpen()) {
      return true;
    }
    // disable for 1.15+ clients
    if (user.meta().protocol().beeUpdate()) {
      return false;
    }
    int trustFactorSetting = user.trustFactorSetting("movement.joap-limit") + (REPLACE_JOAP_SETBACK_WITH_CM ? 1 : 0);
    return ticksPast(VELOCITY) == 0 && sprinting && lastVelocityApplicableForJumpDenial() && physicsJumpedOverrideVL >= trustFactorSetting;
  }

  public boolean lastVelocityApplicableForJumpDenial() {
    return lastVelocity != null && lastVelocity.horizontalLength() > 0.2;
  }

  public double baseMoveSpeed() {
    Effects potions = user.meta().abilities().potions();
    int speedAmplifier = potions.speed().level();
    double baseSpeed = 0.271;
    if (speedAmplifier != 0) {
      baseSpeed *= 1.0 + (0.4 * speedAmplifier);
    }
    if (sneaking) {
      baseSpeed *= 0.2;
    }
    return baseSpeed;
  }

  // On 1.8 self metadata writes the sprint bit before the next local attack.
  // Local movement can start sprinting again without another START_SPRINTING.
  private long attackSprintTick = -1;
  private boolean attackSprintFlag;

  public void observeSelfSprintFlag(boolean enabled) {
    attackSprintTick = currentTick;
    attackSprintFlag = enabled;
  }

  public boolean sprintingAtAttack() {
    return attackSprintTick == currentTick ? attackSprintFlag : sprinting;
  }

  public void setSprinting(boolean sprinting) {
    attackSprintTick = -1;
    this.sprinting = sprinting;
    activeTick(SPRINT_CHANGE);
    AbilityMetadata abilities = user.meta().abilities();
    abilities.setModifierEnabled(
      AttributeType.MOVEMENT_SPEED, SPRINTING_MODIFIER, sprinting
    );
  }

  @Override
  public void activeTick(MoveMetric metric) {
    activeTracker.put(metric, ticks(metric) + 1);
    pastTracker.put(metric, 0);
  }

  @Override
  public void inactiveTick(MoveMetric metric) {
    activeTracker.put(metric, 0);
    pastTracker.put(metric, ticksPast(metric) + 1);
  }

  @Override
  public int reduceTicks() {
    return reduceTicks;
  }

  @Override
  public void resetPhysicsPacketRelinkFlyVL() {
    physicsPacketRelinkFlyVL = 0;
  }

  @Override
  public int ticks(MoveMetric metric) {
    return activeTracker.getOrDefault(metric, metric.activeDefault());
  }

	@Override
  public int ticksPast(MoveMetric metric) {
    return pastTracker.computeIfAbsent(metric, MoveMetric::pastDefault);
  }

	public void setPast(MoveMetric metric, int ticks) {
		pastTracker.put(metric, ticks);
	}

  @Override
  public void aquaticUpdateLavaReset() {
    setInLava(false);
  }

  @Override
  public float height() {
    return height;
  }

  @Override
  public double heightRounded() {
    return heightRounded;
  }

  @Override
  public void setHeight(float height) {
    this.height = height;
    this.heightRounded = Math.round(height * 500d) / 1000d;
  }

  @Override
  public float width() {
    return width;
  }

  @Override
  public void setWidth(float width) {
    this.width = width;
    this.widthRounded = Math.round(width * 500d) / 1000d;
  }

  @Override
  public double widthRounded() {
    return widthRounded;
  }

  @Override
  public Fluid interactingFluid() {
    return interactingFluid;
  }

  @Override
  public void assumeOccurred(Simulation simulation) {
    SimulationResult collider = simulation.result();
    if (pistonTick != PistonTick.EMPTY && user.meta().protocol().sendsMovementAfterBlockEntities()) {
      simulatedPistonTick = pistonTick;
    }
    onGround = collider.onGround();
    collidedHorizontally = collider.collidedHorizontally();
    collidedVertically = collider.collidedVertically();
    physicsResetMotionX = collider.resetMotionX();
    physicsResetMotionZ = collider.resetMotionZ();

    MovementConfiguration configuration = simulation.configuration();
    keyForward = configuration.forward();
    keyStrafe = configuration.strafe();
    physicsJumped = configuration.isJumping();

    boolean step = collider.step();
	  stepHeightThisMove = step ? collider.stepHeightThisMove() : 0;
    if (step) {
      activeTick(STEP);
    }
    if (collider.edgeSneak()) {
      activeTick(EDGE_SNEAKING);
    }
    double physicsUncertainty = user.meta().protocol().flyingPacketUncertaintyRadius();
    if (simulation.resultsInFlyingPacket(this, physicsUncertainty)) {
      activeTick(FLYING_PACKET_ACCURATE);
    }
//    if (user.meta().protocol().newBlockEntityIntersectionLogic()) {
//    }
    // <tolerances>
    Motion offsetMotion = collider.travelOffset();
    Motion actualMotion = simulation.actualMotion();
    if (!collider.edgeSneak() && offsetMotion.horizontalDistance(actualMotion) > 0.1) {
      maskedMotionTolerance.set(
        actualMotion.motionX,
        actualMotion.motionZ
      );
    }
    // </tolerances>
    // <performance>
    branchFrequency.addTo(simulation.branchFrequencyKey(), 1L);
    if (branchFrequencyTrimCounter++ % 10000 == 0) {
      branchFrequency.long2LongEntrySet().removeIf(entry -> {
        long decayedFrequency = entry.getLongValue() / 3;
        if (decayedFrequency <= 10) {
          return true;
        }
        entry.setValue(decayedFrequency);
        return false;
      });
    }
    // </performance>
    // <analytics>
    boolean active = simulation.configuration().anyKeypress() || simulation.environment().rotated();
    (active ? activeTicks : passiveTicks).increment();
	  // </analytics>
    setLastMovementConfiguration(configuration);
    setSimulationResult(collider);
  }

  @Override
  public void tickComplete(
    boolean hasMovement,
    boolean hasRotation,
    boolean isRealClientTick
  ) {
    step = false;
    reduceTicks = 0;
    invalidMovement = false;
    treatThisFlyPacketAsMovePacket = false;
    legacyVehicleKeyInput = false;
    suspiciousMovement = false;
    ignoredAttackReduce = false;
    dropPostTickMotionProcessing = false;
    movementWithheldForTeleport = false;
    physicsUnpredictableVelocityExpected = false;
    lastSprinting = sprinting;
    lastSneaking = sneaking;
    if (isRealClientTick) {
      currentTick++;
      if (riptideSpin != null && riptideSpin.expired(currentTick)) {
	      riptideSpin = null;
      }
      tickAmbiguousUpdates.removeIf(tau -> tau.expired(this));
      if (!pistonSlimeMovements.isEmpty()) {
        pistonSlimeMovements.removeIf(movement -> movement.expired(currentTick));
      }
      if (user.protocolVersion() >= VER_1_21_11) {
	      worldBorder.tick();
      }
    }

    // <tolerances>

    if (shulkerXToleranceRemaining > 0) {
      shulkerXToleranceRemaining--;
    }
    if (shulkerYToleranceRemaining > 0) {
      shulkerYToleranceRemaining--;
      if (shulkerYToleranceRemaining == 0) {
        highestShulkerY = Integer.MIN_VALUE;
        lowestShulkerY = Integer.MAX_VALUE;
      }
    }
    if (shulkerZToleranceRemaining > 0) {
      shulkerZToleranceRemaining--;
    }

    if (pistonMotionToleranceRemaining > 0) {
      pistonMotionToleranceRemaining--;
    }

    maskedMotionTolerance.afterTick(
      offsetMotionX(),
      offsetMotionZ()
    );

    // </tolerances>

    activeTick(
      ALIVE
    );

    tick(IN_WEB, inWeb());
    tick(IN_WATER, inWater());
    tick(SNEAKING, isSneaking());
    tick(SPRINTING, isSprinting());
    inactiveTick(TELEPORT);
    tick(ELYTRA_FLYING, gliding);
    tick(INVENTORY_OPEN, user.meta().inventory().inventoryOpen());

    inactiveTick(
      STEP,
      ATTACK_REDUCE_APPLIED,
      IN_LAVA,
      VELOCITY,
      EDGE_SNEAKING,
      SPRINT_CHANGE,
      LONG_TELEPORT,
      BLOCK_PLACEMENT,
      FIREWORK_ROCKETS,
      VEHICLE_ATTACHMENT,
      VEHICLE_DETACHMENT,
      RECEIVED_VELOCITY_PACKET
    );

    if (!user.meta().protocol().sendsClientTickEnd()) {
      inactiveTick(ATTACK_REDUCE);
    }

    if (hasMovement || hasRotation) {
      inactiveTick(EXTERNAL_VELOCITY);
    }

    if (flyingDisablePending()) {
      setFlying(false);
      setFlyingDisablePending(false);
    }
    updatePose();
    simulatedFlying = null;
    simulatedFlyingDisablePending = null;

    // misc
    if (ticks(SNEAKING) > 1) {
      lastTimeSneaking = System.currentTimeMillis();
    }
    if (physicsJumped) {
      lastTimeJumped = System.currentTimeMillis();
    }

  }

  @Override
  public long currentTick() {
    return currentTick;
  }

  public void queueTickAmbiguousUpdate(TickAmbiguousUpdate update) {
    tickAmbiguousUpdates.add(update);
  }

  public void queueVelocityUpdate(SetOrAddMotion update) {
    Lock lock = user.meta().connection().feedbackAndTeleportLock;
    lock.lock();
    try {
      pendingVelocityUpdates.removeIf(previous -> previous.expired(this));
      update.setSentBeforeTeleport(teleportSequence);
      pendingVelocityUpdates.add(update);
    } finally {
      lock.unlock();
    }
  }

  public Motion applyPendingVelocity(Motion baseMotion) {
    return applyPendingVelocity(baseMotion, -1);
  }

  // A retry already includes earlier velocity. Consume the queue so no update is applied twice.
  public Motion applyPendingVelocity(Motion baseMotion, long afterTeleportSequence) {
    SimulationEnvironment next = mutableView();
    next.setBaseMotion(baseMotion.copy());
    for (SetOrAddMotion update : pendingVelocityUpdates) {
      if (!update.expired(this) && update.sentBeforeTeleport() > afterTeleportSequence) {
        update.applyTo(next);
      }
      update.corrected();
    }
    pendingVelocityUpdates.clear();
    return next.mutableBaseMotionCopy();
  }

  public void discardPendingVelocity() {
    discardVelocityBeforeTeleport(Long.MAX_VALUE);
  }

  public void discardVelocityBeforeTeleport(long teleportSequence) {
    Lock lock = user.meta().connection().feedbackAndTeleportLock;
    lock.lock();
    try {
      pendingVelocityUpdates.removeIf(update -> {
        if (update.sentBeforeTeleport() > teleportSequence) {
          return false;
        }
        update.corrected();
        return true;
      });
    } finally {
      lock.unlock();
    }
  }

  @Override
  public List<TickAmbiguousUpdate> allTickAmbiguousUpdates() {
    return Collections.unmodifiableList(tickAmbiguousUpdates);
  }

  @Override
  public long activeSequence() {
    return activeSequence;
  }

  @Override
  public void setActiveSequence(long activeSequence) {
    this.activeSequence = activeSequence;
  }

  private final Lock currentSequenceLock = new ReentrantLock();

  public long newSequenceNumber() {
    try {
      currentSequenceLock.lock();
      currentSequence++;
      return currentSequence;
    } finally {
      currentSequenceLock.unlock();
    }
  }

  @Override
  public void setTreatThisFlyPacketAsMovePacket(boolean treatThisFlyPacketAsMovePacket) {
    this.treatThisFlyPacketAsMovePacket = treatThisFlyPacketAsMovePacket;
  }

  @Override
  public BlockPosition mainSupportingBlockPos() {
    return mainSupportingBlockPos;
  }

  @Override
  public void setMainSupportingBlockPos(BlockPosition mainSupportingBlockPos) {
    this.mainSupportingBlockPos = mainSupportingBlockPos;
  }

  @Override
  public boolean onGroundNoBlocks() {
    return onGroundNoBlocks;
  }

  @Override
  public void setOnGroundNoBlocks(boolean onGroundNoBlocks) {
    this.onGroundNoBlocks = onGroundNoBlocks;
  }

  @Override
  public Material collideMaterial() {
    return collideMaterial;
  }

  @Override
  public Material frictionMaterial() {
    return frictionMaterial;
  }

  @Override
  public Material previousCollideMaterial() {
    return previousCollideMaterial;
  }

  @Override
  public Material previousFrictionMaterial() {
    return previousFrictionMaterial;
  }

  @Override
  public void setCollideMaterial(Material collideMaterial) {
    this.collideMaterial = collideMaterial;
  }

  @Override
  public void setFrictionMaterial(Material frictionMaterial) {
    this.frictionMaterial = frictionMaterial;
  }

  @Override
  public void setPreviousCollideMaterial(Material previousCollideMaterial) {
    this.previousCollideMaterial = previousCollideMaterial;
  }

  @Override
  public void setPreviousFrictionMaterial(Material previousFrictionMaterial) {
    this.previousFrictionMaterial = previousFrictionMaterial;
  }

  public boolean isInVehicle() {
    return vehicle != null;
  }

  public boolean isInBoat() {
    return vehicle != null && vehicle.hasTypeData() && vehicle.typeData().isBoat();
  }

  public float vehicleYaw() {
    return vehicleRotation.yaw();
  }

  public Rotation vehicleRotation() {
    return vehicleRotation.copy();
  }

  private void setVehicleRotation(Rotation rotation) {
    vehicleRotation.setYaw(rotation.yaw());
    vehicleRotation.setPitch(rotation.pitch());
  }

  public Entity vehicle() {
    return vehicle;
  }

  public boolean isInRidingVehicle() {
    return vehicle != null && vehicleCanBeRidden;
  }

  public boolean isRiding(int entityId) {
    return vehicle != null && vehicle.entityId() == entityId;
  }

  public Entity ridingEntity() {
    return vehicle;
  }

  public Position verifiedPosition() {
    return verifiedPosition;
  }

  public double offsetMotionX() {
    return motionX;
  }

  public double offsetMotionY() {
    return motionY;
  }

  public double offsetMotionZ() {
    return motionZ;
  }

  @Override
  public List<PostTickSimulation> postTickMotionCandidates() {
    return Collections.unmodifiableList(postTickSimulations);
  }

  @Override
  public void setPostTickMotionCandidates(@NotNull List<PostTickSimulation> postTickSimulations) {
    this.postTickSimulations = new ArrayList<>(postTickSimulations);
  }

  @Override
  public PistonTick pistonTick() {
    return pistonTick;
  }

  @Override
  public List<PistonSlimeMovement> pistonSlimeMovements() {
    return pistonSlimeMovements.isEmpty()
      ? Collections.emptyList()
      : Collections.unmodifiableList(pistonSlimeMovements);
  }

  @Override
  public void setPistonSlimeMovements(@NotNull List<PistonSlimeMovement> pistonSlimeMovements) {
    this.pistonSlimeMovements = new ArrayList<>(pistonSlimeMovements);
  }

  @Override
  public Map<BlockPosition, ShulkerBox> shulkerBoxes() {
    return shulkerBoxes.isEmpty()
      ? Collections.emptyMap()
      : Collections.unmodifiableMap(shulkerBoxes);
  }

  @Override
  public void setShulkerBoxes(@NotNull Map<BlockPosition, ShulkerBox> shulkerBoxes) {
    this.shulkerBoxes = new LinkedHashMap<>(shulkerBoxes);
  }

  @Override
  public Motion mutableBaseMotionCopy() {
    return new Motion(baseMotionX, baseMotionY, baseMotionZ);
  }

  @Override
  public double baseMotionX() {
    return baseMotionX;
  }

  @Override
  public double baseMotionY() {
    return baseMotionY;
  }

  @Override
  public double baseMotionZ() {
    return baseMotionZ;
  }

  @Override
  public void setBaseMotion(Motion baseMotion) {
    this.baseMotionX = baseMotion.motionX();
    this.baseMotionY = baseMotion.motionY();
    this.baseMotionZ = baseMotion.motionZ();
  }

  @Override
  public void setBaseMotion(double baseMotionX, double baseMotionY, double baseMotionZ) {
    this.baseMotionX = baseMotionX;
    this.baseMotionY = baseMotionY;
    this.baseMotionZ = baseMotionZ;
  }

  @Override
  public boolean motionXReset() {
    return physicsResetMotionX;
  }

  @Override
  public void setMotionResetX(boolean reset) {
    physicsResetMotionX = reset;
  }

  @Override
  public boolean motionZReset() {
    return physicsResetMotionZ;
  }

  @Override
  public void setMotionResetZ(boolean reset) {
    physicsResetMotionZ = reset;
  }

  public Motion sentOffsetMotion() {
    return new Motion(motionX, motionY, motionZ);
  }

  public BoundingBox boundingBox() {
    return boundingBox;
  }

  public double resetMotion() {
    return resetMotion;
  }

  @Override
  public int fireworkRocketsPower() {
    return fireworkRocketsPower;
  }

  @Override
  public int activeFireworkRockets() {
    return clientAttachedFireworkRockets.size();
  }

  public boolean beginFireworkRocketAttachment(int entityId) {
    if (observedAttachedFireworkRockets.add(entityId)) {
      activeTick(FIREWORK_ROCKETS);
      return true;
    }
    return false;
  }

  public void confirmFireworkRocketAttachment(int entityId) {
    clientAttachedFireworkRockets.add(entityId);
  }

  public boolean beginFireworkRocketDetachment(int entityId) {
    return observedAttachedFireworkRockets.remove(entityId);
  }

  public void confirmFireworkRocketDetachment(int entityId) {
    clientAttachedFireworkRockets.remove(entityId);
  }

  public void restoreRecordedFireworkState(int fireworkRocketsPower, int activeFireworkRockets) {
    this.fireworkRocketsPower = fireworkRocketsPower;
    observedAttachedFireworkRockets.clear();
    clientAttachedFireworkRockets.clear();
    for (int index = 0; index < activeFireworkRockets; index++) {
      int syntheticEntityId = Integer.MIN_VALUE + index;
      observedAttachedFireworkRockets.add(syntheticEntityId);
      clientAttachedFireworkRockets.add(syntheticEntityId);
    }
  }

  /** Restores combat and item-use timing inputs that are consumed directly by movement search. */
  public void restoreRecordedCombatState(
    int reduceTicks,
    int attackReduceTicksPast,
    int entityUseTicksPast
  ) {
    this.reduceTicks = reduceTicks;
    setPast(ATTACK_REDUCE, attackReduceTicksPast);
    setPast(ENTITY_USE, entityUseTicksPast);
  }

  @Override
  public int shulkerXToleranceRemaining() {
    return shulkerXToleranceRemaining;
  }

  @Override
  public int shulkerYToleranceRemaining() {
    return shulkerYToleranceRemaining;
  }

  @Override
  public int shulkerZToleranceRemaining() {
    return shulkerZToleranceRemaining;
  }

  @Override
  public int lowestShulkerY() {
    return lowestShulkerY;
  }

  @Override
  public int highestShulkerY() {
    return highestShulkerY;
  }

  @Override
  public int pistonMotionToleranceRemaining() {
    return pistonMotionToleranceRemaining;
  }

  @Override
  public double pistonVerticalAllowance() {
    return pistonVerticalAllowance;
  }

  @Override
  public double pistonHorizontalAllowance() {
    return pistonHorizontalAllowance;
  }

  @Override
  public BoundingBox pistonCollisionArea() {
    return pistonCollisionArea;
  }

  @Override
  public boolean physicsUnpredictableVelocityExpected() {
    return physicsUnpredictableVelocityExpected;
  }

  @Override
  public boolean enforceBoatStep() {
    return enforceBoatStep;
  }

  @Override
  public void setEnforceBoatStep(boolean enforceBoatStep) {
    this.enforceBoatStep = enforceBoatStep;
  }

  @Override
  public BoatSimulator.Status boatStatus() {
    return boatStatus;
  }

  @Override
  public void setBoatStatus(BoatSimulator.Status boatStatus) {
    this.boatStatus = boatStatus;
  }

  @Override
  public BoatSimulator.Status previousBoatStatus() {
    return previousBoatStatus;
  }

  @Override
  public void setPreviousBoatStatus(BoatSimulator.Status previousBoatStatus) {
    this.previousBoatStatus = previousBoatStatus;
  }

  @Override
  public float boatGlide() {
    return boatGlide;
  }

  @Override
  public void setBoatGlide(float boatGlide) {
    this.boatGlide = boatGlide;
  }

  @Override
  public double boatWaterLevel() {
    return waterLevel;
  }

  @Override
  public void setBoatWaterLevel(double boatWaterLevel) {
    this.waterLevel = boatWaterLevel;
  }

  @Override
  public int physicsPacketRelinkFlyVL() {
    return physicsPacketRelinkFlyVL;
  }

  @Override
  public void setPhysicsPacketRelinkFlyVL(int physicsPacketRelinkFlyVL) {
    this.physicsPacketRelinkFlyVL = physicsPacketRelinkFlyVL;
  }

  @Override
  public boolean lastSneaking() {
    return lastSneaking;
  }

  @Override
  public boolean currentlyInBlock() {
    return currentlyInBlock;
  }

  @Override
  public int highestLocalRiptideLevel() {
    return highestLocalRiptideLevel;
  }

  @Override
  public boolean onGroundWithRiptide() {
    return onGroundWithRiptide;
  }

  @Override
  public MountInterpolation mountInterpolation() {
    return mountInterpolation;
  }

  @Override
  public void setMountInterpolation(MountInterpolation interpolation) {
    this.mountInterpolation = interpolation;
  }

  @Override
  public RiptideSpin riptideSpin() {
    return riptideSpin;
  }

  @Override
  public void setRiptideSpin(RiptideSpin spin) {
    this.riptideSpin = spin;
  }

  public double jumpMotion() {
    return jumpMotion;
  }

  @Override
  public void setJumpMotion(double jumpMotion) {
    this.jumpMotion = jumpMotion;
  }

  @Override
  public boolean isJumping() {
    return physicsJumped;
  }

  @Override
  public double gravity() {
    return gravity;
  }

  @Override
  public boolean isSneaking() {
    return sneaking;
  }

  @Override
  public void setSneaking(boolean sneaking) {
    this.sneaking = sneaking;
  }

  @Override
  public boolean isSprinting() {
    return sprinting;
  }

  @Override
  public boolean lastSprinting() {
    return lastSprinting;
  }

  @Override
  public void setLastSprinting(boolean lastSprinting) {
    this.lastSprinting = lastSprinting;
  }

  @Override
  public boolean isSwimming() {
    return swimming;
  }

  @Override
  public void setSwimming(boolean swimming) {
    this.swimming = swimming;
  }

  @Override
  public boolean flying() {
    return simulatedFlying != null ? simulatedFlying : user.meta().abilities().flying();
  }

  @Override
  public void setFlying(boolean flying) {
    simulatedFlying = flying;
  }

  @Override
  public boolean flyingDisablePending() {
    return simulatedFlyingDisablePending != null
      ? simulatedFlyingDisablePending
      : user.meta().abilities().disabledFlying;
  }

  @Override
  public void setFlyingDisablePending(boolean pending) {
    simulatedFlyingDisablePending = pending;
  }

  @Override
  public boolean legacyItemUseSlotSwitchPending() {
    return legacyItemUseSlotSwitchPending;
  }

  @Override
  public void setLegacyItemUseSlotSwitchPending(boolean pending) {
    legacyItemUseSlotSwitchPending = pending;
  }

  @Override
  public boolean legacyItemUseReleaseUncertain() {
    return legacyItemUseReleaseUncertain;
  }

  @Override
  public void setLegacyItemUseReleaseUncertain(boolean uncertain) {
    legacyItemUseReleaseUncertain = uncertain;
  }

  @Override
  public boolean legacyItemUseForcedReleaseApplied() {
    return legacyItemUseForcedReleaseApplied;
  }

  @Override
  public void setLegacyItemUseForcedReleaseApplied(boolean applied) {
    legacyItemUseForcedReleaseApplied = applied;
  }

  @Override
  public boolean isSleeping() {
    return sleepingBedPosition != null;
  }

  @Override
  public void setSleeping(boolean sleeping) {
    if (!sleeping) {
      sleepingBedPosition = null;
    }
  }

  @Override
  public boolean hasSprintSpeed() {
    return hasSprintSpeed;
  }

  @Override
  public boolean inWater() {
    return inWater;
  }

  @Override
  public void setInWater(boolean inWater) {
    this.inWater = inWater;
    if (inWater) {
      artificialFallDistance = 0;
    }
  }

  @Deprecated
  public float aiMoveSpeed() {
    return (float) aiMoveSpeed;
  }

  public float aiMoveSpeed(boolean sprinting) {
    if (sprinting) {
      return (float) AbilityMetadata.clampMovementSpeed(aiMoveSpeed * (1.0D + SPRINTING_MODIFIER.amount()));
    }
    return (float) aiMoveSpeed;
  }

  public float rawJumpMovementFactor() {
    return rawJumpMovementFactor;
  }

  @Deprecated
  // Override on vehicle movement
  public void setRawJumpMovementFactor(float rawJumpMovementFactor) {
    this.rawJumpMovementFactor = rawJumpMovementFactor;
  }

  @Override
  public Simulator simulator() {
    return simulator;
  }

  @Override
  public void setSimulator(Simulator simulator) {
    this.simulator = simulator;
  }

  @Override
  public Pose pose() {
    return pose;
  }

  @Override
  public User user() {
    return user;
  }

  @Override
  public double positionX() {
    return positionX;
  }

  @Override
  public double positionY() {
    return positionY;
  }

  @Override
  public double positionZ() {
    return positionZ;
  }

  @Override
  public double verifiedLastPositionX() {
    return verifiedLastPositionX;
  }

  @Override
  public double verifiedLastPositionY() {
    return verifiedLastPositionY;
  }

  @Override
  public double verifiedLastPositionZ() {
    return verifiedLastPositionZ;
  }

  @Override
  public void setVerifiedLastPosition(Position position, String reason) {
    this.verifiedLastPositionX = position.getX();
    this.verifiedLastPositionY = position.getY();
    this.verifiedLastPositionZ = position.getZ();
    this.verifiedPositionOrigin = reason;
  }

  @Override
  public Position lastReportedPosition() {
    return lastReportedPosition;
  }

  @Override
  public double lastPositionX() {
    return lastPositionX;
  }

  @Override
  public double lastPositionY() {
    return lastPositionY;
  }

  @Override
  public double lastPositionZ() {
    return lastPositionZ;
  }

  @Override
  public void setLastPosition(Position position) {
    this.lastPositionX = position.getX();
    this.lastPositionY = position.getY();
    this.lastPositionZ = position.getZ();
  }

  @Override
  public void setLastPosition(double x, double y, double z) {
    this.lastPositionX = x;
    this.lastPositionY = y;
    this.lastPositionZ = z;
  }

  @Override
  public boolean sprintingAllowed() {
    return sprintingAllowed;
  }

  @Override
  public boolean shouldHaveFallFlyingPose() {
    return gliding;
  }

  @Override
  public boolean isAutoSpinAttack() {
    return autoSpinAttack;
  }

  public float friction(boolean sprinting) {
    return resolveFriction(user, this, sprinting, verifiedLastPositionX, verifiedLastPositionY, verifiedLastPositionZ);
  }

  @Override
  public double stepHeight() {
    return stepHeight;
  }

  @Override
  public void setStepHeight(float stepHeight) {
    this.stepHeight = stepHeight;
  }

  public float frictionMultiplier() {
    return frictionMultiplier;
  }

  public Rotation rotation() {
    return new Rotation(rotationYaw, rotationPitch);
  }

  @Override
  public float rotationYaw() {
    return rotationYaw;
  }

  public float yawSine() {
    return yawSine;
  }

  public float yawCosine() {
    return yawCosine;
  }

  @Override
  public float rotationPitch() {
    return rotationPitch;
  }

  public Rotation lastRotation() {
    return new Rotation(lastRotationYaw, lastRotationPitch);
  }

  public float lastRotationYaw() {
    return lastRotationYaw;
  }

  public float lastRotationPitch() {
    return lastRotationPitch;
  }

  @Override
  public void setLastRotation(float lastRotationYaw, float lastRotationPitch) {
    this.lastRotationYaw = lastRotationYaw;
    this.lastRotationPitch = lastRotationPitch;
  }

  @Override
  public RawVector3d lookVector() {
    return lookVector;
  }

  public double frictionPosSubtraction() {
    return frictionPosSubtraction;
  }

  @Nullable
  public RawVector3d motionMultiplier() {
    return motionMultiplier;
  }

  public void setBoundingBox(BoundingBox entityBoundingBox) {
    if (!boundingBoxSetup) {
      setupDefaults();
    }
    this.boundingBox = entityBoundingBox;
  }

  @Override
  public void setMotionMultiplier(RawVector3d motionMultiplier) {
    this.artificialFallDistance = 0f;
    this.motionMultiplier = motionMultiplier;
  }

  public void resetMotionMultiplier() {
    this.motionMultiplier = null;
  }

  @Override
  public @NotNull WorldBorder border() {
    return worldBorder;
  }

  @Override
  public void setWorldBorder(@NotNull WorldBorder worldBorder) {
	  this.worldBorder = worldBorder;
  }

  public void setVerifiedPosition(Position verifiedPosition) {
    this.verifiedPosition = Position.of(verifiedPosition);
  }

  public double estimatedAttachMovement() {
    if (ticksPast(VEHICLE_ATTACHMENT) > 1) {
      return 0;
    }
    return attachMoveDistance * 1.25;
  }

  public void syncPassengerVehiclePosition(Position position) {
    setPosition(position.getX(), position.getY(), position.getZ());
    recordRiderPosition(null);
    resetPositionReport();
    setVerifiedLastPosition(position, "Vehicle passenger");
    setVerifiedPosition(position);
    setBaseMotion(0, 0, 0);
    clearPostTickMotionCandidates();
  }

  public void applyTeleportMovement(PositionMoveRotation target, @Nullable Boolean onGround) {
    mountInterpolation = null;
    expectedMountTeleportEcho = null;
    double distance = MathHelper.resolveHorizontalDistance(
      verifiedLastPositionX, verifiedLastPositionZ, target.position().getX(), target.position().getZ()
    );
    target.applyPositionAndMotionTo(this);
    resetPositionReport();
    activeTick(TELEPORT);
    if (distance > 20) {
      activeTick(LONG_TELEPORT);
    }
    if (onGround != null) {
      this.onGround = onGround;
      setLastOnGround(onGround);
    }
  }

  public void beginMountTeleport(PositionMoveRotation target, boolean onGround) {
    Position reported = verifiedLastPosition();
    MountInterpolation path = mountInterpolation;
    boolean sameRotation = vehicleRotation.equals(target.rotation());
    applyTeleportMovement(target, onGround);
    setVehicleRotation(target.rotation());
    setVerifiedPosition(target.position());
    if (reported.distanceSquared(target.position()) > 4096.0D) {
      expectedMountTeleportEcho = target.position();
    } else {
      mountInterpolation = path == null ? MountInterpolation.start(reported, target.position())
        : path.redirect(target.position(), sameRotation, user.protocolVersion());
    }
  }

  public void beginBoatTeleport(PositionMoveRotation target, boolean onGround) {
    applyTeleportMovement(target, onGround);
    // The boat turns independently of the driver's view.
    setVehicleRotation(target.rotation());
    setVerifiedPosition(target.position());
    expectedBoatTeleportEcho = target.position();
  }

  public void endBoatTeleport() {
    expectedBoatTeleportEcho = null;
  }

  public boolean consumeMountTeleportEcho(Position position) {
    Position expected = expectedMountTeleportEcho;
    expectedMountTeleportEcho = null;
    return expected != null && expected.equals(position);
  }

  // A snap can echo its destination once, before the next driving tick.
  public boolean consumeBoatTeleportEcho(Position position) {
    if (expectedBoatTeleportEcho == null) {
	    return false;
    }
    boolean matches = expectedBoatTeleportEcho.equals(position);
    endBoatTeleport();
    return matches;
  }

  private void changeVehicle(@Nullable Entity vehicle) {
    if (this.vehicle != vehicle) {
      Lock lock = user.meta().connection().feedbackAndTeleportLock;
      lock.lock();
      try {
        // VEHICLE_MOVE has no entity ID. Never carry a correction across a mount change.
        Teleport first = pendingTeleports.get().peekFirst();
        if (first != null && first.isVehicleCorrection()) {
          pendingTeleports.get().removeFirst();
          if (recoveryFinalTeleportSequence == first.uniqueId()) {
	          inRecovery = false;
          }
        }
        finishScheduledCorrection(recoveryGeneration);
        if (this.vehicle == null || vehicle == null || this.vehicle.entityId() != vehicle.entityId()) {
          resetPositionReport();
          mountInterpolation = null;
          expectedMountTeleportEcho = null;
          if (mount() != null) {
            mount().resetControl();
          }
          receivedMountMove = false;
          steeringStrength = 0.0F;
          boatInput = Input.none();
          legacyVehicleKeyInput = false;
          legacyVehicleForwardKey = 0;
          legacyVehicleStrafeKey = 0;
          clientPressedJump = false;
        }
        this.vehicle = vehicle;
        setSimulator(vehicle != null && !vehicle.hasTypeData() ? Simulators.PLAYER : Simulators.selectFor(this));
        setPose(pose);
      } finally {
        lock.unlock();
      }
    }
    vehicleRotation.setYaw(0);
    vehicleRotation.setPitch(0);
    endBoatTeleport();
    expectedPassengerPosition = null;
    riderPosition = lastRiderPosition = null;
  }

  public void synchronizeGameTime(long gameTime) {
    gameTimeOffset = gameTime - currentTick;
    if (vehicle instanceof CamelEntity) {
      ((CamelEntity) vehicle).setGameTime(gameTime);
    }
  }

  public void updateMountDriver(boolean firstPassenger) {
    Mountable mount = mount();
    if (mount == null || !MountInterpolation.supported(user.protocolVersion())) {
      return;
    }
    mount.resetControl();
    mountInterpolation = null;
    expectedMountTeleportEcho = null;
    if (firstPassenger && controlsMount()) {
      if (mount instanceof CamelEntity && gameTimeOffset != Long.MIN_VALUE) {
        ((CamelEntity) mount).setGameTime(currentTick + gameTimeOffset);
      }
      MountInterpolation path = mount.boardingInterpolation();
      if (path != null) {
        mountInterpolation = path;
        new PositionMoveRotation(path.target(), mount.boardingMotion(), vehicle.rotation()).applyPositionAndMotionTo(this);
        onGround = lastOnGround = mount.boardingOnGround();
        setVehicleRotation(vehicle.rotation());
      }
    }
  }

  public void setVehicle(Entity ridingEntity) {
    activeTick(VEHICLE_ATTACHMENT);
    this.invalidVehiclePositionTicks = 0;
    this.attachMoveDistance = ridingEntity.distanceTo(lastPosition());
    changeVehicle(ridingEntity);

    String entityName = ridingEntity.entityName();
    List<String> rideableVehicleNames = Arrays.asList("Boat", "Minecart", "Pig", "Horse", "Camel", "Llama");
    this.vehicleCanBeRidden = ridingEntity instanceof Mountable
      || rideableVehicleNames.stream().anyMatch(s -> entityName.toLowerCase().contains(s.toLowerCase()));

    if (IntaveControl.DEBUG_MOUNTING) {
      user.sendMessage(ChatColor.RED + "Mounting " + ridingEntity.entityName() + " " + MathHelper.formatDouble(attachMoveDistance, 4) + " blocks away");
    }

    if (user.receives(MessageChannel.DEBUG_MOUNTS)) {
      user.sendMessage(IntavePlugin.prefix() + "Mounting " + ridingEntity.entityName() + " " + MathHelper.formatDouble(attachMoveDistance, 4) + " blocks away");
    }
  }

  public void restoreRecordedVehicle(@Nullable Entity ridingEntity) {
    changeVehicle(ridingEntity);
    if (ridingEntity == null || !ridingEntity.hasTypeData()) {
      this.vehicleCanBeRidden = false;
      return;
    }
    String entityName = ridingEntity.entityName().toLowerCase(Locale.ROOT);
    this.vehicleCanBeRidden = ridingEntity instanceof Mountable || Arrays.asList(
      "boat", "minecart", "pig", "horse", "camel", "llama"
    ).stream().anyMatch(entityName::contains);
  }

  public void dismountRidingEntity() {
    dismountRidingEntity("Non reason specified");
  }

  public void dismountRidingEntity(String reason) {
    dismountRidingEntity(reason, true);
  }

  public void dismountRidingEntity(String reason, boolean positionReset) {
    if (!isInVehicle()) {
      return;
    }
    if (IntaveControl.DEBUG_MOUNTING) {
      user.sendMessage(ChatColor.RED + "Dismounting " + vehicle.entityName() + " " + reason);
      System.out.println("Dismounting " + vehicle.entityName() + " " + reason);
      Thread.dumpStack();
    }
    setVerifiedPosition(Position.of(player.getLocation()));
    if (positionReset) {
      int vehicleId = vehicle.entityId();
      Synchronizer.synchronize(user, () -> resetPositionAfterDismount(reason, vehicleId));
    }
    if (user.receives(MessageChannel.DEBUG_MOUNTS)) {
      user.sendMessage(IntavePlugin.prefix() + "Unmounting " + vehicle.entityName() + " for " + reason.toLowerCase() + " " + (positionReset ? "(with position reset)" : ""));
    }
    activeTick(VEHICLE_DETACHMENT);
    changeVehicle(null);
  }

  private void resetPositionAfterDismount(String reason, int vehicleId) {
    if (inRecovery || !pendingTeleports.get().isEmpty()) {
	    return;
    }
    Location target = player.getLocation();
    if (Tasks.isFoliaServer()) {
      // Folia rejects an async teleport while the player is still a passenger.
      org.bukkit.entity.Entity mount = player.getVehicle();
      if (mount != null) {
        if (mount.getEntityId() != vehicleId) {
	        return;
        }
        player.leaveVehicle();
      }
    }
    PacketLogging logging = Modules.tracker().packetLogging();
    logging.logSystemMessage(user, () -> "TELEPORT ACTION source=VEHICLE_DISMOUNT reason=" + reason + " target=" + target);
    if (user.receives(MessageChannel.DEBUG_TELEPORT)) {
      user.sendMessage(IntavePlugin.prefix() + "Requesting teleport to " + target.getBlockX() + " " + target.getBlockY()
        + " " + target.getBlockZ() + " because " + ChatColor.RED + "you dismounted a vehicle");
    }
    Tasks.teleportOnEntityRegion(player, target).whenComplete((accepted, failure) -> {
      if (failure != null) {
        IntaveLogger.logger().error("Vehicle dismount teleport failed", failure);
        return;
      }
      logging.logSystemMessage(user, () -> "TELEPORT ACTION RESULT source=VEHICLE_DISMOUNT accepted=" + accepted);
    });
  }

  @Override
  public void setPushedByEntity(boolean pushedByEntity) {
    this.pushedByEntity = pushedByEntity;
  }

  @Override
  public boolean pushedByEntity() {
    return pushedByEntity;
  }

  private final SimulationEnvironment unmodifiableView = SimulationEnvironment.super.immutableView();

  @Override
  public SimulationEnvironment immutableView() {
    return unmodifiableView;
  }

  public void recordTeleportDuringFlightRevocation() {
    criticalFlyingDisallowWasTeleported = criticalFlyingDisallowStacks == 1;
  }

  /** Only native outgoing teleports reset the server's acknowledgement state; Intave retries do not. */
  public void expectServerTeleport(OptionalInt id) {
    Lock lock = user.meta().connection().feedbackAndTeleportLock;
    lock.lock();
    try {
      serverTeleportId = id;
      serverTeleportAcknowledged = false;
      lateServerTeleportPosition = null;
    } finally {
      lock.unlock();
    }
  }

  public void beginMovementPacket() {
    ignoredMove = null;
    ignoredMovement = null;
    if (user.protocolVersion() < VER_1_21_11) {
	    worldBorder.sampleTime();
    }
    movementReceivedAt = System.currentTimeMillis();
    movementWithheldForTeleport = false;
  }

  @Nullable
  public IgnoredMovement ignoredMovement(PlayerMovement packet) {
    return ignoredMove == packet ? ignoredMovement : null;
  }

  public long movementReceivedAt() {
    return movementReceivedAt;
  }

  public void ignoreMovement(PlayerMovement packet, IgnoredMovement reason) {
    ignoredMove = packet;
    ignoredMovement = reason;
  }

  public boolean ignoresMovement(OncePerTick packet) {
    return ignoredMove == packet;
  }

  public boolean countsAsClientTick(OncePerTick packet) {
    return !ignoresMovement(packet) && packet.countsAsClientTick(user.protocolVersion());
  }

  public boolean ticksTrackedEntities(OncePerTick packet) {
    return countsAsClientTick(packet) && (user.protocolVersion() >= VER_26_3 || ticksPast(TELEPORT) != 0);
  }

  public boolean isRiderLook(PlayerMovement move) {
    return isInVehicle() && !move.isVehicleMove() && move.hasRotation() && !move.hasPosition();
  }

  public void noteItemUseFacing(Rotation rotation) {
    itemUseFacing = rotation;
  }

  public Rotation interactionFacing() {
    return itemUseFacing == null ? rotation() : itemUseFacing;
  }

  public void resetPositionReport() {
    lastReportedPosition = position();
    reportedWebContact = null;
  }

  public void recordTickMovement(boolean position, boolean rotation) {
    tickHadMovement = true;
    if (position) {
      lastReportedPosition = position();
      // The reported displacement has resolved any optional attack slowdown preceding this move.
      tickAmbiguousUpdates.removeIf(update -> update instanceof Reduce && update.canBeSkipped());
    }
    if (!inWeb || !user.meta().protocol().flyingPacketsCausePositionUncertainty()) {
      reportedWebContact = null;
    } else if (position) {
      reportedWebContact = new LegacyWebContact(this);
    } else if (reportedWebContact != null) {
      reportedWebContact.omitPosition();
    }
    tickHadPosition |= position;
    tickHadRotation |= rotation;
  }

  public boolean controlsMount() {
    Mountable mount = mount();
    return mount != null && user.meta().connection().isFirstPassenger(vehicle.entityId(), user.entityId())
      && mount.canSteer(user.meta().inventory().playerInventory());
  }

  public boolean canValidateMount() {
    return user.meta().protocol().supportsMountValidation() && !legacyVehicleKeyInput
      && receivedMountMove && controlsMount() && mount().hasStableControl() && mountInterpolation == null
      && !inRecovery && pendingTeleports.get().isEmpty()
      && ticksPast(TELEPORT) > 3 && !gliding && ticksPast(ELYTRA_FLYING) > 3
      && pistonTick == PistonTick.EMPTY && shulkerBoxes.isEmpty()
      && shulkerXToleranceRemaining == 0 && shulkerYToleranceRemaining == 0 && shulkerZToleranceRemaining == 0;
  }

  public Input mountInput() {
    return mountInput;
  }

  public float mountKeyStrength() {
    return mountKeyStrength;
  }

  public void steerMount(float strafe, float forward) {
    legacyVehicleKeyInput = true;
    legacyVehicleForwardKey = (int) Math.signum(forward);
    legacyVehicleStrafeKey = (int) Math.signum(strafe);
    steeringStrength = Math.min(0.98F, Math.max(Math.abs(forward), Math.abs(strafe)));
  }

  public boolean hasSilentMotionReset() {
    if (tickHadMovement || tickAmbiguousUpdates.size() != 1 || isInVehicle() || inRecovery || isSleeping()
      || movementCheckFailed || inRespawnScreen || !pendingTeleports.get().isEmpty()) {
      return false;
    }
    TickAmbiguousUpdate update = tickAmbiguousUpdates.get(0);
    return update instanceof SetOrAddMotion && ((SetOrAddMotion) update).resetsPlayerMotion()
      && update.possible(this) && update.constraint().notAfter() == currentTick;
  }

  public void completeClientTick() {
    if (mount() != null && user.meta().protocol().sendsClientTickEnd()) {
      expectedMountTeleportEcho = null;
      if (!receivedMountMove || !controlsMount()) {
        mountInterpolation = null;
        mount().resetControl();
      }
      receivedMountMove = false;
    }
    // AbstractHorse travels before LocalPlayer reads the next input. On legacy clients LOOK ends the previous tick.
    if (mount() != null && legacyVehicleKeyInput) {
      mountInput = Input.none().withKeysSetTo(legacyVehicleForwardKey, legacyVehicleStrafeKey, false, false, false);
      mountKeyStrength = steeringStrength > 0.0F ? steeringStrength : 0.98F;
    } else {
      mountInput = input;
      mountKeyStrength = 0.98F;
    }
    steeringStrength = 0.0F;
    // The client ticks the boat before LocalPlayer.rideTick supplies the next paddle input.
    if (simulator == Simulators.BOAT) {
      boatInput = tickHadPosition ? input : Input.none();
    }
    if (pistonTick != PistonTick.EMPTY && user.meta().protocol().sendsClientTickEnd()) {
      pistonTick.finish(this, simulatedPistonTick == pistonTick);
    }
    simulatedPistonTick = null;
    tickComplete(tickHadPosition, tickHadRotation, true);
    tickHadMovement = false;
    tickHadPosition = false;
    tickHadRotation = false;
  }

  public void finishMovementPacket() {
    invalidMovement = false;
    dropPostTickMotionProcessing = false;
    movementWithheldForTeleport = false;
  }

  public boolean matchesItemUsePosition(Position position) {
    return position.distance(verifiedLastPosition()) < 0.00001;
  }

  public void rememberLateServerTeleport(Teleport teleport, Position destination) {
    if (!serverTeleportAcknowledged && serverTeleportId.isPresent() && serverTeleportId.equals(teleport.id())) {
      lateServerTeleportPosition = destination.immutable();
    }
  }

  public boolean acknowledgeLateServerTeleport(int id, Position position) {
    return lateServerTeleportPosition != null && serverTeleportId.isPresent() && serverTeleportId.getAsInt() == id
      && lateServerTeleportPosition.isWithin(position, Teleport.CONFIRMATION_TOLERANCE)
      && acknowledgeServerTeleport(id);
  }

  /** Returns whether this acknowledgement may still be forwarded to the native server. */
  public boolean acknowledgeServerTeleport(int id) {
    Lock lock = user.meta().connection().feedbackAndTeleportLock;
    lock.lock();
    try {
      if (serverTeleportId.isPresent() && serverTeleportId.getAsInt() == id) {
        if (serverTeleportAcknowledged) {
	        return false;
        }
        serverTeleportAcknowledged = true;
        lateServerTeleportPosition = null;
        return true;
      }
      // Intave-initiated teleports use negative IDs and are hidden from the server.
      return id >= 0;
    } finally {
      lock.unlock();
    }
  }

  public long beginRecovery() {
    Lock lock = user.meta().connection().feedbackAndTeleportLock;
    lock.lock();
    try {
      if (inRecovery) {
        return -1;
      }
      inRecovery = true;
      dropPostTickMotionProcessing = true;
      recoveryFinalTeleportSequence = Long.MAX_VALUE;
      return ++recoveryGeneration;
    } finally {
      lock.unlock();
    }
  }

  public void recoverPendingTeleport() {
    Lock lock = user.meta().connection().feedbackAndTeleportLock;
    lock.lock();
    try {
      Teleport latest = pendingTeleports.get().peekLast();
      if (!invalidMovement || inRecovery || latest == null) {
	      return;
      }
      beginRecovery();
      recoveryFinalTeleportSequence = latest.uniqueId();
    } finally {
      lock.unlock();
    }
  }

  public boolean isCorrectionQueued(long generation) {
    Lock lock = user.meta().connection().feedbackAndTeleportLock;
    lock.lock();
    try {
      return inRecovery && recoveryGeneration == generation &&
        recoveryFinalTeleportSequence == Long.MAX_VALUE;
    } finally {
      lock.unlock();
    }
  }

  public void finishScheduledCorrection(long generation) {
    Lock lock = user.meta().connection().feedbackAndTeleportLock;
    lock.lock();
    try {
      // A dispatched teleport owns recovery until confirmation. Otherwise the queued work is finished.
      if (isCorrectionQueued(generation)) {
        inRecovery = false;
      }
    } finally {
      lock.unlock();
    }
  }

  public void replaceRecoveryWithExternalTeleport() {
    Lock lock = user.meta().connection().feedbackAndTeleportLock;
    lock.lock();
    try {
      if (inRecovery) {
        recoveryFinalTeleportSequence = teleportSequence;
      }
    } finally {
      lock.unlock();
    }
  }

  // Called for the queue head while holding the feedback and teleport lock.
  public void completePendingTeleport() {
    Teleport teleport = pendingTeleports.get().removeFirst();
    teleport.accept();
    completeRecovery(teleport);
  }

  public boolean completeRecovery(Teleport teleport) {
    Lock lock = user.meta().connection().feedbackAndTeleportLock;
    lock.lock();
    try {
      if (!inRecovery || !teleport.wasAccepted()
        || teleport.uniqueId() != recoveryFinalTeleportSequence
        || !pendingTeleports.get().isEmpty()) {
        return false;
      }
      inRecovery = false;
      recoveryFinalTeleportSequence = Long.MAX_VALUE;
      return true;
    } finally {
      lock.unlock();
    }
  }

  /** Called under the feedback and teleport lock when the packet is dispatched. */
  public void trackTeleport(Teleport teleport) {
    pendingTeleports.get().add(teleport);
    teleportResendCountdown = TELEPORT_RESEND_TIMEOUT_TICKS;
    if (inRecovery) {
      recoveryFinalTeleportSequence = teleport.uniqueId();
    }
  }

  /** A dispatched retry replaces the outstanding chain. */
  public void replacePendingTeleports(Teleport teleport) {
    pendingTeleports.get().clear();
    trackTeleport(teleport);
  }
}

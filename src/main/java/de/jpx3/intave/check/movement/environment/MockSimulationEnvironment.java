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

package de.jpx3.intave.check.movement.environment;

import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.tick.ShulkerBox;
import de.jpx3.intave.block.tick.piston.PistonSlimeMovement;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.config.MovementConfiguration;
import de.jpx3.intave.check.movement.simulator.BoatStatus;
import de.jpx3.intave.check.movement.simulator.Simulation;
import de.jpx3.intave.check.movement.simulator.Simulator;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.check.movement.update.TickAmbiguousUpdate;
import de.jpx3.intave.module.tracker.entity.MountInterpolation;
import de.jpx3.intave.player.collider.complex.SimulationResult;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.border.WorldBorder;
import org.jetbrains.annotations.NotNull;

import java.util.*;

import static de.jpx3.intave.share.ClientMath.cos;
import static de.jpx3.intave.share.ClientMath.sin;

@Deprecated
public final class MockSimulationEnvironment implements SimulationEnvironment {
  private double positionX, positionY, positionZ;
  private double verifiedPositionX, verifiedPositionY, verifiedPositionZ;
  private double lastPositionX, lastPositionY, lastPositionZ;
  private double motionX, motionY, motionZ;
  private double baseMotionX, baseMotionY, baseMotionZ;
  private List<PostTickSimulation> postTickSimulations = Collections.emptyList();
  private List<PistonSlimeMovement> pistonSlimeMovements = Collections.emptyList();
  private final List<TickAmbiguousUpdate> tickAmbiguousUpdates = new ArrayList<>();
  private Map<BlockPosition, ShulkerBox> shulkerBoxes = Collections.emptyMap();
  private double jumpHeight;
  private float height = 1.8F;
  private float width = 0.6F;
  private float yaw, pitch;
  private float lastYaw, lastPitch;
  private float resetMotion = 0.05F;
  private float aiMovementSpeed;
  private float friction = 0.91F;
  private float gravity = 0.08F;
  private float stepHeight = 0.6F;
  private boolean inWater, inLava, eyesInWater;
  private double lavaDepth;
  private boolean sprinting, sneaking, swimming;
  private Boolean flying, flyingDisablePending;
  private boolean legacyItemUseSlotSwitchPending;
  private boolean legacyItemUseReleaseUncertain;
  private boolean legacyItemUseForcedReleaseApplied;
  private boolean lastSprinting, lastSneaking;
  private boolean collidedHorizontally, collidedVertically;
  private boolean motionXReset, motionZReset;
  private boolean enforceBoatStep;
  private BoatStatus boatStatus = BoatStatus.ON_LAND;
  private BoatStatus previousBoatStatus = BoatStatus.ON_LAND;
  private float boatGlide;
  private double boatWaterLevel;
  private int physicsPacketRelinkFlyVL;
	private long currentTick, activeSequence;
	private final float frictionPosSubtraction = 1;
  private double fallDistance;
  private boolean inWeb;
  private boolean onGround;
  private MountInterpolation mountInterpolation;
  private RiptideSpin riptideSpin;
  private Pose pose = Pose.STANDING;
  private boolean autoSpinAttack;
  private boolean lastOnGround;
  private WorldBorder worldBorder = WorldBorder.createDefault();

  private Fluid interactingFluid;
  private BoundingBox boundingBox = BoundingBox.fromBounds(0, 0, 0, 0, 0, 0);

  private RawVector3d motionMultiplier;

  private final Map<MoveMetric, Integer> activeTracker = new EnumMap<>(MoveMetric.class);
  private final Map<MoveMetric, Integer> pastTracker = new EnumMap<>(MoveMetric.class);

  {
    for (MoveMetric value : MoveMetric.values()) {
      activeTracker.put(value, value.activeDefault());
      pastTracker.put(value, value.pastDefault());
    }
  }

  private final User user;

  public MockSimulationEnvironment(User user) {
    this.user = user;
  }

  public MockSimulationEnvironment() {
    this.user = null;
  }

  public void copyPositionToLastPosition() {
    lastPositionX = positionX;
    lastPositionY = positionY;
    lastPositionZ = positionZ;
  }

  public void copyPositionToVerifiedPosition() {
    verifiedPositionX = positionX;
    verifiedPositionY = positionY;
    verifiedPositionZ = positionZ;
  }

  public void setPositionX(double positionX) {
    this.positionX = positionX;
  }

  public void setPositionY(double positionY) {
    this.positionY = positionY;
  }

  public void setPositionZ(double positionZ) {
    this.positionZ = positionZ;
  }

  public void setVerifiedPositionX(double verifiedPositionX) {
    this.verifiedPositionX = verifiedPositionX;
  }

  public void setVerifiedPositionY(double verifiedPositionY) {
    this.verifiedPositionY = verifiedPositionY;
  }

  public void setVerifiedPositionZ(double verifiedPositionZ) {
    this.verifiedPositionZ = verifiedPositionZ;
  }

  public void setLastPositionX(double lastPositionX) {
    this.lastPositionX = lastPositionX;
  }

  public void setLastPositionY(double lastPositionY) {
    this.lastPositionY = lastPositionY;
  }

  public void setLastPositionZ(double lastPositionZ) {
    this.lastPositionZ = lastPositionZ;
  }

  public void setMotionX(double motionX) {
    this.motionX = motionX;
  }

  public void setMotionY(double motionY) {
    this.motionY = motionY;
  }

  public void setMotionZ(double motionZ) {
    this.motionZ = motionZ;
  }

  public void setJumpHeight(double jumpHeight) {
    this.jumpHeight = jumpHeight;
  }

  public void setYaw(float yaw) {
    this.yaw = yaw;
    this.lastYaw = yaw;
  }

  public void setPitch(float pitch) {
    this.pitch = pitch;
    this.lastPitch = pitch;
  }

  public void setResetMotion(float resetMotion) {
    this.resetMotion = resetMotion;
  }

  public void setAiMovementSpeed(float aiMovementSpeed) {
    this.aiMovementSpeed = aiMovementSpeed;
  }

  public void setFriction(float friction) {
    this.friction = friction;
  }

  public void setStepHeight(float stepHeight) {
    this.stepHeight = stepHeight;
  }

  public void setGravity(float gravity) {
    this.gravity = gravity;
  }

  public void setInWater(boolean inWater) {
    this.inWater = inWater;
  }

  @Override
  public void setInLava(boolean inLava) {
    this.inLava = inLava;
    if (!inLava) {
      lavaDepth = 0.0;
    }
  }

  @Override
  public double lavaDepth() {
    return lavaDepth;
  }

  @Override
  public void setLavaDepth(double lavaDepth) {
    this.lavaDepth = Math.max(0.0, lavaDepth);
    if (this.lavaDepth > 0.0) {
      inLava = true;
    }
  }

  public void setSneaking(boolean sneaking) {
    this.sneaking = sneaking;
  }

  public void setSprinting(boolean sprinting) {
    this.sprinting = sprinting;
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
    return flying != null
      ? flying
      : user != null && user.meta().abilities().flying();
  }

  @Override
  public void setFlying(boolean flying) {
    this.flying = flying;
  }

  @Override
  public boolean flyingDisablePending() {
    return flyingDisablePending != null
      ? flyingDisablePending
      : user != null && user.meta().abilities().disabledFlying;
  }

  @Override
  public void setFlyingDisablePending(boolean pending) {
    flyingDisablePending = pending;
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
    return false;
  }

  @Override
  public void setSleeping(boolean sleeping) {
  }

  @Override
  public void setInWeb(boolean inWeb) {
    this.inWeb = inWeb;
  }

  @Override
  public void setOnGround(boolean onGround) {
    this.onGround = onGround;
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

  public void setLastOnGround(boolean lastOnGround) {
    this.lastOnGround = lastOnGround;
  }

  @Override
  public Pose pose() {
    return pose;
  }

  @Override
  public void setPose(Pose pose) {
    this.pose = pose;
    if (user != null) {
      updateSize();
      boundingBox = pose.boundingBoxOf(user, this);
    }
  }

  @Override
  public boolean isAutoSpinAttack() {
    return autoSpinAttack;
  }

  public void setAutoSpinAttack(boolean autoSpinAttack) {
    this.autoSpinAttack = autoSpinAttack;
  }

  @Override
  public RawVector3d lookVector() {
    return RawVector3d.fromRotation(yaw, pitch);
  }

  @Override
  public void updateMovement(double newPositionX, double newPositionY, double newPositionZ, float newRotationYaw, float newRotationPitch, boolean hasMovement, boolean hasRotation) {
    if (hasMovement) {
      positionX = newPositionX;
      positionY = newPositionY;
      positionZ = newPositionZ;
    }
    lastYaw = yaw;
    lastPitch = pitch;
    if (hasRotation) {
      yaw = newRotationYaw;
      pitch = newRotationPitch;
    }
  }

  @Override
  public void setPosition(double x, double y, double z) {
    positionX = x;
    positionY = y;
    positionZ = z;
  }

  @Override
  public void setRotation(float newRotationYaw, float newRotationPitch) {
    yaw = newRotationYaw;
    pitch = newRotationPitch;
    lastYaw = newRotationYaw;
    lastPitch = newRotationPitch;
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
    return verifiedPositionX;
  }

  @Override
  public double verifiedLastPositionY() {
    return verifiedPositionY;
  }

  @Override
  public double verifiedLastPositionZ() {
    return verifiedPositionZ;
  }

  @Override
  public void setVerifiedLastPosition(Position position, String reason) {
    verifiedPositionX = position.getX();
    verifiedPositionY = position.getY();
    verifiedPositionZ = position.getZ();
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
  public float lastRotationYaw() {
    return lastYaw;
  }

  @Override
  public float lastRotationPitch() {
    return lastPitch;
  }

  @Override
  public void setLastRotation(float lastRotationYaw, float lastRotationPitch) {
    lastYaw = lastRotationYaw;
    lastPitch = lastRotationPitch;
  }

  @Override
  public void setLastPosition(double x, double y, double z) {
    lastPositionX = x;
    lastPositionY = y;
    lastPositionZ = z;
  }


  @Override
  public void setBoundingBox(BoundingBox boundingBox) {
    this.boundingBox = boundingBox;
  }

  @Override
  public BoundingBox boundingBox() {
    return boundingBox;
  }

  @Override
  public double offsetMotionX() {
    return motionX;
  }

  @Override
  public double offsetMotionY() {
    return motionY;
  }

  @Override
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
  public void setBaseMotion(double baseMotionX, double baseMotionY, double baseMotionZ) {
    this.baseMotionX = baseMotionX;
    this.baseMotionY = baseMotionY;
    this.baseMotionZ = baseMotionZ;
  }

  @Override
  public boolean motionXReset() {
    return motionXReset;
  }

  @Override
  public void setMotionResetX(boolean reset) {
    motionXReset = reset;
  }

  @Override
  public boolean motionZReset() {
    return motionZReset;
  }

  @Override
  public void setMotionResetZ(boolean reset) {
    motionZReset = reset;
  }

  @Override
  public RawVector3d motionMultiplier() {
    return motionMultiplier;
  }

  @Override
  public void setMotionMultiplier(RawVector3d motionMultiplier) {
    this.motionMultiplier = motionMultiplier;
    fallDistance = 0.0;
  }

  @Override
  public void resetMotionMultiplier() {
    motionMultiplier = null;
  }

  @Override
  public WorldBorder border() {
    return worldBorder;
  }

  @Override
  public void setWorldBorder(@NotNull WorldBorder worldBorder) {
    this.worldBorder = worldBorder;
  }

  @Override
  public float rotationYaw() {
    return yaw;
  }

  @Override
  public float yawSine() {
    return sin(yaw * ((float) Math.PI / 180F));
  }

  @Override
  public float yawCosine() {
    return cos(yaw * ((float) Math.PI / 180F));
  }

  @Override
  public float rotationPitch() {
    return pitch;
  }

  @Override
  public float aiMoveSpeed(boolean sprinting) {
    return aiMovementSpeed;
  }

  @Override
  public boolean shouldHaveFallFlyingPose() {
    return false;
  }

  @Override
  public float friction(boolean sprinting) {
    return friction;
  }

  @Override
  public double stepHeight() {
    return stepHeight;
  }

  @Override
  public double resetMotion() {
    return resetMotion;
  }

  @Override
  public double jumpMotion() {
    return jumpHeight;
  }

  @Override
  public void setJumpMotion(double jumpMotion) {
    this.jumpHeight = jumpMotion;
  }

  @Override
  public boolean isJumping() {
    return false;
  }

  @Override
  public double gravity() {
    return gravity;
  }

  @Override
  public float rawJumpMovementFactor() {
    return 0.02F;
  }

  @Override
  public boolean isSneaking() {
    return sneaking;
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
  public boolean hasSprintSpeed() {
    return sprinting;
  }

  @Override
  public boolean sprintingAllowed() {
    return true;
  }

  @Override
  public boolean inWater() {
    return inWater;
  }

  @Override
  public boolean inLava() {
    return inLava;
  }

  @Override
  public boolean inWeb() {
    return inWeb;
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
  public boolean lastOnGround() {
    return lastOnGround;
  }

  @Override
  public boolean collidedHorizontally() {
    return collidedHorizontally;
  }

  @Override
  public boolean collidedVertically() {
    return collidedVertically;
  }

  @Override
  public boolean collidedWithEntity() {
    return false;
  }

  @Override
  public BlockPosition mainSupportingBlockPos() {
    return null;
  }

  @Override
  public void setMainSupportingBlockPos(BlockPosition mainSupportingBlockPos) {

  }

  @Override
  public boolean onGroundNoBlocks() {
    return false;
  }

  @Override
  public void setOnGroundNoBlocks(boolean onGroundNoBlocks) {

  }

  @Override
  public double frictionPosSubtraction() {
    return frictionPosSubtraction;
  }

  @Override
  public float frictionMultiplier() {
    return 0;
  }

  @Override
  public boolean receivedFlyingPacketIn(int ticks) {
    return false;
  }

  @Override
  public Material collideMaterial() {
    return Material.AIR;
  }

  @Override
  public Material frictionMaterial() {
    return Material.AIR;
  }

  @Override
  public Material previousCollideMaterial() {
    return Material.AIR;
  }

  @Override
  public Material previousFrictionMaterial() {
    return Material.AIR;
  }

  @Override
  public void setCollideMaterial(Material collideMaterial) {

  }

  @Override
  public void setFrictionMaterial(Material frictionMaterial) {

  }

  @Override
  public void setPreviousCollideMaterial(Material previousCollideMaterial) {

  }

  @Override
  public void setPreviousFrictionMaterial(Material previousFrictionMaterial) {

  }

  @Override
  public boolean blockOnPositionSoulSpeedAffected() {
    return false;
  }

  @Override
  public double fallDistance() {
    return fallDistance;
  }

  @Override
  public void resetFallDistance() {
    fallDistance = 0;
  }

  @Override
  public void addFallDistance(double fallDistance) {
    this.fallDistance += fallDistance;
  }

  @Override
  public boolean isInVehicle() {
    return false;
  }

  @Override
  public void dismountRidingEntity(String boatSetback) {

  }

  @Override
  public Simulator simulator() {
    return Simulators.PLAYER;
  }

  @Override
  public void setSimulator(Simulator simulator) {
    if (simulator != Simulators.PLAYER) {
      throw new UnsupportedOperationException("TestSimulationEnvironment only supports PLAYER simulator");
    }
  }

  @Override
  public void setPushedByEntity(boolean pushedByEntity) {

  }

  @Override
  public boolean pushedByEntity() {
    return false;
  }

  @Override
  public void setSimulationResult(SimulationResult result) {

  }

  @Override
  public SimulationResult simulationResult() {
    return null;
  }

  @Override
  public void setLastMovementConfiguration(MovementConfiguration configuration) {

  }

  @Override
  public MovementConfiguration lastMovementConfiguration() {
    return MovementConfiguration.blank();
  }

  @Override
  public void activeTick(MoveMetric metric) {
    activeTracker.put(metric, activeTracker.getOrDefault(metric, 0) + 1);
    pastTracker.put(metric, 0);
  }

  @Override
  public void inactiveTick(MoveMetric metric) {
    activeTracker.put(metric, 0);
    pastTracker.put(metric, ticksPast(metric) + 1);
  }

  @Override
  public int reduceTicks() {
    return 0;
  }

  @Override
  public boolean denyJump() {
    return false;
  }

  @Override
  public void setEyesInWater(boolean eyesInWater) {
    this.eyesInWater = eyesInWater;
  }

  @Override
  public boolean areEyesInWater() {
    return eyesInWater;
  }

  @Override
  public void setInteractingFluid(Fluid interactingFluid) {

  }

  @Override
  public void resetPhysicsPacketRelinkFlyVL() {
    physicsPacketRelinkFlyVL = 0;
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
  public boolean enforceBoatStep() {
    return enforceBoatStep;
  }

  @Override
  public void setEnforceBoatStep(boolean enforceBoatStep) {
    this.enforceBoatStep = enforceBoatStep;
  }

  @Override
  public BoatStatus boatStatus() {
    return boatStatus;
  }

  @Override
  public void setBoatStatus(BoatStatus boatStatus) {
    this.boatStatus = boatStatus;
  }

  @Override
  public BoatStatus previousBoatStatus() {
    return previousBoatStatus;
  }

  @Override
  public void setPreviousBoatStatus(BoatStatus previousBoatStatus) {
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
    return boatWaterLevel;
  }

  @Override
  public void setBoatWaterLevel(double boatWaterLevel) {
    this.boatWaterLevel = boatWaterLevel;
  }

  @Override
  public int ticks(MoveMetric metric) {
    return activeTracker.getOrDefault(metric, 0);
  }

  @Override
  public int ticksPast(MoveMetric metric) {
    return pastTracker.getOrDefault(metric, metric.pastDefault());
  }

  @Override
  public void updateEyesInWater() {

  }

  @Override
  public void updateEyesInWaterAfterMove() {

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
  public void setHeight(float height) {
    this.height = height;
  }

  @Override
  public float width() {
    return width;
  }

  @Override
  public void setWidth(float width) {
    this.width = width;
  }

  @Override
  public double heightRounded() {
    return height;
  }

  @Override
  public double widthRounded() {
    return width;
  }

  @Override
  public float eyeHeight() {
    return user == null ? height - 0.08F : user.meta().movement().eyeHeight(pose);
  }

  @Override
  public Fluid interactingFluid() {
    return interactingFluid;
  }

  @Override
  public void assumeOccurred(Simulation simulation) {

  }

  @Override
  public void tickComplete(boolean hasMovement, boolean hasRotation, boolean isRealClientTick) {
    inactiveTick(MoveMetric.ATTACK_REDUCE_APPLIED);
    if (flyingDisablePending()) {
      flying = false;
      flyingDisablePending = false;
    }
  }

  @Override
  public long currentTick() {
    return currentTick;
  }

  public void setCurrentTick(long currentTick) {
    this.currentTick = currentTick;
  }

  @Override
  public long activeSequence() {
    return activeSequence;
  }

  @Override
  public void setActiveSequence(long activeSequence) {
    this.activeSequence = activeSequence;
  }

  @Override
  public List<TickAmbiguousUpdate> allTickAmbiguousUpdates() {
    return tickAmbiguousUpdates;
  }

  @Override
  public void setTreatThisFlyPacketAsMovePacket(boolean treatThisFlyPacketAsMovePacket) {

  }

  @Override
  public SimulationEnvironment immutableView() {
    return this;
  }
}

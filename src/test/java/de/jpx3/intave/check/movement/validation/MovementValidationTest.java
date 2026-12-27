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

package de.jpx3.intave.check.movement.validation;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.check.movement.config.MovementConfiguration;
import de.jpx3.intave.check.movement.environment.MoveMetric;
import de.jpx3.intave.check.movement.evaluation.EvaluationTag;
import de.jpx3.intave.check.movement.search.TickSearch;
import de.jpx3.intave.check.movement.simulator.Simulation;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.check.movement.update.Reduce;
import de.jpx3.intave.config.ConfigurationService;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.dispatch.AttackDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.module.tracker.player.PlayerHandTracker;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableEntityUsePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.client.ClientTickEndWirePacket;
import de.jpx3.intave.packet.wire.entity.AttackEntityWirePacket;
import de.jpx3.intave.packet.wire.item.HeldItemSlotWirePacket;
import de.jpx3.intave.player.attribute.AttributeModifier;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.player.collider.complex.SimulationResult;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.entity.size.HitboxSize;
import de.jpx3.intave.share.Input;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.MovementCorrection;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.PositionMoveRotation;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.trustfactor.TrustFactorConfiguration;
import de.jpx3.intave.trustfactor.TrustFactorService;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static org.junit.jupiter.api.Assertions.*;

final class MovementValidationTest {
  private final IntavePlugin previousPlugin = IntavePlugin.singletonInstance();
  private final List<String> messages = new ArrayList<>();
  private final List<MovementCorrection> corrections = new ArrayList<>();
  private final MockFullBlockStaticPlane cache = new MockFullBlockStaticPlane();
  private NativeFeedbackTestSupport modules;
  private Movement check;
  private MovementValidation validation;
  private User user;

  @BeforeEach
  void setUp() throws Exception {
    modules = new NativeFeedbackTestSupport();
    modules.register(new PacketLogging());
    createUser(774);

    var plugin = ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(IntavePlugin.class, Object.class.getConstructor()).newInstance();
    var config = new ConfigurationService();
    field(ConfigurationService.class, "configuration").set(config, new YamlConfiguration());
    field(IntavePlugin.class, "configService").set(plugin, config);
    field(IntavePlugin.class, "singletonInstance").set(null, plugin);
    check = new Movement();
  }

  private void createUser(int protocol) {
    var world = FakeWorldFactory.createWorld((name, args) -> name.equals("isChunkLoaded") ? true : null);
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 4, 64, 4);
      default -> null;
    });
    User base = UserFactory.createTestUserFor(player, (u, key) -> switch (key) {
      case "protocolVersion" -> protocol;
      case "justJoined" -> false;
      case "trustFactor" -> TrustFactor.RED;
      case "blockCache" -> cache;
      default -> null;
    });
    user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "receives" -> args[0] == MessageChannel.DEBUG_MOVEMENT;
        case "sendMessage" -> messages.add((String) args[0]);
        case "sendExperienceLevel" -> null;
        case "movementCorrection" -> {
          if (args[0] instanceof MovementCorrection correction) {
            corrections.add(correction);
          }
          yield null;
        }
        default -> method.invoke(base, args);
      });
    user.meta().connection().pendingClientChunkLoad(0, 0).run();
    var movement = user.meta().movement();
    movement.setSimulator(Simulators.PLAYER);
    for (var metric : MoveMetric.values()) movement.setPast(metric, 120);
  }

  @AfterEach
  void tearDown() throws Exception {
    field(IntavePlugin.class, "singletonInstance").set(null, previousPlugin);
    modules.close();
  }

  @Test
  void invalidMoveWithAppliedReduceGainsExtraInternalVL() {
    var violations = user.meta().violationLevel();
    moveAfterAttack(true, 0.1, 0.095386);

    assertEquals(50, violations.physicsVL);
    assertEquals(8 * (3 * 0.035386) - 0.002, violations.physicsOffset, 1e-6);
    assertTrue(violations.violationLevel.isEmpty());
  }

  @Test
  void missedAttackSlowdownOnGroundReachesInternalCapBelowOffsetThreshold() {
    cache.horizontalFill(63);
    var violations = user.meta().violationLevel();
    violations.physicsVL = 22.3;

    // The reduction predicts 0.18 blocks. A 0.024 error keeps the weighted offset below 0.7.
    moveAfterAttack(true, 0.3, 0.204);

    assertEquals(150, violations.physicsVL);
    assertEquals(8 * (3 * 0.024) - 0.001, violations.physicsOffset, 1e-6);
    assertTrue(messages.getLast().contains("+200.0(H15.0V0.0)"), messages::getLast);
    assertTrue(violations.violationLevel.isEmpty());
  }

  private void enableMovementReports() throws Exception {
    enableMovementReports("SILENT");
  }

  private void enableMovementReports(String mitigation) throws Exception {
    var plugin = IntavePlugin.singletonInstance();
    var trust = new TrustFactorService(plugin);
    TrustFactorConfiguration settings = (key, factor) -> 100;
    field(TrustFactorService.class, "trustFactorConfiguration").set(trust, settings);
    field(IntavePlugin.class, "trustFactorService").set(plugin, trust);
    plugin.settings().set("check.movement.mitigation", mitigation);
    plugin.settings().set("check.movement.refresh-nearby-blocks-on-detection", false);
    check = new Movement();
    cache.horizontalFill(63);
  }

  @Test
  void holdingForwardWithHighSlownessDoesNotLoopBetweenSpawnAndCorner() throws Exception {
    checkSlownessAtSpawn(false);
  }

  @Test
  void unearnedGroundMovementWithHighSlownessStillTriggersCorrections() throws Exception {
    checkSlownessAtSpawn(true);
  }

  private void checkSlownessAtSpawn(boolean extraGroundMotion) throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_4);
    createUser(ProtocolVersions.VER_26_4);
    enableMovementReports("AGGRESSIVE");
    var abilities = user.meta().abilities();
    var slowness = AttributeModifier.newBuilder(UUID.randomUUID())
      .withName("minecraft:effect.slowness").withOperation(AttributeModifier.Operation.ADD_PERCENTAGE)
      .withAmount((double) -0.15F * 256).build();
    abilities.updateAttribute(abilities.findAttribute(AttributeType.MOVEMENT_SPEED), 0.1D, List.of(slowness));
    var movement = user.meta().movement();
    Position center = new Position(4.5, 64, 4.5);
    movement.setWorldBorder(movement.border().withCenterAt(center).withSize(1));
    movement.setOnGround(true);
    movement.setLastOnGround(true);
    movement.input = new Input(true, false, false, false, false, false, false);
    var spawn = PositionMoveRotation.withoutMotion(center, new Rotation(45, 0));
    // The teleport clears velocity. The first step has zero ground speed and no downward
    // collision. On the next tick the client uses air control and lands on the floor.
    double airStep = (double) 0.98F * 0.02F * (float) Math.sqrt(0.5);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      var reports = modules.captureReports();
      for (int i = 0; i < 12; i++) {
        movement.applyTeleportMovement(spawn, null);
        movement.setRotation(spawn.rotation());
        moveAtSpawn(extraGroundMotion ? center.add(0, 0, 0.16) : center);
        moveAtSpawn(movement.verifiedLastPosition().add(-airStep, 0, airStep));
      }
      if (extraGroundMotion) {
        assertFalse(reports.isEmpty());
        assertFalse(corrections.isEmpty());
      } else {
        assertTrue(corrections.isEmpty(), corrections::toString);
        assertTrue(reports.isEmpty());
        assertEquals(0, user.meta().violationLevel().physicsVL);
        assertEquals(0, user.meta().violationLevel().physicsOffset);
      }
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  private void moveAtSpawn(Position target) {
    var movement = user.meta().movement();
    movement.updateMovement(target, null);
    check.receiveMovement(user, true, false);
    boolean rejected = movement.invalidMovement;
    if (!rejected) {
      check.endMovement(user, true, false);
      movement.setLastOnGround(movement.onGround());
      movement.setVerifiedLastPosition(movement.position(), "accepted step");
      movement.recordTickMovement(true, false);
    }
    movement.finishMovementPacket();
    user.meta().completeClientTick();
    if (rejected) {
      var correction = corrections.getLast();
      movement.applyTeleportMovement(correction.change(), correction.onGround());
    }
  }

  @Test
  void walkingBackwardsWithAKnockbackSwordDoesNotTriggerAnAttackSlowdown() throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion("26.4"));
    createUser(773);
    enableMovementReports();
    modules.linker.linkSubscriptionsIn(new AttackDispatcher());
    user.meta().connection().enterEntity(new Entity(42,
      new EntityTypeData("Player", HitboxSize.playerDefault(), 0, true, 11), true));
    setHotbarItem(user, 0, "netherite_sword", "knockback");
    var movement = user.meta().movement();
    movement.setOnGround(true);
    movement.setLastOnGround(true);
    movement.input = new Input(false, true, false, false, false, false, false);
    // On ordinary ground the client carries the previous step through friction,
    // then adds walking input. The enchantment is evaluated only on the server.
    double carry = -0.2 * (0.6F * 0.91F);
    double step = carry - 0.98F * 0.1F;
    movement.setBaseMotion(0, -0.08 * 0.98F, carry);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      MutableEntityUsePacket attack = WirePackets.createPlayPacket(PacketType.Client.USE_ENTITY, 773);
      attack.setEntityId(42);
      attack.setAction(EntityUseAction.ATTACK);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
      assertStepsAfterHit(step, -0.98F * 0.1F, false);
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void sprintHitWithSwordSelectedOnPreviousTickKeepsFullMotion() throws Exception {
    checkSwordSwitchHit(false);
  }

  @Test
  void sprintHitWithSwordSelectedDuringAttackTickReducesMotion() throws Exception {
    checkSwordSwitchHit(true);
  }

  private void checkSwordSwitchHit(boolean charged) throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion("26.3"));
    createUser(777);
    enableMovementReports();
    modules.linker.linkSubscriptionsIn(new PlayerHandTracker());
    modules.linker.linkSubscriptionsIn(new AttackDispatcher());
    user.meta().connection().enterEntity(new Entity(42,
      new EntityTypeData("Player", HitboxSize.playerDefault(), 0, true, 11), true));
    setHotbarItem(user, 0, null);
    setHotbarItem(user, 1, "netherite_sword", "knockback");
    var movement = user.meta().movement();
    movement.setOnGround(true);
    movement.setLastOnGround(true);
    movement.setSprinting(true);
    movement.input = new Input(true, false, false, false, false, false, true);
    // The 26.3 client sprints from rest for four steps before pressing the sword key.
    double acceleration = (double) 0.98F * (float) (0.1F * (1.0D + 0.3F));
    double carry = 0;
    int steps = charged ? 4 : 5;
    for (int tick = 0; tick < steps; tick++) {
      carry = (carry + acceleration) * (0.6F * 0.91F);
    }
    movement.setBaseMotion(0, -0.08 * 0.98F, carry);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      for (int tick = 0; tick < 1 + steps; tick++) {
        PacketEventBus.dispatch(new PacketReceiveEvent(user, new ClientTickEndWirePacket()));
      }
      // The slot packet precedes the attack in both cases. Only a key press on
      // the previous tick has already reset the client's attack strength.
      PacketEventBus.dispatch(new PacketReceiveEvent(user, new HeldItemSlotWirePacket(1)));
      PacketEventBus.dispatch(new PacketReceiveEvent(user, new AttackEntityWirePacket(42)));
      PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(PacketType.Client.PUNCH, 777)));
      double step = (charged ? carry * 0.6 : carry) + acceleration;
      assertStepsAfterHit(step, acceleration, charged);
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  private void assertStepsAfterHit(double step, double acceleration, boolean reduced) throws Exception {
    var reports = modules.captureReports();
    var movement = user.meta().movement();
    movement.updateMovement(4, 64, 4 + step, 0, 0, true, false);
    check.receiveMovement(user, true, false);
    assertTrue(reports.isEmpty(), messages::getLast);
    assertEquals(reduced, movement.ticks(MoveMetric.ATTACK_REDUCE_APPLIED) > 0);
    check.endMovement(user, true, false);
    movement.setVerifiedLastPosition(movement.position(), "previous move");
    movement.recordTickMovement(true, false);
    user.meta().completeClientTick();

    double nextStep = step * (0.6F * 0.91F) + acceleration;
    movement.updateMovement(4, 64, 4 + step + nextStep, 0, 0, true, false);
    check.receiveMovement(user, true, false);
    assertTrue(reports.isEmpty(), messages::getLast);
    assertEquals(0, user.meta().violationLevel().physicsVL);
    assertEquals(0, user.meta().violationLevel().physicsOffset);
  }

  @Test
  void missedAttackSlowdownOnGroundReportsAboveOffsetThreshold() throws Exception {
    enableMovementReports();
    var violations = user.meta().violationLevel();
    violations.physicsVL = 22.3;

    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      var reports = modules.captureReports();
      moveAfterAttack(true, 0.3, 0.215386);
      assertEquals(150, violations.physicsVL);
      assertEquals(8 * (3 * 0.035386) - 0.002, violations.physicsOffset, 1e-6);
      assertEquals(List.of(user.id()), reports);
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void invalidMoveWithSkippedReduceGainsNormalInternalVL() {
    moveAfterAttack(false, 0.1, 0.11);

    assertEquals(1, user.meta().violationLevel().physicsVL);
    assertEquals(0.029, user.meta().violationLevel().physicsOffset, 1e-6);
  }

  @Test
  void matchingReducedMotionGainsNoVL() {
    moveAfterAttack(true, 0.1, 0.06);

    assertEquals(0, user.meta().violationLevel().physicsVL);
    assertEquals(0, user.meta().violationLevel().physicsOffset);
  }

  @Test
  void nextMovementBeforeClientTickEndDoesNotInheritTheReduction() {
    moveAfterAttack(true, 0.1, 0.06);
    var movement = user.meta().movement();
    assertEquals(1, movement.ticks(MoveMetric.ATTACK_REDUCE_APPLIED));

    movement.setVerifiedLastPosition(movement.position(), "previous move");
    movement.setBaseMotion(0.1, 0, 0);
    movement.updateMovement(4.17, 64, 4, 0, 0, true, false);
    check.receiveMovement(user, true, false);

    assertEquals(1, user.meta().violationLevel().physicsVL);
    assertEquals(0.029, user.meta().violationLevel().physicsOffset, 1e-6);
  }

  private void moveAfterAttack(boolean mandatory, double baseX, double receivedX) {
    var movement = user.meta().movement();
    movement.setBaseMotion(baseX, 0, 0);
    movement.queueTickAmbiguousUpdate(Reduce.openEnded(true, mandatory, movement));
    movement.activeTick(MoveMetric.ATTACK_REDUCE);
    movement.updateMovement(4 + receivedX, 64, 4, 0, 0, true, false);
    check.receiveMovement(user, true, false);
  }

  @Test
  void matchingMoveDoesNotInheritVelocityOrTags() {
    validation = new MovementValidation(check, (u, env, px, py, pz, mx, my, mz, ladder, entity, tags) -> {
      tags.add(EvaluationTag.SLIME);
      return px == mx ? 0 : 0.3;
    });
    var movement = user.meta().movement();
    movement.updateMovement(4.13, 64, 4, 0, 0, true, false);
    movement.setPast(MoveMetric.EXTERNAL_VELOCITY, 0);
    assertFalse(validation.validate(user, search(0.05)));
    assertTrue(messages.getFirst().contains(" vlt:0"));
    assertTrue(messages.getFirst().contains("HSLIME"));

    movement.updateMovement(4.25, 64, 4, 0, 0, true, false);
    assertFalse(validation.validate(user, search(0.25)));
    assertEquals(2, messages.size());
    assertFalse(messages.getLast().contains(" vlt:"));
    assertFalse(messages.getLast().contains("SLIME"));
    assertEquals(4.25, movement.verifiedPosition().getX());
    assertEquals(1, check.baseStatistics().totalPasses());
    assertEquals(2, check.baseStatistics().totalProcessed());
  }

  @Test
  void nestedValidationPreservesTheOuterSimulation() {
    var nested = new AtomicBoolean();
    validation = new MovementValidation(check, (u, env, px, py, pz, mx, my, mz, ladder, entity, tags) -> {
      if (nested.compareAndSet(false, true)) {
        tags.add(EvaluationTag.LADDER);
        assertFalse(validation.validate(user, search(0)));
      }
      return 0;
    });
    assertFalse(validation.validate(user, search(0.01)));
    assertEquals(2, messages.size());
    assertFalse(messages.getFirst().contains("LADDER"));
    assertTrue(messages.getLast().contains("VLADDER"));
    assertEquals(2, check.baseStatistics().totalPasses());
  }

  @Test
  void failedEvaluationLeavesTheNextMoveClean() {
    var fail = new AtomicBoolean(true);
    var failure = new IllegalStateException("failed to evaluate");
    validation = new MovementValidation(check, (u, env, px, py, pz, mx, my, mz, ladder, entity, tags) -> {
      assertTrue(tags.isEmpty());
      if (fail.getAndSet(false)) {
        tags.add(EvaluationTag.WEB);
        throw failure;
      }
      return 0;
    });

    assertSame(failure, assertThrows(IllegalStateException.class, () -> validation.validate(user, search(0.01))));
    assertFalse(validation.validate(user, search(0.02)));
    assertEquals(1, messages.size());
    assertFalse(messages.getFirst().contains("WEB"));
    assertEquals(1, check.baseStatistics().totalPasses());
  }

  private TickSearch search(double predictedX) {
    var result = SimulationResult.untouched(new Motion(predictedX, 0, 0));
    var simulation = Simulation.of(user, MovementConfiguration.blank(), user.meta().movement().mutableView(), result);
    return new TickSearch(simulation.reusableCopy(), 1, 1);
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}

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

package de.jpx3.intave.benchmark.movement;

import de.jpx3.intave.IntavePlugin;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.physics.BlockPhysics;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.check.movement.environment.MoveMetric;
import de.jpx3.intave.check.movement.update.SetOrAddMotion;
import de.jpx3.intave.config.ConfigurationService;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.module.trustfactor.TrustFactorTestSupport;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.MovementCorrection;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.PositionMoveRotation;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;

/** Runs in a dedicated JavaExec JVM. The input is a client trajectory, never the simulator's prediction. */
final class MovementProbe implements AutoCloseable {
  record Frame(Position position, boolean grounded, boolean sprinting, boolean sneaking, Motion velocity) {}

  record Observation(int tick, boolean positionSent, boolean simulatedPosition, boolean web,
                     boolean ground, Double receivedX, Double receivedY, Double receivedZ,
                     Double predictedX, Double predictedY, Double predictedZ,
                     Double error, double physicsVL, double physicsOffset, int reports, boolean correction, Motion setback) {}

  private final NativeFeedbackTestSupport modules;
  private final List<UUID> reports;
  private Motion setback;
  private final IntavePlugin previousPlugin = IntavePlugin.singletonInstance();

  MovementProbe() throws ReflectiveOperationException {
    modules = new NativeFeedbackTestSupport();
    modules.register(new PacketLogging());
    var plugin = TrustFactorTestSupport.pluginWithBundledSettings(modules);
    var config = new ConfigurationService();
    var settings = new YamlConfiguration();
    settings.set("check.movement.mitigation", "CAREFUL");
    settings.set("check.movement.refresh-nearby-blocks-on-detection", false);
    set(ConfigurationService.class, config, "configuration", settings);
    set(IntavePlugin.class, plugin, "configService", config);
    set(IntavePlugin.class, null, "singletonInstance", plugin);
    ItemProperties.setup();
    BlockPhysics.setup(MinecraftVersion.current());
    // Initialize the fallback user before report capture installs its offline Bukkit server.
    UserRepository.setup();
    reports = modules.captureReports();
  }

  private static void set(Class<?> owner, Object instance, String name, Object value) throws ReflectiveOperationException {
    var field = owner.getDeclaredField(name);
    field.setAccessible(true);
    field.set(instance, value);
  }

  @Override
  public void close() throws ReflectiveOperationException {
    try {
      set(IntavePlugin.class, null, "singletonInstance", previousPlugin);
    } finally {
      modules.close();
    }
  }

  List<Observation> replay(BlockCache blocks, Frame start, List<Frame> frames) {
    var user = createUser(blocks, start);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      var check = new Movement();
      var observations = new ArrayList<Observation>();
      Position lastSent = start.position();
      int silentTicks = 0;
      for (Frame frame : frames) {
        // 1.8 still sends a ground-only packet for movements inside the 0.03 block radius.
        boolean sent = frame.position().distanceSquared(lastSent) > 9.0E-4 || silentTicks >= 20;
        if (sent) {
          lastSent = frame.position();
          silentTicks = 0;
        } else {
          silentTicks++;
        }
        var observation = step(user, check, observations.size() + 1, frame, lastSent, sent);
        observations.add(observation);
        // Continuing the original trace after a setback would compare two different origins.
        if (observation.correction()) {
          break;
        }
      }
      return observations;
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  private User createUser(BlockCache blocks, Frame start) {
    Position origin = start.position();
    var world = FakeWorldFactory.createWorld((name, args) -> name.equals("isChunkLoaded") ? true : null);
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getGameMode" -> GameMode.SURVIVAL;
      case "getLocation" -> new Location(world, origin.getX(), origin.getY(), origin.getZ());
      default -> null;
    });
    User user = UserFactory.createTestUserFor(player, (u, key) -> switch (key) {
      case "protocolVersion" -> VER_1_8;
      case "blockCache" -> blocks;
      case "trustFactor" -> TrustFactor.YELLOW;
      case "justJoined" -> false;
      default -> null;
    });
    user.meta().abilities().setGameMode(de.jpx3.intave.share.GameMode.SURVIVAL);
    user.meta().connection().pendingClientChunkLoad(0, 0).run();
    var movement = user.meta().movement();
    movement.setPosition(origin.getX(), origin.getY(), origin.getZ());
    movement.setLastPosition(origin);
    movement.setVerifiedLastPosition(origin, "start of trajectory");
    movement.setOnGround(start.grounded());
    movement.setLastOnGround(start.grounded());
    movement.setBaseMotion(0, -0.08 * 0.98F, 0);
    for (var metric : MoveMetric.values()) {
      movement.setPast(metric, 120);
    }
    // TestUser discards corrections. Capture the target relative to the same origin as the prediction.
    return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class}, (proxy, method, args) -> {
      if (method.getName().equals("movementCorrection")) {
        var target = args[0] instanceof MovementCorrection correction ? correction.change() : (PositionMoveRotation) args[0];
        setback = movement.verifiedLastPosition().motionTo(target.position());
        return null;
      }
      return method.invoke(user, args);
    });
  }

  private Observation step(User user, Movement check, int tick, Frame frame, Position sentPosition, boolean sent) {
    var meta = user.meta();
    var movement = meta.movement();
    int before = reports.size();
    if (frame.velocity() != null) {
      var update = SetOrAddMotion.pendingOverride(frame.velocity());
      movement.queueVelocityUpdate(update);
      update.activate(movement);
      update.canNotRunAfterThisTick(movement);
      movement.activeTick(MoveMetric.RECEIVED_VELOCITY_PACKET);
    }
    if (frame.sprinting() != movement.isSprinting()) {
      movement.setSprinting(frame.sprinting());
    }
    movement.setSneaking(frame.sneaking());
    meta.connection().receiveMovement();
    movement.updateMovement(sentPosition.getX(), sentPosition.getY(), sentPosition.getZ(), 0, 0, sent, false);
    Double dx = sent ? movement.offsetMotionX() : null;
    Double dy = sent ? movement.offsetMotionY() : null;
    Double dz = sent ? movement.offsetMotionZ() : null;
    setback = null;
    check.receiveMovement(user, sent, false);
    boolean simulated = sent || movement.treatThisFlyPacketAsMovePacket;
    var prediction = simulated ? movement.simulationResult().offsetMotion() : null;
    Double predictedX = simulated ? prediction.motionX() : null;
    Double predictedY = simulated ? prediction.motionY() : null;
    Double predictedZ = simulated ? prediction.motionZ() : null;
    // Reinterpreted flying packets have a prediction but no independent position to compare it to.
    Double error = sent ? Math.hypot(predictedX - dx, Math.hypot(predictedY - dy, predictedZ - dz)) : null;
    var vl = meta.violationLevel();
    boolean corrected = movement.invalidMovement;
    if (!corrected) {
      check.endMovement(user, sent, false);
      movement.setLastOnGround(movement.onGround());
      movement.setVerifiedLastPosition(movement.position(), "end of tick");
      movement.finishMovementPacket();
      movement.recordTickMovement(sent, false);
      meta.completeClientTick();
    }
    return new Observation(tick, sent, simulated, movement.inWeb(), movement.onGround(), dx, dy, dz,
      predictedX, predictedY, predictedZ, error, vl.physicsVL, vl.physicsOffset, reports.size() - before, corrected, setback);
  }
}

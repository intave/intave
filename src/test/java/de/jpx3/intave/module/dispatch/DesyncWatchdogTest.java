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

import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.block.cache.BlockCaches;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.PositionMoveRotation;
import de.jpx3.intave.share.Teleport;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.world.WorldHeight;
import net.bytebuddy.ByteBuddy;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.bytebuddy.implementation.FixedValue;
import net.bytebuddy.implementation.MethodCall;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiPredicate;

import static java.lang.reflect.Modifier.PUBLIC;
import static java.lang.reflect.Modifier.STATIC;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DesyncWatchdogTest {

  @Test
  void rawPositionDisagreementIsStillDetectedOutsideTeleports() {
    DesyncWatchdog.PositionBundle positions = positions(
      new Position(1, 2, 3),
      new Position(1, 2, 3),
      new Position(100, 200, 300),
      false
    );

    assertTrue(positions.anyDesynced());
    assertTrue(positions.serverAndPrefilteredPendingPositionDesynced());
    assertTrue(positions.intaveAcceptedAndPrefilteredPendingPositionDesynced());
  }

  @Test
  void serverAndVerifiedDifferenceIsDetected() {
    DesyncWatchdog.PositionBundle positions = positions(
      new Position(0, 0, 0),
      new Position(0, 0, 4.0001),
      new Position(0, 0, 4.0001),
      false
    );

    assertTrue(positions.anyDesynced());
  }

  @Test
  void fourBlockDifferenceIsWithinTheAllowedBoundary() {
    DesyncWatchdog.PositionBundle positions = positions(
      new Position(0, 0, 0),
      new Position(0, 0, 4),
      new Position(0, 0, 4),
      false
    );

    assertFalse(positions.anyDesynced());
  }

  @Test
  void vehiclePositionDoesNotRequireResynchronization() {
    DesyncWatchdog.PositionBundle positions = positions(
      new Position(0, 0, 0),
      new Position(100, 100, 100),
      new Position(100, 100, 100),
      true
    );

    assertFalse(positions.anyDesynced());
  }

  @Test
  void teleportConfirmationWindowIsPending() {
    MovementMetadata movement = new MovementMetadata(null, null);

    assertFalse(DesyncWatchdog.teleportPending(movement));
    movement.pendingTeleports.get().add(new Teleport(0, OptionalInt.of(1),
      PositionMoveRotation.noMotionRelativePosition(new Position(1, 2, 3)), Collections.emptySet()));
    assertTrue(DesyncWatchdog.teleportPending(movement));

    movement.pendingTeleports.get().add(new Teleport(1, OptionalInt.of(2),
      PositionMoveRotation.noMotionRelativePosition(new Position(4, 5, 6)), Collections.emptySet()));
    movement.pendingTeleports.get().removeFirst();
    assertTrue(DesyncWatchdog.teleportPending(movement));

    movement.pendingTeleports.get().removeFirst();
    assertFalse(DesyncWatchdog.teleportPending(movement));
  }

  private DesyncWatchdog.PositionBundle positions(
    Position server,
    Position verified,
    Position raw,
    boolean inVehicle
  ) {
    return new DesyncWatchdog.PositionBundle(server, verified, raw, inVehicle);
  }

  @Nested
  class Recovery {
    private final AtomicLong now = new AtomicLong(1_000L);
    private final DesyncWatchdog watchdog = new DesyncWatchdog(now::get);
    private final Queue<Runnable> scheduled = new ArrayDeque<>();
    private final List<Location> teleports = new ArrayList<>();
    private final Map<BlockPosition, Material> blocks = new HashMap<>();
    private final List<BlockPosition> reads = new ArrayList<>();
    private BiPredicate<Integer, Integer> loaded = (x, z) -> true;
    private int maxHeight = 320;
    private NativeFeedbackTestSupport modules;
    private Field executor;
    private Executor previousExecutor;
    private World world;
    private Location server;
    private User user;
    private List<UUID> reports;

    @BeforeEach
    void setUp() throws Exception {
      modules = new NativeFeedbackTestSupport();
      reports = modules.captureReports();
      modules.register(new PacketLogging());
      executor = Synchronizer.class.getDeclaredField("synchronizationExecutor");
      executor.setAccessible(true);
      previousExecutor = (Executor) executor.get(null);
      executor.set(null, (Executor) scheduled::add);
      world = FakeWorldFactory.createWorld((method, args) -> switch (method) {
        case "isChunkLoaded" -> loaded.test((int) args[0], (int) args[1]);
        case "getMinHeight" -> -64;
        case "getMaxHeight" -> maxHeight;
        case "getBlockAt" -> blockAt((int) args[0], (int) args[1], (int) args[2]);
        default -> null;
      });
      server = new Location(world, 10, 207, -20, 45f, -15f);
      user = desyncedUser(server, new Position(1.5, 110.25, 2.5), teleports);
    }

    @AfterEach
    void tearDown() throws Exception {
      executor.set(null, previousExecutor);
      WorldHeight.invalidate(world);
      modules.close();
    }

    private Block blockAt(int x, int y, int z) {
      BlockPosition position = new BlockPosition(x, y, z);
      reads.add(position);
      return (Block) Proxy.newProxyInstance(Block.class.getClassLoader(), new Class<?>[]{Block.class},
        (proxy, method, args) -> switch (method.getName()) {
          case "getType" -> blocks.getOrDefault(position, Material.AIR);
          default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    private void check(User target, int checks) {
      for (int i = 0; i < checks; i++) {
        watchdog.performDesyncCheck(target);
      }
    }

    private void runScheduled() {
      while (!scheduled.isEmpty()) {
        scheduled.remove().run();
      }
    }

    @Test
    void serverBlocksOverrideCachedAirAndLiftPreservesPositionAndRotation() {
      blocks.put(new BlockPosition(1, 110, 2), Material.STONE);
      blocks.put(new BlockPosition(1, 111, 2), Material.STONE);
      assertEquals(Material.AIR, user.blockCache().typeAt(1, 110, 2));

      check(user, 4);
      runScheduled();

      assertEquals(1, teleports.size());
      Location target = teleports.getFirst();
      assertSame(world, target.getWorld());
      assertEquals(1.5, target.getX(), 1.0E-9);
      assertEquals(112.25, target.getY(), 1.0E-9);
      assertEquals(2.5, target.getZ(), 1.0E-9);
      assertEquals(45f, target.getYaw(), 1.0E-6f);
      assertEquals(-15f, target.getPitch(), 1.0E-6f);
    }

    @Test
    void skipsOneBlockAirGapUnderSolidCeiling() {
      blocks.put(new BlockPosition(1, 110, 2), Material.STONE);
      blocks.put(new BlockPosition(1, 112, 2), Material.STONE);
      check(user, 4);
      runScheduled();

      assertEquals(113.25, teleports.getFirst().getY());
    }

    @Test
    void fractionalHeadHeightAndWidthReachIntoNeighboringColumn() {
      user = desyncedUser(server, new Position(1.85, 110.25, 2.5), teleports);
      blocks.put(new BlockPosition(2, 112, 2), Material.STONE);
      check(user, 4);
      runScheduled();

      assertEquals(113.25, teleports.getFirst().getY());
    }

    @Test
    void fenceBelowFeetProjectsIntoOtherwiseClearAir() {
      blocks.put(new BlockPosition(1, 109, 2), Material.OAK_FENCE);
      check(user, 4);
      runScheduled();

      assertEquals(111.25, teleports.getFirst().getY());
    }

    @Test
    void clearSpaceAtMinimumHeightDoesNotReadBelowTheWorld() {
      user = desyncedUser(server, new Position(1.5, -64, 2.5), teleports);
      blocks.put(new BlockPosition(1, -64, 2), Material.CAVE_AIR);
      check(user, 4);
      runScheduled();

      assertEquals(-64, teleports.getFirst().getY());
      assertTrue(reads.stream().allMatch(position -> position.getY() >= -64));
    }

    @Test
    void unloadedDestinationSkipsBlockReadsAndDoesNotSpendCooldown() {
      loaded = (x, z) -> false;
      check(user, 4);
      runScheduled();
      assertTrue(reads.isEmpty());
      assertTrue(teleports.isEmpty());

      loaded = (x, z) -> true;
      check(user, 3);
      runScheduled();
      assertEquals(110.25, teleports.getFirst().getY());
    }

    @Test
    void unloadedChunkUnderOneEdgeOfPlayerPreventsTeleport() {
      user = desyncedUser(server, new Position(15.85, 64, 0.5), teleports);
      loaded = (x, z) -> x == 0;
      check(user, 4);
      runScheduled();

      assertTrue(reads.isEmpty());
      assertTrue(teleports.isEmpty());
    }

    @Test
    void foreignRegionPreventsChunkAccessAndTeleport() throws Exception {
      // The test runtime uses Spigot. Substitute Folia's ownership result only for this watchdog.
      var synchronizer = new ByteBuddy().subclass(Object.class).name(Synchronizer.class.getName())
        .defineMethod("isOwnedByCurrentRegion", boolean.class, PUBLIC | STATIC)
        .withParameters(Location.class).intercept(FixedValue.value(false))
        .defineMethod("synchronize", void.class, PUBLIC | STATIC).withParameters(User.class, Runnable.class)
        .intercept(MethodCall.invoke(Runnable.class.getMethod("run")).onArgument(1)).make();
      Class<?> type = new ByteBuddy().redefine(DesyncWatchdog.class).make().include(synchronizer)
        .load(getClass().getClassLoader(), ClassLoadingStrategy.Default.CHILD_FIRST).getLoaded();
      Object isolated = type.getConstructor().newInstance();
      var check = type.getDeclaredMethod("performDesyncCheck", User.class);
      check.setAccessible(true);
      loaded = (x, z) -> {
        throw new AssertionError("Queried a chunk owned by another region");
      };
      for (int i = 0; i < 4; i++) {
        check.invoke(isolated, user);
      }

      assertEquals(List.of(user.id()), reports);
      assertTrue(reads.isEmpty());
      assertTrue(teleports.isEmpty());
    }

    @Test
    void solidColumnDoesNotLiftPlayerOutsideWorld() {
      maxHeight = 114;
      for (int y = 110; y < maxHeight; y++) {
        blocks.put(new BlockPosition(1, y, 2), Material.STONE);
      }
      check(user, 4);
      runScheduled();

      assertTrue(teleports.isEmpty());
      assertFalse(reads.isEmpty());
      assertTrue(reads.stream().allMatch(position -> position.getY() < maxHeight));
    }

    @Test
    void cooldownIsPerUserAndStartsAtDispatch() {
      List<Location> otherTeleports = new ArrayList<>();
      User other = desyncedUser(server, new Position(5, 70, 6), otherTeleports);
      assertNotEquals(user.id(), other.id());

      check(user, 4);
      now.set(2_000L);
      runScheduled();
      assertEquals(1, teleports.size());

      check(other, 4);
      runScheduled();
      assertEquals(70, otherTeleports.getFirst().getY());

      now.set(12_000L);
      check(user, 3);
      runScheduled();
      assertEquals(1, teleports.size());

      now.set(12_001L);
      check(user, 3);
      runScheduled();
      assertEquals(2, teleports.size());
    }

    @Test
    void recoveryAndPendingTeleportsSuspendDesyncReports() {
      var movement = user.meta().movement();
      movement.inRecovery = true;
      check(user, 4);
      movement.inRecovery = false;
      movement.pendingTeleports.get().add(pendingTeleport());
      check(user, 4);
      runScheduled();

      assertTrue(reports.isEmpty());
      assertTrue(teleports.isEmpty());
    }

    @Test
    void recoveryStartedAfterSchedulingDoesNotSpendCooldown() {
      check(user, 4);
      assertEquals(1, scheduled.size());
      user.meta().movement().inRecovery = true;
      runScheduled();
      assertTrue(teleports.isEmpty());

      user.meta().movement().inRecovery = false;
      check(user, 4);
      runScheduled();
      assertEquals(1, teleports.size());
    }

    @Test
    void pendingTeleportAfterSchedulingDoesNotSpendCooldown() {
      check(user, 4);
      var pending = user.meta().movement().pendingTeleports.get();
      pending.add(pendingTeleport());
      runScheduled();
      assertTrue(teleports.isEmpty());

      pending.removeFirst();
      check(user, 4);
      runScheduled();
      assertEquals(1, teleports.size());
    }

    private Teleport pendingTeleport() {
      return new Teleport(0, OptionalInt.of(1),
        PositionMoveRotation.noMotionRelativePosition(new Position(1, 64, 2)), Collections.emptySet());
    }

    @Test
    void resolvedDesyncCancelsQueuedActionAndAllowsFreshRecovery() {
      check(user, 4);
      server.setX(1.5);
      server.setY(110.25);
      server.setZ(2.5);
      runScheduled();
      assertTrue(teleports.isEmpty());
      assertTrue(reads.isEmpty());

      server.setY(200);
      check(user, 4);
      runScheduled();
      assertEquals(1, teleports.size());
    }

    @Test
    void worldChangeDiscardsQueuedCoordinates() {
      check(user, 4);
      server.setWorld(FakeWorldFactory.createWorld(-64, 320));
      runScheduled();
      assertTrue(teleports.isEmpty());
      assertTrue(reads.isEmpty());
    }
  }

  private static User desyncedUser(
    Location serverLocation,
    Position verifiedPosition,
    List<Location> teleports
  ) {
    UUID id = UUID.randomUUID();
    String name = "Player-" + id.toString().substring(0, 6);
    Player basePlayer = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getGameMode" -> GameMode.SURVIVAL;
      case "isOnline" -> true;
      case "getWorld" -> serverLocation.getWorld();
      case "getLocation" -> serverLocation.clone();
      case "teleport" -> {
        teleports.add(((Location) args[0]).clone());
        yield true;
      }
      default -> null;
    });
    // FakePlayerFactory fixes getUniqueId() to a shared zero UUID, so wrap it to give each test player a distinct identity.
    Player player = (Player) Proxy.newProxyInstance(
      Player.class.getClassLoader(),
      new Class<?>[]{Player.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getUniqueId" -> id;
        case "getName" -> name;
        default -> method.invoke(basePlayer, args);
      }
    );
    User user = UserFactory.createTestUserFor(player, (u, key) -> switch (key) {
      case "protocolVersion" -> 768;
      case "trustFactor" -> TrustFactor.YELLOW;
      case "blockCache" -> BlockCaches.emptyCache();
      default -> null;
    });
    user.meta().movement().setVerifiedLastPosition(verifiedPosition, "test");
    user.meta().movement().setPosition(verifiedPosition);
    return user;
  }
}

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

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.executor.task.Task;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.HistoryWindow;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserLocal;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.world.WorldHeight;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

public final class DesyncWatchdog extends Module {
  private static final long ACTION_COOLDOWN_MS = 10_000;

  private final UserLocal<HistoryWindow<PositionBundle>> userLocalDesyncHistory =
    UserLocal.withInitial(() -> new HistoryWindow<>(10));
  private final UserLocal<AtomicInteger> violationCounter =
    UserLocal.withInitial(() -> new AtomicInteger());
  private final UserLocal<AtomicLong> lastActionIssued =
    UserLocal.withInitial(() -> new AtomicLong(Long.MIN_VALUE));
  private final LongSupplier clock;
  private Task watchdogTask;

  public DesyncWatchdog() {
    this(System::currentTimeMillis);
  }

  DesyncWatchdog(LongSupplier clock) {
    this.clock = clock;
  }

  @Override
  public void enable() {
    watchdogTask = Tasks.periodicNamed(
      "DesyncWatchdog.check",
      () -> UserRepository.applyOnOnlineUsers(user ->
        Synchronizer.synchronize(user, () -> performDesyncCheck(user))
      ),
      20, 20
    ).startAsync();
  }

  @Override
  public void disable() {
    if (watchdogTask != null) {
      watchdogTask.cancel();
      watchdogTask = null;
    }
  }

  void performDesyncCheck(User user) {
    AtomicInteger violationCounter = this.violationCounter.get(user);
    if (!canCheck(user)) {
      violationCounter.set(0);
      return;
    }

    Location server = user.player().getLocation();
    PositionBundle positionBundle = positionBundleOf(user, server);
    if (positionBundle.anyDesynced()) {
      int currentVL = violationCounter.incrementAndGet();
      if (currentVL > 1) {
        IntaveLogger logger = IntaveLogger.logger();
        if (logger != null) {
          logger.warn("Server and Intave don't seem to agree on position for " + user.name() + " (" + (currentVL-1) + "/3)");
        }
      }
      if (currentVL > 3) {
        Violation violation = Violation.builderFor(Movement.class)
          .forUser(user)
          .withTranslatedMessage("violation.desync")
          .withDetails(
            "intave/verified: " + positionBundle.intaveAcceptedPosition() +
            ", intave/nocheck: " + positionBundle.prefilteredPendingPosition() +
            ", server: " + positionBundle.serverPosition()
          )
          .withVL(0.5)
          .build();
        violationCounter.set(currentVL - 3);
        Modules.violationProcessor().processViolation(violation);

        World world = server.getWorld();
        Synchronizer.synchronize(user, () -> recoverIfStillDesynced(user, world));
      }
    } else {
      violationCounter.set(0);
    }
    userLocalDesyncHistory.get(user).add(positionBundle);
  }

  private boolean canCheck(User user) {
    MovementMetadata movement = user.meta().movement();
    return user.player().isOnline() && user.player().getGameMode() != GameMode.SPECTATOR
      && !user.trustFactor().atLeast(TrustFactor.BYPASS)
      && !movement.inRecovery && !teleportPending(movement);
  }

  private void recoverIfStillDesynced(User user, World world) {
    if (world == null || !canCheck(user)) {
      return;
    }
    Location location = user.player().getLocation();
    PositionBundle positions = positionBundleOf(user, location);
    if (location.getWorld() != world || !positions.anyDesynced()) {
      return;
    }

    AtomicLong lastAction = lastActionIssued.get(user);
    long previous = lastAction.get();
    long now = clock.getAsLong();
    if (previous != Long.MIN_VALUE && now - previous <= ACTION_COOLDOWN_MS) {
      return;
    }

    Position verified = positions.intaveAcceptedPosition();
    if (Double.isFinite(verified.getX()) && Double.isFinite(verified.getY()) && Double.isFinite(verified.getZ())) {
      location.setX(verified.getX());
      location.setY(verified.getY());
      location.setZ(verified.getZ());
    }
    if (!liftToClearSpace(user, location) || !lastAction.compareAndSet(previous, now)) {
      return;
    }

    String target = MathHelper.formatPosition(location.getX(), location.getY(), location.getZ());
    if (user.receives(MessageChannel.DEBUG_TELEPORT)) {
      user.sendMessage(IntavePlugin.prefix() + "You were instructed to teleport to " + target + " due to desync.");
    }
    PacketLogging logging = Modules.tracker().packetLogging();
    logging.logSystemMessage(user, () ->
      "TELEPORT ACTION source=DESYNC_WATCHDOG target=" + target +
        " verified=" + positions.intaveAcceptedPosition() +
        " nocheck=" + positions.prefilteredPendingPosition() +
        " server=" + positions.serverPosition()
    );
    teleport(user, location, logging);
  }

  private boolean liftToClearSpace(User user, Location target) {
    World world = target.getWorld();
    BoundingBox box = BoundingBox.fromPosition(user, user.meta().movement(), Position.of(target));
    int minX = (int) Math.floor(box.minX);
    int minZ = (int) Math.floor(box.minZ);
    int endX = (int) Math.ceil(box.maxX);
    int endZ = (int) Math.ceil(box.maxZ);
    if (minX >= endX || minZ >= endZ || box.isEmpty() || box.isAnyNaN()) {
      return false;
    }

    // The footprint may straddle a region boundary even when the center is owned.
    for (int chunkX = minX >> 4; chunkX <= ((endX - 1) >> 4); chunkX++) {
      for (int chunkZ = minZ >> 4; chunkZ <= ((endZ - 1) >> 4); chunkZ++) {
        Location chunk = new Location(world, chunkX << 4, target.getY(), chunkZ << 4);
        if (!Synchronizer.isOwnedByCurrentRegion(chunk) || !world.isChunkLoaded(chunkX, chunkZ)) {
          return false;
        }
      }
    }

    WorldHeight.Bounds bounds = WorldHeight.bounds(world);
    if (box.minY < bounds.minimum || box.maxY > bounds.maximumExclusive) {
      return false;
    }
    // Scan each server block once. Client predictions in the user cache may still show air.
    int lift = 0;
    for (int y = Math.max(bounds.minimum, target.getBlockY() - 1); y < box.maxY + lift; y++) {
      for (int x = minX; x < endX; x++) {
        for (int z = minZ; z < endZ; z++) {
          Material type = world.getBlockAt(x, y, z).getType();
          if (isAir(type)) {
            continue;
          }
          // Walls, fences and gates can protrude half a block into the cell above.
          boolean tall = type.name().contains("FENCE") || type.name().endsWith("_WALL");
          double top = y + (tall ? 1.5 : 1.0);
          lift = Math.max(lift, (int) Math.ceil(top - box.minY));
          if (box.maxY + lift > bounds.maximumExclusive) {
            return false;
          }
        }
      }
    }
    target.add(0, lift, 0);
    return true;
  }

  private static boolean isAir(Material type) {
    return type == Material.AIR || type.name().equals("CAVE_AIR") || type.name().equals("VOID_AIR");
  }

  private static void teleport(User user, Location location, PacketLogging logging) {
    Tasks.teleportOnEntityRegion(user.player(), location).whenComplete((accepted, failure) -> {
      if (failure != null) {
        IntaveLogger.logger().error("Desync watchdog teleport failed", failure);
        return;
      }
      logging.logSystemMessage(user, () -> "TELEPORT ACTION RESULT source=DESYNC_WATCHDOG accepted=" + accepted);
    });
  }

  static boolean teleportPending(MovementMetadata movement) {
    return !movement.pendingTeleports.get().isEmpty();
  }

  public static class PositionBundle {
    private static final double MAX_DESYNC_DISTANCE = 4;

    private final Position serverPosition;
    private final Position intaveAcceptedPosition;
    private final Position prefilteredPendingPosition;
    private boolean inVehicle;

    public PositionBundle(
      Position serverPosition,
      Position intaveAcceptedPosition,
      Position prefilteredPendingPosition,
      boolean inVehicle
    ) {
      this.serverPosition = serverPosition;
      this.intaveAcceptedPosition = intaveAcceptedPosition;
      this.prefilteredPendingPosition = prefilteredPendingPosition;
      this.inVehicle = inVehicle;
    }

    public Position serverPosition() {
      return serverPosition;
    }

    public Position intaveAcceptedPosition() {
      return intaveAcceptedPosition;
    }

    public Position prefilteredPendingPosition() {
      return prefilteredPendingPosition;
    }

    public boolean inVehicle() {
      return inVehicle;
    }

    public boolean serverAndIntaveAcceptedPositionDesynced() {
      double distance = serverPosition.distance(intaveAcceptedPosition);
      return distance > MAX_DESYNC_DISTANCE;
    }

    public boolean serverAndPrefilteredPendingPositionDesynced() {
      double distance = serverPosition.distance(prefilteredPendingPosition);
      return distance > MAX_DESYNC_DISTANCE;
    }

    public boolean intaveAcceptedAndPrefilteredPendingPositionDesynced() {
      double distance = intaveAcceptedPosition.distance(prefilteredPendingPosition);
      return distance > MAX_DESYNC_DISTANCE;
    }

    public boolean anyDesynced() {
      if (inVehicle) {
        return false;
      }
      return serverAndIntaveAcceptedPositionDesynced() ||
        serverAndPrefilteredPendingPositionDesynced() ||
        intaveAcceptedAndPrefilteredPendingPositionDesynced();
    }
  }

  private PositionBundle positionBundleOf(User user, Location server) {
    MovementMetadata movement = user.meta().movement();
    return new PositionBundle(
      Position.of(server), movement.verifiedLastPosition(), movement.position(), movement.isInVehicle()
    );
  }
}

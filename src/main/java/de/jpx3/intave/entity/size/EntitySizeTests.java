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

package de.jpx3.intave.entity.size;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.entity.EntityLookup;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.entity.type.EntityTypeDataAccessor;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.klass.Lookup;
import de.jpx3.intave.module.tracker.entity.EntityTypeResolver;
import de.jpx3.intave.module.tracker.entity.LazyEntityCollisionService;
import de.jpx3.intave.version.ServerProtocolVersion;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.IntegrationTests;
import de.jpx3.intave.test.Severity;
import de.jpx3.intave.test.Test;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Sheep;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class EntitySizeTests extends IntegrationTests {
  private static final int MAX_TRACKING_TICKS = 200;
  private Chunk sheepChunk;
  private boolean addedTicket;
  private Sheep sheep;

  public EntitySizeTests() {
    super("ES");
  }

  @Test(testCode = "native-registry", severity = Severity.ERROR)
  public void testNativeEntityRegistry() throws ReflectiveOperationException {
    if (MinecraftVersions.VER26_3.below()) return;
    Object registry = Lookup.serverField("IRegistry", "ENTITY_TYPE").get(null);
    java.lang.reflect.Method getId = registry.getClass().getMethod("getId", Object.class);
    java.lang.reflect.Method getKey = registry.getClass().getMethod("getKey", Object.class);
    java.lang.reflect.Method getDimensions = Lookup.serverClass("EntityTypes").getMethod("getDimensions");
    int count = 0;
    for (Object type : (Iterable<?>) registry) {
      int id = (int) getId.invoke(registry, type);
      EntityTypeData entry = EntityTypeDataAccessor.resolveFromId(id, false);
      if (entry == null) fail("Missing native entity ID " + id);
      String key = getKey.invoke(registry, type).toString();
      if (entry.typeId() != id || !("minecraft:" + entry.name()).equals(key)) {
        fail("Incorrect native entity mapping at " + id + ": " + key);
      }
      Object size = getDimensions.invoke(type);
      float width = (float) size.getClass().getMethod("width").invoke(size);
      float height = (float) size.getClass().getMethod("height").invoke(size);
      if (entry.size().width() != width || entry.size().height() != height) {
        fail("Incorrect native dimensions for " + key);
      }
      count++;
    }
    if (EntityTypeDataAccessor.resolveFromId(count, false) != null) fail("Unexpected stored entity ID " + count);
  }

  @Test(testCode = "tracked-sheep", severity = Severity.ERROR)
  public CompletableFuture<Void> testTrackedSheep() {
    World world = Bukkit.getWorlds().get(0);
    CompletableFuture<Void> checked = new CompletableFuture<>();
    CompletableFuture<Void> finished = checked.whenComplete((ignored, failure) -> removeSheep());
    Location spawn = world.getSpawnLocation();
    int chunkX = spawn.getBlockX() >> 4;
    int chunkZ = spawn.getBlockZ() >> 4;
    Synchronizer.synchronize(world, chunkX, chunkZ, () -> {
      try {
        sheepChunk = world.getChunkAt(chunkX, chunkZ);
        if (MinecraftVersions.VER1_17_0.atOrAbove()) {
          addedTicket = (boolean) Chunk.class.getMethod("addPluginChunkTicket", Plugin.class)
            .invoke(sheepChunk, IntavePlugin.singletonInstance());
        }
        int x = (chunkX << 4) + 8;
        int z = (chunkZ << 4) + 8;
        Location surface = new Location(world, x + 0.5, world.getHighestBlockYAt(x, z) + 1, z + 0.5);
        spawnAndCheckSheep(world, surface, checked);
      } catch (Throwable failure) {
        checked.completeExceptionally(failure);
      }
    });
    return finished;
  }

  private void spawnAndCheckSheep(World world, Location surface, CompletableFuture<Void> checked) {
    Thread spawnThread = Thread.currentThread();
    List<CreatureSpawnEvent> sheepSpawns = new ArrayList<>();
    Listener listener = new Listener() {
      @EventHandler(priority = EventPriority.MONITOR)
      public void onSpawn(CreatureSpawnEvent event) {
        if (Thread.currentThread() == spawnThread && event.getEntity() instanceof Sheep) {
          sheepSpawns.add(event);
        }
      }
    };
    Bukkit.getPluginManager().registerEvents(listener, IntavePlugin.singletonInstance());
    try {
      sheep = world.spawn(surface, Sheep.class);
    } finally {
      CreatureSpawnEvent.getHandlerList().unregister(listener);
    }

    // A spawn handler can spawn another sheep or change cancellation before dispatch finishes.
    for (CreatureSpawnEvent event : sheepSpawns) {
      if (sheep.equals(event.getEntity()) && event.isCancelled()) {
        IntaveLogger.logger().info("Skipping ES::tracked-sheep because its spawn was cancelled in " + world.getName());
        checked.complete(null);
        return;
      }
    }
    checkWhenTracked(checked, 0);
  }

  private void checkWhenTracked(CompletableFuture<Void> checked, int ticksWaited) {
    try {
      World world = sheepChunk.getWorld();
      Entity target = EntityLookup.findEntityUncached(world, sheep.getEntityId());
      if (target == null && !sheep.isDead() && ticksWaited < MAX_TRACKING_TICKS) {
        Synchronizer.synchronizeDelayed(world, sheepChunk.getX(), sheepChunk.getZ(),
          () -> checkWhenTracked(checked, ticksWaited + 1), 1);
        return;
      }
      if (!sheep.equals(target)) {
        fail("Could not resolve sheep " + sheep.getEntityId() + " in " + world.getName() + " chunk ("
          + sheepChunk.getX() + ", " + sheepChunk.getZ() + ") after " + ticksWaited + " ticks");
      }
      checkDimensions(target);
      checked.complete(null);
    } catch (Throwable failure) {
      checked.completeExceptionally(failure);
    }
  }

  private void checkDimensions(Entity target) {
    int protocol = ServerProtocolVersion.current();
    EntityTypeResolver resolver = new EntityTypeResolver();
    EntityTypeData sheepType = resolver.entityTypeDataOfBukkitEntity(target, protocol);
    if (sheepType == null || !sheepType.isLivingEntity()
      || Math.abs(sheepType.size().width() - 0.9) > 0.01 || Math.abs(sheepType.size().height() - 1.3) > 0.01) {
      fail("Failed to resolve sheep spawn dimensions");
    }
    de.jpx3.intave.module.tracker.entity.Entity tracked =
      new de.jpx3.intave.module.tracker.entity.Entity(target.getEntityId(), sheepType, false);
    sheep.setBaby();
    resolver.recoverDimensions(target, tracked, protocol);
    assertTrue(tracked.typeData().size().height() == sheepType.size().height() * 0.5F);
    sheep.setAdult();
    resolver.recoverDimensions(target, tracked, protocol);
    assertTrue(tracked.typeData().size().height() == sheepType.size().height());
  }

  private void removeSheep() {
    try {
      if (sheep != null) sheep.remove();
    } finally {
      if (addedTicket) {
        try {
          Chunk.class.getMethod("removePluginChunkTicket", Plugin.class).invoke(sheepChunk, IntavePlugin.singletonInstance());
        } catch (ReflectiveOperationException exception) {
          throw new IllegalStateException("Could not release the sheep's chunk ticket", exception);
        }
      }
    }
  }

  @Test(testCode = "happy-ghast-surface", severity = Severity.ERROR)
  public void testHappyGhastCollisionSurface() {
    if (new MinecraftVersion("1.21.6").below()) return;
    World world = Bukkit.getWorlds().get(0);
    Location location = new Location(world, 8, 90, 8);
    Ageable ghast = (Ageable) world.spawnEntity(location, EntityType.valueOf("HAPPY_GHAST"));
    List<Entity> nearby = new ArrayList<>(Collections.singletonList(ghast));
    Player player = FakePlayerFactory.createPlayer((name, args) -> {
      switch (name) {
        case "getWorld":
          return world;
        case "getLocation":
          return location;
        case "getNearbyEntities":
          return nearby;
      }
      return null;
    });
    User user = UserFactory.createTestUserFor(player, ProtocolMetadata.VER_1_21_6);
    UserRepository.manuallyRegisterUser(player, user);
    try {
      ghast.setAdult();
      MovementMetadata movement = user.meta().movement();
      LazyEntityCollisionService service = new LazyEntityCollisionService();
      PlayerMoveEvent move = new PlayerMoveEvent(player, location, location);
      int protocol = user.protocolVersion();
      EntityTypeData type = EntitySpawnWirePacket.typeByName(protocol, "happy_ghast", true);
      de.jpx3.intave.module.tracker.entity.Entity tracked =
        new de.jpx3.intave.module.tracker.entity.Entity(ghast.getEntityId(), type, false);
      user.meta().connection().enterEntity(tracked);
      EntityTypeResolver resolver = new EntityTypeResolver();
      double top = location.getY() + type.size().height();
      for (double[] offset : new double[][]{
        {0, 0, 0}, {1.9, 0, 1.9}, {-1.9, 0, -1.9}, {-1.9, 0, 1.9}, {1.9, 0, -1.9}, {0, 1.25, 0}
      }) {
        movement.verifiedLastPositionX = location.getX() + offset[0];
        movement.verifiedLastPositionY = top + offset[1];
        movement.verifiedLastPositionZ = location.getZ() + offset[2];
        service.on(move);
        assertTrue(movement.collidedWithEntity());
        assertTrue(movement.immutableCopy().collidedWithEntity());
      }

      movement.verifiedLastPositionY = top - 0.01;
      assertFalse(movement.collidedWithEntity());
      service.on(move);
      assertNull(movement.nearestEntitySurface);
      movement.verifiedLastPositionY = top;
      movement.verifiedLastPositionX = location.getX() + 4;
      service.on(move);
      assertFalse(movement.collidedWithEntity());

      movement.verifiedLastPositionX = location.getX();
      ghast.setBaby();
      resolver.recoverDimensions(ghast, tracked, protocol);
      service.on(move);
      assertFalse(movement.collidedWithEntity());
      ghast.setAdult();
      resolver.recoverDimensions(ghast, tracked, protocol);
      user.meta().protocol().setProtocolVersion(ProtocolMetadata.VER_1_21_5);
      service.on(move);
      assertFalse(movement.collidedWithEntity());
      user.meta().protocol().setProtocolVersion(ProtocolMetadata.VER_1_21_6);
      service.on(move);
      assertTrue(movement.collidedWithEntity());
      nearby.clear();
      service.on(move);
      assertFalse(movement.collidedWithEntity());
      nearby.add(ghast);
      service.on(move);
      assertTrue(movement.collidedWithEntity());
      service.on(new PlayerChangedWorldEvent(player, world));
      assertFalse(movement.collidedWithEntity());
    } finally {
      ghast.remove();
      UserRepository.unregisterUser(player);
    }
  }
}

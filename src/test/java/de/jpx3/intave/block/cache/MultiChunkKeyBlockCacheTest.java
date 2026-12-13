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

package de.jpx3.intave.block.cache;

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.shape.ShapeResolverPipeline;
import de.jpx3.intave.block.cache.store.BlockStore;
import de.jpx3.intave.block.cache.store.CopyOnWriteArrayLocalBlockStore;
import de.jpx3.intave.check.movement.environment.MockSimulationEnvironment;
import de.jpx3.intave.player.collider.complex.SimulationResult;
import de.jpx3.intave.share.BlockCacheEntry;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.util.concurrent.*;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class MultiChunkKeyBlockCacheTest {
  private static final ShapeResolverPipeline SHAPE_RESOLVER = new ShapeResolverPipeline() {
    @Override
    public BlockShape collisionShapeOf(
      World world, User user, Material type, int variant, int x, int y, int z
    ) {
      return BlockShapes.originCube().contextualized(x, y, z);
    }

    @Override
    public BlockShape outlineShapeOf(
      World world, User user, Material type, int variant, int x, int y, int z
    ) {
      return collisionShapeOf(world, user, type, variant, x, y, z);
    }
  };

  @BeforeEach
  void setupVersion() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
  }

  @Test
  void landsAndWalksNearLowerWorldLimit() {
    assertLandsAndWalksOnFloor(-3000);
  }

  @Test
  void landsAndWalksNearUpperWorldLimit() {
    assertLandsAndWalksOnFloor(3000);
  }

  private static void assertLandsAndWalksOnFloor(int floorY) {
    World world = FakeWorldFactory.createWorld(-3000, 3001);
    Location start = new Location(world, 0.625, floorY + 1.25, 0.5);
    Player player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getWorld" -> world;
      case "getLocation" -> start.clone();
      default -> null;
    });
    BlockCache cache = BlockCaches.cacheForPlayerWithResolver(player, SHAPE_RESOLVER);
    User user = UserFactory.createTestUserFor(player, (u, key) -> switch (key) {
      case "blockCache" -> cache;
      case "protocolVersion" -> ProtocolMetadata.VER_1_21_7;
      default -> null;
    });
    for (int x = 0; x <= 1; x++) {
      for (int y = floorY - 1; y <= floorY + 3; y++) {
        cache.override(world, x, y, 0, y == floorY ? Material.STONE : Material.AIR, 0, "test floor");
      }
    }

    MockSimulationEnvironment environment = new MockSimulationEnvironment(user);
    BoundingBox box = BoundingBox.fromBounds(start.getX() - 0.3, start.getY(), 0.2,
      start.getX() + 0.3, start.getY() + 1.8, 0.8);
    environment.setBoundingBox(box);
    SimulationResult landing = user.collider().collide(user, environment, new Motion(0, -0.5, 0),
      start.getX(), start.getY(), start.getZ(), false);
    assertTrue(landing.onGround(), "Expected to land on the floor at " + floorY);
    assertEquals(-0.25, landing.offsetMotion().motionY());
    box = box.offset(0, landing.offsetMotion().motionY(), 0);
    environment.setOnGround(landing.onGround());

    for (int step = 0; step < 4; step++) {
      environment.setBoundingBox(box);
      SimulationResult walk = user.collider().collide(user, environment, new Motion(0.25, -0.08, 0),
        start.getX() + step * 0.25, box.minY, start.getZ(), false);
      assertTrue(walk.onGround());
      assertEquals(0.0, walk.offsetMotion().motionY());
      assertEquals(0.25, walk.offsetMotion().motionX());
      box = box.offset(walk.offsetMotion().motionX(), walk.offsetMotion().motionY(), 0);
    }
    assertEquals(floorY + 1.0, box.minY);
  }

  @Test
  void trackedRegionIgnoresDistantUpdatesButTracksInvalidationAndOverrideLifetime() {
    Fixture fixture = fixture();
    MultiChunkKeyBlockCache cache = fixture.cache;
    int x = -17, y = 64, z = 31;
    fixture.initializeOrigin(x, y, z);
    fixture.put(x, y, z, BlockCacheEntry.stone());
    BlockCache.Region region = new BlockCache.Region(x, y, z, x, y, z);
    assertFalse(cache.trackRegion(null, region));
    assertSame(BlockCacheEntry.stone(), cache.stateAt(x, y, z));
    fixture.overrideWithAir(120, y, z);
    cache.invalidateCacheAround(120, y, z);
    assertTrue(cache.trackRegion(region, region));
    fixture.overrideWithAir(x, y, z);
    assertFalse(cache.trackRegion(region, region));
    assertSame(BlockCacheEntry.empty(), cache.peekStateAt(x, y, z));
    cache.lockOverride(x, y, z);
    cache.invalidateOverridesInBounds(-32, -16, 16, 32);
    assertTrue(cache.trackRegion(region, region));
    assertTrue(cache.currentlyInOverride(x, y, z));
    cache.unlockOverride(x, y, z);
    cache.invalidateOverridesInBounds(-32, -16, 16, 32);
    assertFalse(cache.trackRegion(region, region));
    assertEquals(1, cache.numOfIndexedReplacements());
    assertEquals(1, cache.numOfLocatedReplacements());
    assertSame(BlockCacheEntry.stone(), cache.peekStateAt(x, y, z));
    fixture.overrideWithAir(x, y, z);
    assertFalse(cache.trackRegion(region, region));
    cache.invalidateOverride(x, y, z);
    assertFalse(cache.trackRegion(region, region));
    cache.invalidateCacheAt(x, y, z);
    assertFalse(cache.trackRegion(region, region));
    assertNull(cache.peekStateAt(x, y, z));
    cache.invalidateAll();
    assertFalse(cache.trackRegion(region, region));
  }

  @Test
  void cachedStateIsReturnedWithoutAccessingTheWorld() {
    Fixture fixture = fixture();
    fixture.initializeOrigin(1600, 160, -1600);
    fixture.put(1600, 160, -1600, BlockCacheEntry.stone());

    assertSame(BlockCacheEntry.stone(), fixture.cache.stateAt(1600, 160, -1600));
    assertSame(BlockCacheEntry.stone(), fixture.cache.peekStateAt(1600, 160, -1600));
    assertEquals(0, fixture.store.clearCount);
  }

  @Test
  void emptyCacheAdoptsFirstRemotePositionWithoutClearing() {
    Fixture fixture = fixture();

    fixture.initializeOrigin(1600, 160, -1600);
    fixture.put(1600, 160, -1600, BlockCacheEntry.stone());

    assertSame(BlockCacheEntry.stone(), fixture.cache.stateAt(1600, 160, -1600));
    assertEquals(0, fixture.store.clearCount);
  }

  @Test
  void explicitlyClearedCacheAdoptsANewRemoteOrigin() {
    Fixture fixture = fixture();
    fixture.initializeOrigin(0, 64, 0);
    fixture.put(0, 64, 0, BlockCacheEntry.stone());
    fixture.cache.invalidateCache();

    fixture.initializeOrigin(1600, 160, -1600);
    fixture.put(1600, 160, -1600, BlockCacheEntry.stone());

    assertSame(BlockCacheEntry.stone(), fixture.cache.stateAt(1600, 160, -1600));
    assertEquals(1, fixture.store.clearCount);
  }

  @Test
  void positionsAtResetThresholdRemainCachedOnEveryAxis() {
    Fixture fixture = fixture();
    int x = 1600, y = 160, z = -1600;
    fixture.initializeOrigin(x, y, z);
    fixture.put(x, y, z, BlockCacheEntry.stone());
    fixture.put(x + 32, y + 32, z, BlockCacheEntry.stone());
    fixture.put(x, y, z - 32, BlockCacheEntry.stone());

    assertSame(BlockCacheEntry.stone(), fixture.cache.stateAt(x + 32, y + 32, z));
    assertSame(BlockCacheEntry.stone(), fixture.cache.stateAt(x, y, z - 32));
    assertSame(BlockCacheEntry.stone(), fixture.cache.peekStateAt(x, y, z));
    assertEquals(0, fixture.store.clearCount);
  }

  @Test
  void movingBeyondHorizontalXThresholdClearsTheLocalStore() {
    assertMovingBeyondThresholdClears(48, 0, 0);
  }

  @Test
  void movingBeyondVerticalThresholdClearsTheLocalStore() {
    assertMovingBeyondThresholdClears(0, 48, 0);
  }

  @Test
  void movingBeyondHorizontalZThresholdClearsTheLocalStore() {
    assertMovingBeyondThresholdClears(0, 0, -48);
  }

  @Test
  void diagonalHorizontalMovementUsesTheExistingRadialThreshold() {
    assertMovingBeyondThresholdClears(32, 0, 32);
  }

  @Test
  void resetMovesTheOriginToTheNewRegion() {
    Fixture fixture = fixture();
    int x = 1600, y = 160, z = -1600;
    fixture.initializeOrigin(x, y, z);
    fixture.put(x, y, z, BlockCacheEntry.stone());
    fixture.overrideWithAir(x + 48, y, z);

    assertEquals(Material.AIR, fixture.cache.stateAt(x + 48, y, z).type());
    assertEquals(1, fixture.store.clearCount);
    fixture.cache.invalidateOverride(x + 48, y, z);
    fixture.put(x + 48, y, z, BlockCacheEntry.stone());
    fixture.put(x + 80, y, z, BlockCacheEntry.stone());

    assertSame(BlockCacheEntry.stone(), fixture.cache.stateAt(x + 80, y, z));
    assertEquals(1, fixture.store.clearCount);

    fixture.overrideWithAir(x + 96, y, z);
    assertEquals(Material.AIR, fixture.cache.stateAt(x + 96, y, z).type());
    assertEquals(2, fixture.store.clearCount);
  }

  @Test
  void oversizedCacheClearsOnTheNextRegionChange() {
    Fixture fixture = fixture();
    int x = 1600, y = 160, z = -1600;
    fixture.initializeOrigin(x, y, z);
    fixture.put(x, y, z, BlockCacheEntry.stone());
    fixture.store.reportedSize = 4097;
    fixture.overrideWithAir(x + 16, y, z);

    assertEquals(Material.AIR, fixture.cache.stateAt(x + 16, y, z).type());
    assertEquals(1, fixture.store.clearCount);
    assertNull(fixture.cache.peekStateAt(x, y, z));
  }

  @Test
  void targetedAndFullInvalidationRemoveExpectedEntries() {
    Fixture fixture = fixture();
    fixture.initializeOrigin(0, 64, 0);
    fixture.put(0, 64, 0, BlockCacheEntry.stone());
    fixture.put(1, 64, 0, BlockCacheEntry.stone());

    fixture.cache.invalidateCacheAt(0, 64, 0);
    assertNull(fixture.cache.peekStateAt(0, 64, 0));
    assertSame(BlockCacheEntry.stone(), fixture.cache.peekStateAt(1, 64, 0));

    fixture.cache.invalidateCache();
    assertNull(fixture.cache.peekStateAt(1, 64, 0));
  }

  @RepeatedTest(10)
  void concurrentReadsAcrossTheRetainedWindowDoNotClearOrLoseEntries() throws Exception {
    Fixture fixture = fixture();
    int originX = 1600, originY = 160, originZ = -1600;
    fixture.initializeOrigin(originX, originY, originZ);
    int[][] offsets = {
      {0, 0, 0},
      {32, 0, 0}, {-32, 0, 0},
      {0, 32, 0}, {0, -32, 0},
      {0, 0, 32}, {0, 0, -32}
    };
    for (int[] offset : offsets) {
      fixture.put(originX + offset[0], originY + offset[1], originZ + offset[2], BlockCacheEntry.stone());
    }

    int readerCount = 8;
    int readsPerReader = 10_000;
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(readerCount);
    Future<?>[] reads = new Future<?>[readerCount];
    try {
      for (int reader = 0; reader < readerCount; reader++) {
        final int readerIndex = reader;
        reads[reader] = executor.submit(() -> {
          assertTrue(start.await(5, TimeUnit.SECONDS));
          for (int index = 0; index < readsPerReader; index++) {
            int[] offset = offsets[(readerIndex + index) % offsets.length];
            BlockCacheEntry state = fixture.cache.stateAt(
              originX + offset[0], originY + offset[1], originZ + offset[2]
            );
            assertSame(BlockCacheEntry.stone(), state);
          }
          return null;
        });
      }

      start.countDown();
      for (Future<?> read : reads) {
        read.get(15, TimeUnit.SECONDS);
      }
    } finally {
      start.countDown();
      executor.shutdownNow();
    }

    assertEquals(0, fixture.store.clearCount);
    for (int[] offset : offsets) {
      assertSame(
        BlockCacheEntry.stone(),
        fixture.cache.peekStateAt(
          originX + offset[0], originY + offset[1], originZ + offset[2]
        )
      );
    }
  }

  private static void assertMovingBeyondThresholdClears(int deltaX, int deltaY, int deltaZ) {
    Fixture fixture = fixture();
    int x = 1600, y = 160, z = -1600;
    fixture.initializeOrigin(x, y, z);
    fixture.put(x, y, z, BlockCacheEntry.stone());
    fixture.overrideWithAir(x + deltaX, y + deltaY, z + deltaZ);

    assertEquals(
      Material.AIR,
      fixture.cache.stateAt(x + deltaX, y + deltaY, z + deltaZ).type()
    );
    assertEquals(1, fixture.store.clearCount);
    assertNull(fixture.cache.peekStateAt(x, y, z));
  }

  private static Fixture fixture() {
    TrackingBlockStore store = new TrackingBlockStore();
    World world = FakeWorldFactory.createWorld(-64, 320);
    Player player = FakePlayerFactory.createPlayer((method, args) -> "getWorld".equals(method) ? world : null);
    return new Fixture(world, new MultiChunkKeyBlockCache(player, SHAPE_RESOLVER, store), store);
  }

  private static final class Fixture {
    private final World world;
    private final MultiChunkKeyBlockCache cache;
    private final TrackingBlockStore store;

    private Fixture(World world, MultiChunkKeyBlockCache cache, TrackingBlockStore store) {
      this.world = world;
      this.cache = cache;
      this.store = store;
    }

    private void initializeOrigin(int x, int y, int z) {
      overrideWithAir(x, y, z);
      assertEquals(Material.AIR, cache.stateAt(x, y, z).type());
      cache.invalidateOverride(x, y, z);
    }

    private void overrideWithAir(int x, int y, int z) {
      cache.override(world, x, y, z, Material.AIR, 0, "TEST");
    }

    private void put(int x, int y, int z, BlockCacheEntry state) {
      assertTrue(store.put(x, y, z, state));
    }
  }

  private static final class TrackingBlockStore implements BlockStore {
    private final BlockStore delegate = CopyOnWriteArrayLocalBlockStore.of();
    private int clearCount;
    private int reportedSize = -1;

    @Override
    public BlockCacheEntry get(int x, int y, int z) {
      return delegate.get(x, y, z);
    }

    @Override
    public boolean put(int x, int y, int z, BlockCacheEntry state) {
      return delegate.put(x, y, z, state);
    }

    @Override
    public int size() {
      return reportedSize < 0 ? delegate.size() : reportedSize;
    }

    @Override
    public void removeIf(Predicate<BlockCacheEntry> predicate) {
      delegate.removeIf(predicate);
    }

    @Override
    public void clear() {
      clearCount++;
      reportedSize = -1;
      delegate.clear();
    }
  }
}

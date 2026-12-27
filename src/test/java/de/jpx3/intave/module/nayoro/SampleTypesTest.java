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

package de.jpx3.intave.module.nayoro;

import ac.intave.samples.share.Block;
import ac.intave.samples.share.BlockUpdate;
import ac.intave.samples.share.ItemCategory;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.codec.JsonStreamCodecs;
import de.jpx3.intave.item.ItemEnchantments;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.share.*;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static de.jpx3.intave.module.nayoro.NearbyBlockTracker.*;
import static de.jpx3.intave.share.ClientMath.floor;
import static org.junit.jupiter.api.Assertions.*;

final class SampleTypesTest {
  @Test
  void convertsInternalHandsAtTheSamplesBoundary() {
    assertEquals(ac.intave.samples.share.Hand.MAIN_HAND, SampleTypes.hand(PlayerHand.MAIN_HAND));
    assertEquals(ac.intave.samples.share.Hand.OFF_HAND, SampleTypes.hand(PlayerHand.OFF_HAND));
    assertNull(SampleTypes.hand(null));
  }

  @Test
  void inventoryItemCodecKeepsZeroDurabilityDistinctFromMissingDurability() {
    var codec = Inventory.Item.JSON_CODEC;
    var legacy = JsonStreamCodecs.decodeFromString(codec, "{\"type\":\"BOW\",\"amount\":1}");
    assertNull(legacy.durabilityFraction());
    var worn = new Inventory.Item("BOW", 1, Inventory.ItemCategory.BOW, false, 1, 1, 0.0F);
    String json = JsonStreamCodecs.encodeToString(codec, worn);
    assertEquals(0.0F, JsonStreamCodecs.decodeFromString(codec, json).durabilityFraction());
  }

  @Test
  void samplesNativeItemDataWithoutServerMaterialLookups() {
    var sword = new ItemStack(MinecraftKey.withDefaultNamespace("golden_sword"), 1, 47);
    sword.setLegacyData((short) 8);
    sword.setEnchantments(ItemEnchantments.of(Map.of(MinecraftKey.withDefaultNamespace("sharpness"), 2)));

    var item = SampleTypes.item(sword);
    assertEquals("GOLDEN_SWORD", item.type());
    assertEquals(ItemCategory.SWORD, item.category());
    assertTrue(item.glowing());
    assertEquals(0.75F, item.durabilityFraction());
    assertEquals("AIR", SampleTypes.item(null).type());
    assertNull(SampleTypes.item(null).durabilityFraction());
    assertNull(SampleTypes.wireItem(null));
  }

  @Test
  void nativeArmorNamesKeepTheirProtectionAndDurability() {
    var gold = SampleTypes.item(new ItemStack(MinecraftKey.withDefaultNamespace("golden_helmet"), 1, 47));
    var chain = SampleTypes.item(new ItemStack(MinecraftKey.withDefaultNamespace("chainmail_helmet"), 1, 777));
    for (var helmet : List.of(gold, chain)) {
      assertEquals(ItemCategory.HELMET, helmet.category());
      assertEquals(2.0, helmet.baseQuality());
      assertEquals(1.0F, helmet.durabilityFraction());
    }
  }

  @Test
  void blockIncludesNamePropertiesAndNormalizedCollisionShape() throws Exception {
    BlockCacheEntry state = blockState("north");

    Block converted = SampleTypes.block(state, 10, 64, 20);

    assertEquals("OAK_STAIRS", converted.name());
    assertEquals("north", converted.properties().get("facing"));
    assertEquals("false", converted.properties().get("waterlogged"));
    assertEquals(
      new ac.intave.samples.share.BoundingBox(0.25, 0.0, 0.5, 0.75, 1.0, 1.0),
      converted.boundingBoxes().getFirst()
    );
  }

  @Test
  void dirtyBlocksUseReducedRadiusAndSendAirTombstones() {
    int blockX = floor(10.0D - NEARBY_BLOCK_RADIUS);
    int blockY = floor(64.0D - NEARBY_BLOCK_RADIUS);
    int blockZ = floor(20.0D - NEARBY_BLOCK_RADIUS);
    AtomicReference<BlockCacheEntry> state = new AtomicReference<>(BlockCacheEntry.stone());
    BlockCache blockCache = mutableBlockCacheAt(blockX, blockY, blockZ, state);
    NearbyBlockTracker tracker = new NearbyBlockTracker();
    BoundingBox playerBox = BoundingBox.fromBounds(
      10.0, 64.0, 20.0,
      10.6, 65.8, 20.6
    );

    List<BlockUpdate> initial = dirtyNearbyBlocks(tracker, blockCache, playerBox);
    List<BlockUpdate> unchanged = dirtyNearbyBlocks(tracker, blockCache, playerBox);
    state.set(BlockCacheEntry.empty());
    List<BlockUpdate> removed = dirtyNearbyBlocks(tracker, blockCache, playerBox);

    assertEquals(1, initial.size());
    assertEquals("STONE", initial.getFirst().block().name());
    assertEquals(blockX, initial.getFirst().position().x());
    assertEquals(blockY, initial.getFirst().position().y());
    assertEquals(blockZ, initial.getFirst().position().z());
    assertTrue(unchanged.isEmpty());
    assertEquals(1, removed.size());
    assertSame(Block.AIR, removed.getFirst().block());
    assertEquals(0, tracker.recordedBlockCount());
  }

  @Test
  void trackedScansReadOnlyNewCellsAndRescanOnChanges() {
    NearbyBlockTracker tracker = new NearbyBlockTracker();
    Position start = new Position(0.5, 64, 0.5);
    Position moved = new Position(1.5, 64, 0.5);
    BlockPosition target = new BlockPosition(0, 64, 0);
    AtomicReference<BlockCache.Region> watched = new AtomicReference<>();
    AtomicReference<BlockCacheEntry> state = new AtomicReference<>(BlockCacheEntry.stone());
    List<BlockPosition> reads = new ArrayList<>();
    BlockCache cache = trackingCache(watched, pos -> {
      reads.add(pos);
      return pos.equals(target) ? state.get() : BlockCacheEntry.empty();
    });

    assertEquals(1, sampleAt(tracker, cache, start).size());
    int volume = reads.size();
    reads.clear();
    assertTrue(sampleAt(tracker, cache, start).isEmpty());
    assertTrue(reads.isEmpty());
    assertTrue(sampleAt(tracker, cache, moved).isEmpty());
    assertEquals(volume / 5, reads.size());
    assertTrue(reads.stream().allMatch(pos -> pos.getX() == 3));
    reads.clear();

    state.set(BlockCacheEntry.empty());
    watched.set(null);
    List<BlockUpdate> changed = sampleAt(tracker, cache, moved);
    assertEquals(volume, reads.size());
    assertEquals(1, changed.size());
    assertSame(Block.AIR, changed.getFirst().block());
    assertTrue(containsUpdateAt(changed, target));

    BlockCache replacement = trackingCache(new AtomicReference<>(), pos -> pos.equals(target)
      ? BlockCacheEntry.stone() : BlockCacheEntry.empty());
    assertEquals(1, sampleAt(tracker, replacement, moved).size());
  }

  @Test
  void trackedAndFullScansEmitIdenticalUpdatesAcrossTurnsAndEvictions() {
    NearbyBlockTracker full = new NearbyBlockTracker();
    NearbyBlockTracker tracked = new NearbyBlockTracker();
    AtomicReference<BlockCache.Region> watched = new AtomicReference<>();
    Set<BlockPosition> air = new HashSet<>();
    Function<BlockPosition, BlockCacheEntry> states = pos ->
      air.contains(pos) ? BlockCacheEntry.empty() : BlockCacheEntry.stone();
    BlockCache baseline = blockCache(states);
    BlockCache optimized = trackingCache(watched, states);
    for (int tick = 0; tick < 500; tick++) {
      int x = tick <= 250 ? tick : 500 - tick;
      Position position = new Position(x + 0.5, 64, 0.5);
      RawVector3d look = new RawVector3d(tick % 8 < 4 ? 1 : -1, 0, tick % 5 - 2).normalize();
      if (tick % 11 == 0) {
        BlockPosition changed = new BlockPosition(x, 64, 0);
        air.add(changed);
        watched.set(null);
      }
      assertEquals(sampleAt(full, baseline, position, look, 1),
        sampleAt(tracked, optimized, position, look, 1), "tick " + tick);
      assertEquals(full.recordedBlockCount(), tracked.recordedBlockCount());
    }
    assertEquals(10_000, tracked.recordedBlockCount());
  }

  @Test
  void invalidationDuringScanCannotHideAChangedBlock() {
    NearbyBlockTracker tracker = new NearbyBlockTracker();
    AtomicReference<BlockCache.Region> watched = new AtomicReference<>();
    AtomicInteger reads = new AtomicInteger();
    Position position = new Position(0.5, 64, 0.5);
    BlockPosition first = new BlockPosition(-2, 62, -2);
    BlockCache cache = trackingCache(watched, pos -> {
      if (pos.equals(first) && reads.getAndIncrement() == 0) {
        watched.set(null);
        return BlockCacheEntry.stone();
      }
      return BlockCacheEntry.empty();
    });
    assertEquals(1, sampleAt(tracker, cache, position).size());
    assertSame(Block.AIR, sampleAt(tracker, cache, position).getFirst().block());
  }

  @Test
  void stationarySamplingOnlyScansNormalSurroundings() {
    AtomicInteger accesses = new AtomicInteger();
    BlockCache blockCache = blockCache(position -> {
      accesses.incrementAndGet();
      return BlockCacheEntry.empty();
    });
    BoundingBox playerBox = BoundingBox.fromBounds(
      10.0, 64.0, 20.0,
      10.6, 65.8, 20.6
    );

    NearbyBlockTracker tracker = new NearbyBlockTracker();
    dirtyNearbyBlocks(tracker, blockCache, playerBox);
    accesses.set(0);
    List<BlockUpdate> firstUnchanged = dirtyNearbyBlocks(tracker, blockCache, playerBox);

    int normalScanSize = scanVolume(playerBox, RawVector3d.ZERO, 0.0D);
    assertEquals(normalScanSize, accesses.get());
    assertSame(firstUnchanged, dirtyNearbyBlocks(tracker, blockCache, playerBox),
      "unchanged scans should reuse the empty result");
    assertEquals(2 * normalScanSize, accesses.get());
  }

  @Test
  void recordedBlocksStayStrictlyBoundedDuringLongDistanceTravel() {
    BlockCacheEntry glass = new BlockCacheEntry(
      BlockShapes.originCube(), BlockShapes.originCube(), Material.GLASS, 0
    );
    NearbyBlockTracker tracker = new NearbyBlockTracker();
    AtomicInteger peakRecordedBlocks = new AtomicInteger();
    Map<BlockPosition, BlockCacheEntry> overrides = new HashMap<>();
    BlockCache blockCache = blockCache(position -> {
      // Measure during scans as well as between ticks to catch temporary overshoots.
      peakRecordedBlocks.accumulateAndGet(tracker.recordedBlockCount(), Math::max);
      return overrides.getOrDefault(position, glass);
    });
    Position playerPosition = null;
    for (int step = 0; step < 100; step++) {
      playerPosition = new Position(step * 32.0D + 0.5D, 64.0D, 0.5D);
      assertFalse(sampleAt(tracker, blockCache, playerPosition).isEmpty());
      assertTrue(tracker.recordedBlockCount() <= 10_000);
      assertTrue(sampleAt(tracker, blockCache, playerPosition).isEmpty(),
        "eviction must keep the newest area available for unchanged scans");
    }
    assertEquals(10_000, tracker.recordedBlockCount());
    assertEquals(10_000, peakRecordedBlocks.get());

    BlockPosition changed = new BlockPosition(99 * 32, 64, 0);
    overrides.put(changed, BlockCacheEntry.stone());
    assertEquals(1, sampleAt(tracker, blockCache, playerPosition).size());
    assertEquals(10_000, tracker.recordedBlockCount(), "replacing an entry must not evict another");
    overrides.put(changed, BlockCacheEntry.empty());
    List<BlockUpdate> removed = sampleAt(tracker, blockCache, playerPosition);
    assertEquals(1, removed.size());
    assertSame(Block.AIR, removed.getFirst().block());
    assertEquals(9_999, tracker.recordedBlockCount());

    assertFalse(sampleAt(tracker, blockCache, new Position(0.5D, 64.0D, 0.5D)).isEmpty(),
      "evicted positions must be recorded again when revisited");
    assertEquals(10_000, tracker.recordedBlockCount());
  }

  @Test
  void propertyOnlyChangesAreDirty() throws Exception {
    int blockX = 10;
    int blockY = 64;
    int blockZ = 20;
    AtomicReference<BlockCacheEntry> state = new AtomicReference<>(blockState("north"));
    BlockCache blockCache = mutableBlockCacheAt(blockX, blockY, blockZ, state);
    NearbyBlockTracker tracker = new NearbyBlockTracker();
    BoundingBox playerBox = BoundingBox.fromBounds(
      10.0, 64.0, 20.0,
      10.6, 65.8, 20.6
    );

    dirtyNearbyBlocks(tracker, blockCache, playerBox);
    state.set(blockState("south"));
    List<BlockUpdate> updates = dirtyNearbyBlocks(tracker, blockCache, playerBox);

    assertEquals(1, updates.size());
    assertEquals("south", updates.getFirst().block().properties().get("facing"));
  }

  @Test
  void emptyScansDoNotRetainAirBlocks() {
    NearbyBlockTracker tracker = new NearbyBlockTracker();
    BlockCache blockCache = mutableBlockCacheAt(
      Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE,
      new AtomicReference<>(BlockCacheEntry.empty())
    );
    BoundingBox playerBox = BoundingBox.fromBounds(
      10.0, 64.0, 20.0,
      10.6, 65.8, 20.6
    );

    List<BlockUpdate> updates = dirtyNearbyBlocks(tracker, blockCache, playerBox);

    assertTrue(updates.isEmpty());
    assertEquals(0, tracker.recordedBlockCount());
  }

  @Test
  void lookAheadExtendsOnlyTheViewedFacesIncludingUpAndDown() {
    Position position = new Position(0.5D, 64.0D, 0.5D);
    BoundingBox playerBox = playerBoxAt(position);
    RawVector3d[] directions = {
      new RawVector3d(1, 0, 0), new RawVector3d(-1, 0, 0),
      new RawVector3d(0, 1, 0), new RawVector3d(0, -1, 0),
      new RawVector3d(0, 0, 1), new RawVector3d(0, 0, -1)
    };
    BlockPosition[] targets = new BlockPosition[directions.length];
    for (int i = 0; i < directions.length; i++) {
      targets[i] = boundaryTarget(playerBox, directions[i], MAX_LOOK_AHEAD);
    }
    BlockPosition nearby = new BlockPosition(
      floor(position.getX()), floor(position.getY()), floor(position.getZ())
    );
    for (int i = 0; i < directions.length; i++) {
      Set<BlockPosition> blocks = Set.of(nearby, targets[i], targets[i ^ 1]);
      BlockCache cache = blockCache(blockPosition ->
        blocks.contains(blockPosition) ? BlockCacheEntry.stone() : BlockCacheEntry.empty()
      );
      RawVector3d look = directions[i];
      List<BlockUpdate> updates = sampleAt(
        new NearbyBlockTracker(), cache, position, look, MAX_LOOK_AHEAD
      );

      assertEquals(2, updates.size());
      assertTrue(containsUpdateAt(updates, nearby));
      assertTrue(containsUpdateAt(updates, targets[i]));
      assertFalse(containsUpdateAt(updates, targets[i ^ 1]));
    }
  }

  @Test
  void diagonalLookAheadPreservesTheNormalSurroundings() {
    Position position = new Position(0.5D, 64.0D, 0.5D);
    BoundingBox playerBox = playerBoxAt(position);
    RawVector3d look = new RawVector3d(1, 1, -1).normalize();
    Set<BlockPosition> scanned = scanAt(
      new NearbyBlockTracker(), look, MAX_LOOK_AHEAD
    );

    BlockPosition oppositeCorner = boundaryTarget(playerBox, look.scale(-1.0D), 0.0D);
    assertTrue(scanned.contains(boundaryTarget(playerBox, look, MAX_LOOK_AHEAD)));
    assertTrue(scanned.contains(oppositeCorner));
    assertFalse(scanned.contains(offsetAlong(oppositeCorner, look, -1)));
  }

  @Test
  void recentMovementAccumulatesAndDecaysBackToNormalSurroundings() {
    NearbyBlockTracker tracker = new NearbyBlockTracker();
    RawVector3d look = new RawVector3d(0, 0, 1);
    BoundingBox playerBox = playerBoxAt(new Position(0.5D, 64.0D, 0.5D));
    double initialMovement = MAX_LOOK_AHEAD / 4.0D;
    BlockPosition maximumTarget = boundaryTarget(playerBox, look, MAX_LOOK_AHEAD);
    Set<BlockPosition> initial = scanAt(tracker, look, initialMovement);
    assertTrue(initial.contains(boundaryTarget(playerBox, look, initialMovement)));
    assertFalse(initial.contains(maximumTarget));

    Set<BlockPosition> moving = initial;
    for (int tick = 0; tick < decayTicksUntilNormal(); tick++) {
      moving = scanAt(tracker, look, initialMovement);
    }
    assertTrue(moving.contains(maximumTarget));
    Set<BlockPosition> decayed = scanAt(tracker, look, 0.0D);
    Set<BlockPosition> normal = scanAt(new NearbyBlockTracker(), look, 0.0D);
    assertTrue(decayed.size() > normal.size(), "stopping must not immediately discard recent movement");

    for (int tick = 0; tick < decayTicksUntilNormal(); tick++) {
      Set<BlockPosition> next = scanAt(tracker, look, 0.0D);
      assertTrue(decayed.containsAll(next), "extra reach must keep shrinking while stationary");
      decayed = next;
    }
    assertEquals(normal, decayed);
  }

  @Test
  void fasterMovementExtendsTheSearchFurther() {
    RawVector3d look = new RawVector3d(0, 0, 1);
    Set<BlockPosition> slow = scanAt(new NearbyBlockTracker(), look, MAX_LOOK_AHEAD / 4.0D);
    Set<BlockPosition> fast = scanAt(new NearbyBlockTracker(), look, MAX_LOOK_AHEAD);

    assertTrue(fast.containsAll(slow));
    assertTrue(fast.size() > slow.size());
  }

  @Test
  void decayingReachFollowsTheCurrentLookDirection() {
    NearbyBlockTracker tracker = new NearbyBlockTracker();
    BoundingBox playerBox = playerBoxAt(new Position(0.5D, 64.0D, 0.5D));
    RawVector3d initialLook = new RawVector3d(0, 0, 1);
    RawVector3d turnedLook = new RawVector3d(-1, 0, 0);
    scanAt(tracker, initialLook, MAX_LOOK_AHEAD);

    Set<BlockPosition> turned = scanAt(tracker, turnedLook, 0.0D);

    assertTrue(turned.contains(boundaryTarget(playerBox, turnedLook, MAX_LOOK_AHEAD * LOOK_AHEAD_DECAY)));
    assertFalse(turned.contains(boundaryTarget(playerBox, initialLook, MAX_LOOK_AHEAD)));
  }

  @Test
  void largeMovementCannotCreateAnUnboundedScan() {
    RawVector3d look = new RawVector3d(1, 1, 1).normalize();
    Set<BlockPosition> capped = scanAt(new NearbyBlockTracker(), look, MAX_LOOK_AHEAD);
    NearbyBlockTracker tracker = new NearbyBlockTracker();
    for (int tick = 0; tick < 5; tick++) {
      assertEquals(capped, scanAt(tracker, look, 30_000_000.0D));
    }
    assertTrue(capped.size() < 2_000);
  }

  @Test
  void invalidMovementOrLookDirectionKeepsTheNormalScan() {
    int normalScanSize = scanAt(new NearbyBlockTracker(), new RawVector3d(0, 0, 1), 0.0D).size();
    for (double distance : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -1.0D}) {
      assertEquals(normalScanSize, scanAt(new NearbyBlockTracker(), new RawVector3d(0, 0, 1), distance).size());
    }
    assertEquals(
      normalScanSize,
      scanAt(new NearbyBlockTracker(), new RawVector3d(Double.NaN, 0, 1), MAX_LOOK_AHEAD).size()
    );
  }

  @Test
  void expandedSurroundingsReportEnclosedBlocksAndAirTombstones() {
    NearbyBlockTracker tracker = new NearbyBlockTracker();
    Position position = new Position(0.5D, 64.0D, 0.5D);
    RawVector3d look = new RawVector3d(0, 0, 1);
    BoundingBox playerBox = playerBoxAt(position);
    BlockPosition removed = boundaryTarget(playerBox, look, MAX_LOOK_AHEAD);
    AtomicReference<BlockCacheEntry> state = new AtomicReference<>(BlockCacheEntry.stone());
    BlockCache cache = blockCache(block -> block.equals(removed) ? state.get() : BlockCacheEntry.stone());

    List<BlockUpdate> initial = sampleAt(tracker, cache, position, look, MAX_LOOK_AHEAD);
    assertEquals(
      scanVolume(playerBox, look, MAX_LOOK_AHEAD), initial.size(),
      "the entire extended box must be sampled without occlusion filtering"
    );
    state.set(BlockCacheEntry.empty());
    List<BlockUpdate> updates = sampleAt(tracker, cache, position, look, 0.0D);
    assertEquals(1, updates.size());
    assertTrue(containsUpdateAt(updates, removed));
    assertSame(Block.AIR, updates.getFirst().block());
  }

  private static Set<BlockPosition> scanAt(
    NearbyBlockTracker tracker, RawVector3d lookDirection, double movementDistance
  ) {
    Set<BlockPosition> scanned = new HashSet<>();
    BlockCache cache = blockCache(position -> {
      scanned.add(position);
      return BlockCacheEntry.empty();
    });
    sampleAt(tracker, cache, new Position(0.5D, 64.0D, 0.5D), lookDirection, movementDistance);
    return scanned;
  }

  private static List<BlockUpdate> sampleAt(
    NearbyBlockTracker tracker, BlockCache blockCache, Position position
  ) {
    return sampleAt(tracker, blockCache, position, new RawVector3d(0, 0, 1), 0.0D);
  }

  private static List<BlockUpdate> sampleAt(
    NearbyBlockTracker tracker, BlockCache blockCache, Position position,
    RawVector3d lookDirection, double movementDistance
  ) {
    return tracker.dirtyNearbyBlocks(
      blockCache, playerBoxAt(position),
      lookDirection, movementDistance
    );
  }

  private static BoundingBox playerBoxAt(Position position) {
    return BoundingBox.fromBounds(
      position.getX() - 0.3D, position.getY(), position.getZ() - 0.3D,
      position.getX() + 0.3D, position.getY() + 1.8D, position.getZ() + 0.3D
    );
  }

  private static int scanVolume(BoundingBox box, RawVector3d lookDirection, double lookAheadDistance) {
    int sizeX = scanMax(box.maxX, lookDirection.x(), lookAheadDistance)
      - scanMin(box.minX, lookDirection.x(), lookAheadDistance) + 1;
    int sizeY = scanMax(box.maxY, lookDirection.y(), lookAheadDistance)
      - scanMin(box.minY, lookDirection.y(), lookAheadDistance) + 1;
    int sizeZ = scanMax(box.maxZ, lookDirection.z(), lookAheadDistance)
      - scanMin(box.minZ, lookDirection.z(), lookAheadDistance) + 1;
    return sizeX * sizeY * sizeZ;
  }

  private static BlockPosition boundaryTarget(
    BoundingBox box, RawVector3d direction, double lookAheadDistance
  ) {
    return new BlockPosition(
      scanCoordinate(box.minX, box.maxX, direction.x(), lookAheadDistance),
      scanCoordinate(box.minY, box.maxY, direction.y(), lookAheadDistance),
      scanCoordinate(box.minZ, box.maxZ, direction.z(), lookAheadDistance)
    );
  }

  private static int scanCoordinate(
    double minimum, double maximum, double direction, double lookAheadDistance
  ) {
    if (direction < 0.0D) {
      return scanMin(minimum, direction, lookAheadDistance);
    }
    if (direction > 0.0D) {
      return scanMax(maximum, direction, lookAheadDistance);
    }
    return floor((minimum + maximum) * 0.5D);
  }

  private static int scanMin(double minimum, double direction, double lookAheadDistance) {
    return floor(minimum - NEARBY_BLOCK_RADIUS + Math.min(0.0D, direction * lookAheadDistance));
  }

  private static int scanMax(double maximum, double direction, double lookAheadDistance) {
    return floor(maximum + NEARBY_BLOCK_RADIUS + Math.max(0.0D, direction * lookAheadDistance));
  }

  private static BlockPosition offsetAlong(BlockPosition position, RawVector3d direction, int distance) {
    return new BlockPosition(
      position.getX() + (int) Math.signum(direction.x()) * distance,
      position.getY() + (int) Math.signum(direction.y()) * distance,
      position.getZ() + (int) Math.signum(direction.z()) * distance
    );
  }

  private static int decayTicksUntilNormal() {
    return (int) Math.ceil(
      Math.log(MIN_LOOK_AHEAD / MAX_LOOK_AHEAD) / Math.log(LOOK_AHEAD_DECAY)
    ) + 1;
  }

  private static List<BlockUpdate> dirtyNearbyBlocks(
    NearbyBlockTracker tracker, BlockCache blockCache, BoundingBox playerBox
  ) {
    return tracker.dirtyNearbyBlocks(blockCache, playerBox, new RawVector3d(0, 0, 1), 0.0D);
  }


  private static boolean containsUpdateAt(List<BlockUpdate> updates, BlockPosition position) {
    return updates.stream().anyMatch(update ->
      update.position().x() == position.getX()
        && update.position().y() == position.getY()
        && update.position().z() == position.getZ()
    );
  }

  private static BlockCache blockCache(Function<BlockPosition, BlockCacheEntry> stateAt) {
    return trackingCache(null, stateAt);
  }

  private static BlockCache trackingCache(AtomicReference<BlockCache.Region> watched, Function<BlockPosition, BlockCacheEntry> stateAt) {
    return (BlockCache) Proxy.newProxyInstance(
      BlockCache.class.getClassLoader(),
      new Class<?>[]{BlockCache.class},
      (proxy, method, arguments) -> {
        if (watched != null && method.getName().equals("trackRegion")) {
          return watched.getAndSet((BlockCache.Region) arguments[1]) == arguments[0] && arguments[0] != null;
        }
        if (method.getName().equals("stateAt")) {
          return stateAt.apply(new BlockPosition(
            (Integer) arguments[0], (Integer) arguments[1], (Integer) arguments[2]
          ));
        }
        return InvocationHandler.invokeDefault(proxy, method, arguments);
      }
    );
  }

  private static BlockCacheEntry blockState(String facing) throws Exception {
    BlockCacheEntry state = new BlockCacheEntry(
      BlockShapes.emptyShape(),
      BoundingBox.fromBounds(10.25, 64.0, 20.5, 10.75, 65.0, 21.0),
      Material.OAK_STAIRS,
      7
    );
    Map<String, Comparable<?>> properties = new HashMap<>();
    properties.put("waterlogged", false);
    properties.put("facing", facing);
    setResolvedProperties(state, properties);
    return state;
  }

  private static BlockCache mutableBlockCacheAt(
    int blockX, int blockY, int blockZ, AtomicReference<BlockCacheEntry> state
  ) {
    return blockCache(position ->
      position.getX() == blockX && position.getY() == blockY && position.getZ() == blockZ
        ? state.get() : BlockCacheEntry.empty()
    );
  }

  private static void setResolvedProperties(
    BlockCacheEntry state, Map<String, Comparable<?>> properties
  ) throws Exception {
    Field field = BlockCacheEntry.class.getDeclaredField("properties");
    field.setAccessible(true);
    field.set(state, properties);
  }
}

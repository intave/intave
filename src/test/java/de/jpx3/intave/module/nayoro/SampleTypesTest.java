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
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.codec.JsonStreamCodecs;
import de.jpx3.intave.item.ItemEnchantments;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.share.*;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import de.jpx3.intave.world.PacketTerrain;
import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static de.jpx3.intave.module.nayoro.NearbyBlockTracker.*;
import static de.jpx3.intave.share.ClientMath.floor;
import static org.junit.jupiter.api.Assertions.*;

final class SampleTypesTest {
  private static final BlockState AIR = Blocks.AIR.defaultBlockState();
  private static final BlockState STONE = Blocks.get(Material.STONE).defaultBlockState();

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
    var worn = new Inventory.Item("BOW", 1, InventoryItemCategory.BOW, false, 1, 1, 0.0F);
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
  void blockIncludesNamePropertiesAndNormalizedCollisionShape() {
    BlockState state = blockState("north");
    BlockShape collision = BoundingBox.fromBounds(10.25, 64.0, 20.5, 10.75, 65.0, 21.0);

    Block converted = SampleTypes.block(state, collision, 10, 64, 20);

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
    AtomicReference<BlockState> state = new AtomicReference<>(STONE);
    BlockView blockView = mutableBlockCacheAt(blockX, blockY, blockZ, state);
    NearbyBlockTracker tracker = new NearbyBlockTracker();
    BoundingBox playerBox = BoundingBox.fromBounds(
      10.0, 64.0, 20.0,
      10.6, 65.8, 20.6
    );

    List<BlockUpdate> initial = dirtyNearbyBlocks(tracker, blockView, playerBox);
    List<BlockUpdate> unchanged = dirtyNearbyBlocks(tracker, blockView, playerBox);
    state.set(AIR);
    List<BlockUpdate> removed = dirtyNearbyBlocks(tracker, blockView, playerBox);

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
    AtomicReference<BlockView.Region> watched = new AtomicReference<>();
    AtomicReference<BlockState> state = new AtomicReference<>(STONE);
    List<BlockPosition> reads = new ArrayList<>();
    BlockView cache = trackingCache(watched, pos -> {
      reads.add(pos);
      return pos.equals(target) ? state.get() : AIR;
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

    state.set(AIR);
    watched.set(null);
    List<BlockUpdate> changed = sampleAt(tracker, cache, moved);
    assertEquals(volume, reads.size());
    assertEquals(1, changed.size());
    assertSame(Block.AIR, changed.getFirst().block());
    assertTrue(containsUpdateAt(changed, target));

    BlockView replacement = trackingCache(new AtomicReference<>(), pos -> pos.equals(target)
      ? STONE : AIR);
    assertEquals(1, sampleAt(tracker, replacement, moved).size());
  }

  @Test
  void trackedAndFullScansEmitIdenticalUpdatesAcrossTurnsAndEvictions() {
    NearbyBlockTracker full = new NearbyBlockTracker();
    NearbyBlockTracker tracked = new NearbyBlockTracker();
    AtomicReference<BlockView.Region> watched = new AtomicReference<>();
    Set<BlockPosition> air = new HashSet<>();
    Function<BlockPosition, BlockState> states = pos ->
      air.contains(pos) ? AIR : STONE;
    BlockView baseline = blockView(states);
    BlockView optimized = trackingCache(watched, states);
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
    AtomicReference<BlockView.Region> watched = new AtomicReference<>();
    AtomicInteger reads = new AtomicInteger();
    Position position = new Position(0.5, 64, 0.5);
    BlockPosition first = new BlockPosition(-2, 62, -2);
    BlockView cache = trackingCache(watched, pos -> {
      if (pos.equals(first) && reads.getAndIncrement() == 0) {
        watched.set(null);
        return STONE;
      }
      return AIR;
    });
    assertEquals(1, sampleAt(tracker, cache, position).size());
    assertSame(Block.AIR, sampleAt(tracker, cache, position).getFirst().block());
  }

  @Test
  void stationarySamplingOnlyScansNormalSurroundings() {
    AtomicInteger accesses = new AtomicInteger();
    BlockView blockView = blockView(position -> {
      accesses.incrementAndGet();
      return AIR;
    });
    BoundingBox playerBox = BoundingBox.fromBounds(
      10.0, 64.0, 20.0,
      10.6, 65.8, 20.6
    );

    NearbyBlockTracker tracker = new NearbyBlockTracker();
    dirtyNearbyBlocks(tracker, blockView, playerBox);
    accesses.set(0);
    List<BlockUpdate> firstUnchanged = dirtyNearbyBlocks(tracker, blockView, playerBox);

    int normalScanSize = scanVolume(playerBox, RawVector3d.ZERO, 0.0D);
    assertEquals(normalScanSize, accesses.get());
    assertSame(firstUnchanged, dirtyNearbyBlocks(tracker, blockView, playerBox),
      "unchanged scans should reuse the empty result");
    assertEquals(2 * normalScanSize, accesses.get());
  }

  @Test
  void recordedBlocksStayStrictlyBoundedDuringLongDistanceTravel() {
    BlockState glass = Blocks.get(Material.GLASS).defaultBlockState();
    NearbyBlockTracker tracker = new NearbyBlockTracker();
    AtomicInteger peakRecordedBlocks = new AtomicInteger();
    Map<BlockPosition, BlockState> overrides = new HashMap<>();
    BlockView blockView = blockView(position -> {
      // Measure during scans as well as between ticks to catch temporary overshoots.
      peakRecordedBlocks.accumulateAndGet(tracker.recordedBlockCount(), Math::max);
      return overrides.getOrDefault(position, glass);
    });
    Position playerPosition = null;
    for (int step = 0; step < 100; step++) {
      playerPosition = new Position(step * 32.0D + 0.5D, 64.0D, 0.5D);
      assertFalse(sampleAt(tracker, blockView, playerPosition).isEmpty());
      assertTrue(tracker.recordedBlockCount() <= 10_000);
      assertTrue(sampleAt(tracker, blockView, playerPosition).isEmpty(),
        "eviction must keep the newest area available for unchanged scans");
    }
    assertEquals(10_000, tracker.recordedBlockCount());
    assertEquals(10_000, peakRecordedBlocks.get());

    BlockPosition changed = new BlockPosition(99 * 32, 64, 0);
    overrides.put(changed, STONE);
    assertEquals(1, sampleAt(tracker, blockView, playerPosition).size());
    assertEquals(10_000, tracker.recordedBlockCount(), "replacing an entry must not evict another");
    overrides.put(changed, AIR);
    List<BlockUpdate> removed = sampleAt(tracker, blockView, playerPosition);
    assertEquals(1, removed.size());
    assertSame(Block.AIR, removed.getFirst().block());
    assertEquals(9_999, tracker.recordedBlockCount());

    assertFalse(sampleAt(tracker, blockView, new Position(0.5D, 64.0D, 0.5D)).isEmpty(),
      "evicted positions must be recorded again when revisited");
    assertEquals(10_000, tracker.recordedBlockCount());
  }

  @Test
  void legacyFenceChangesAreDirtyEvenWhenOnlyTheNeighborReceivesAPacket() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    var user = PacketTerrain.client(ProtocolVersions.VER_1_8);
    var fence = new BlockPosition(-1, 64, 0);
    PacketTerrain.put(user, fence, Material.OAK_FENCE);
    BlockState initial = user.blocks().stateAt(fence);
    BoundingBox playerBox = BoundingBox.fromBounds(-0.9, 64, 0.2, -0.3, 65.8, 0.8);
    var tracker = new NearbyBlockTracker();
    assertTrue(containsUpdateAt(dirtyNearbyBlocks(tracker, user.blocks(), playerBox), fence));
    assertTrue(dirtyNearbyBlocks(tracker, user.blocks(), playerBox).isEmpty());

    PacketTerrain.put(user, fence.east(), Material.STONE);
    var updates = dirtyNearbyBlocks(tracker, user.blocks(), playerBox);
    assertSame(initial, user.blocks().stateAt(fence));
    assertTrue(containsUpdateAt(updates, fence));
    assertTrue(containsUpdateAt(updates, fence.east()));
    assertTrue(dirtyNearbyBlocks(tracker, user.blocks(), playerBox).isEmpty());
  }

  @Test
  void sneakingOnScaffoldingUpdatesCollisionWithoutATerrainChange() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var scaffold = new BlockPosition(0, 64, 0);
    PacketTerrain.put(user, scaffold, Material.SCAFFOLDING);
    long revision = user.world().terrainRevision();
    var movement = user.meta().movement();
    movement.setPosition(0.5, 65, 0.5);
    BoundingBox playerBox = playerBoxAt(movement.position());
    var tracker = new NearbyBlockTracker();
    var first = dirtyNearbyBlocks(tracker, user.blocks(), playerBox);
    assertFalse(first.getFirst().block().boundingBoxes().isEmpty());
    assertTrue(dirtyNearbyBlocks(tracker, user.blocks(), playerBox).isEmpty());

    movement.setSneaking(true);
    var crouched = dirtyNearbyBlocks(tracker, user.blocks(), playerBox);
    assertEquals(1, crouched.size());
    assertTrue(containsUpdateAt(crouched, scaffold));
    assertEquals("SCAFFOLDING", crouched.getFirst().block().name());
    assertTrue(crouched.getFirst().block().boundingBoxes().isEmpty());
    assertTrue(dirtyNearbyBlocks(tracker, user.blocks(), playerBox).isEmpty());

    movement.setSneaking(false);
    assertEquals(first, dirtyNearbyBlocks(tracker, user.blocks(), playerBox));
    assertEquals(revision, user.world().terrainRevision());
  }

  @Test
  void propertyOnlyChangesAreDirty() {
    int blockX = 10;
    int blockY = 64;
    int blockZ = 20;
    AtomicReference<BlockState> state = new AtomicReference<>(blockState("north"));
    BlockView blockView = mutableBlockCacheAt(blockX, blockY, blockZ, state);
    NearbyBlockTracker tracker = new NearbyBlockTracker();
    BoundingBox playerBox = BoundingBox.fromBounds(
      10.0, 64.0, 20.0,
      10.6, 65.8, 20.6
    );

    dirtyNearbyBlocks(tracker, blockView, playerBox);
    state.set(blockState("south"));
    List<BlockUpdate> updates = dirtyNearbyBlocks(tracker, blockView, playerBox);

    assertEquals(1, updates.size());
    assertEquals("south", updates.getFirst().block().properties().get("facing"));
  }

  @Test
  void emptyScansDoNotRetainAirBlocks() {
    NearbyBlockTracker tracker = new NearbyBlockTracker();
    BlockView blockView = mutableBlockCacheAt(
      Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE,
      new AtomicReference<>(AIR)
    );
    BoundingBox playerBox = BoundingBox.fromBounds(
      10.0, 64.0, 20.0,
      10.6, 65.8, 20.6
    );

    List<BlockUpdate> updates = dirtyNearbyBlocks(tracker, blockView, playerBox);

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
      BlockView cache = blockView(blockPosition ->
        blocks.contains(blockPosition) ? STONE : AIR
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
    AtomicReference<BlockState> state = new AtomicReference<>(STONE);
    BlockView cache = blockView(block -> block.equals(removed) ? state.get() : STONE);

    List<BlockUpdate> initial = sampleAt(tracker, cache, position, look, MAX_LOOK_AHEAD);
    assertEquals(
      scanVolume(playerBox, look, MAX_LOOK_AHEAD), initial.size(),
      "the entire extended box must be sampled without occlusion filtering"
    );
    state.set(AIR);
    List<BlockUpdate> updates = sampleAt(tracker, cache, position, look, 0.0D);
    assertEquals(1, updates.size());
    assertTrue(containsUpdateAt(updates, removed));
    assertSame(Block.AIR, updates.getFirst().block());
  }

  private static Set<BlockPosition> scanAt(
    NearbyBlockTracker tracker, RawVector3d lookDirection, double movementDistance
  ) {
    Set<BlockPosition> scanned = new HashSet<>();
    BlockView cache = blockView(position -> {
      scanned.add(position);
      return AIR;
    });
    sampleAt(tracker, cache, new Position(0.5D, 64.0D, 0.5D), lookDirection, movementDistance);
    return scanned;
  }

  private static List<BlockUpdate> sampleAt(
    NearbyBlockTracker tracker, BlockView blockView, Position position
  ) {
    return sampleAt(tracker, blockView, position, new RawVector3d(0, 0, 1), 0.0D);
  }

  private static List<BlockUpdate> sampleAt(
    NearbyBlockTracker tracker, BlockView blockView, Position position,
    RawVector3d lookDirection, double movementDistance
  ) {
    return tracker.dirtyNearbyBlocks(
      blockView, playerBoxAt(position),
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
    NearbyBlockTracker tracker, BlockView blockView, BoundingBox playerBox
  ) {
    return tracker.dirtyNearbyBlocks(blockView, playerBox, new RawVector3d(0, 0, 1), 0.0D);
  }


  private static boolean containsUpdateAt(List<BlockUpdate> updates, BlockPosition position) {
    return updates.stream().anyMatch(update ->
      update.position().x() == position.getX()
        && update.position().y() == position.getY()
        && update.position().z() == position.getZ()
    );
  }

  private static BlockView blockView(Function<BlockPosition, BlockState> stateAt) {
    return trackingCache(null, stateAt);
  }

  private static BlockView trackingCache(AtomicReference<BlockView.Region> watched, Function<BlockPosition, BlockState> states) {
    return new BlockView() {
      @Override
      public boolean trackRegion(BlockView.Region previous, BlockView.Region next) {
        return watched != null && watched.getAndSet(next) == previous && previous != null;
      }

      @Override
      public BlockState stateAt(int x, int y, int z) {
        return states.apply(new BlockPosition(x, y, z));
      }

      @Override
      public BlockShape collisionShapeAt(BlockState state, int x, int y, int z) {
        return state.isAir() ? BlockShapes.emptyShape() : BlockShapes.cubeAt(x, y, z);
      }
    };
  }

  private static BlockState blockState(String facing) {
    return Blocks.get(Material.OAK_STAIRS).defaultBlockState().withProperties(Map.of("facing", facing));
  }

  private static BlockView mutableBlockCacheAt(
    int blockX, int blockY, int blockZ, AtomicReference<BlockState> state
  ) {
    return blockView(position ->
      position.getX() == blockX && position.getY() == blockY && position.getZ() == blockZ
        ? state.get() : AIR
    );
  }
}

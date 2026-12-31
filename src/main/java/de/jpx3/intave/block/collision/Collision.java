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

package de.jpx3.intave.block.collision;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.block.Block;
import de.jpx3.intave.block.DoorBlock;
import de.jpx3.intave.block.MovingPistonBlock;
import de.jpx3.intave.block.PistonBaseBlock;
import de.jpx3.intave.block.PistonHeadBlock;
import de.jpx3.intave.block.ShulkerBoxBlock;
import de.jpx3.intave.block.TrapDoorBlock;
import de.jpx3.intave.block.collision.entity.StaticEntityCollisions;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.tick.ShulkerBox;
import de.jpx3.intave.block.tick.piston.PistonTick;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.MutableBlockPosition;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.world.WorldHeight;
import de.jpx3.intave.world.section.SectionView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.*;
import java.util.stream.Collector;
import java.util.stream.Collectors;

import static de.jpx3.intave.share.ClientMath.floor;

public final class Collision {
  // usually we collide with 8 blocks, so a limit of 256 comes with a very big margin
  private static final int COLLISION_CHECK_LIMIT = 256;
  private static int OVER_COLLISION_WARNINGS_LEFT = 10;

  public static BlockShape shape(User user, SimulationEnvironment environment, BoundingBox box) {
    return shape(user, environment, box, null);
  }

  public static BlockShape shape(User user, SimulationEnvironment environment, BoundingBox box, Direction noClipPiston) {
    List<BlockShape> shapes = scan(user, environment.immutableView(), box, noClipPiston, Integer.MAX_VALUE, true,
      (list, shape) -> {
        if (list == null) {
          list = new ArrayList<>();
        }
        list.add(shape);
        return list;
      });
    return shapes == null ? BlockShapes.emptyShape() : BlockShapes.merge(shapes);
  }

  public static boolean present(User user, SimulationEnvironment environment, BoundingBox box) {
    return scan(user, environment.immutableView(), box, null, 1, true, (ignored, shape) -> shape) != null;
  }

  public static boolean nonePresent(User user, SimulationEnvironment environment, BoundingBox box) {
    return !present(user, environment, box);
  }

  public static <C, R> R collectCollisionShapes(
    User user, SimulationEnvironment environment, BoundingBox box, int limit,
    Collector<BlockShape, C, R> collector, Supplier<? extends R> ifEmpty
  ) {
    // A caller-supplied accumulator can change terrain between hits.
    BiConsumer<C, BlockShape> accumulator = collector.accumulator();
    C result = scan(user, environment, box, null, limit, false, (container, shape) -> {
      if (container == null) {
        container = collector.supplier().get();
      }
      accumulator.accept(container, shape);
      return container;
    });
    return result == null ? ifEmpty.get() : collector.finisher().apply(result);
  }

  private static <C> C scan(
    User user, SimulationEnvironment environment, BoundingBox box, Direction noClipPiston,
    int limit, boolean stableScan, BiFunction<C, BlockShape, C> add
  ) {
    int checkLimit = scaleAdjustedCollisionLimitOf(user);
    int remaining = checkLimit;
    int hitsRemaining = Math.min(limit, checkLimit);
    C result = null;
    PistonTick pistons = environment.pistonTick();
    List<BlockShape> pistonShapes = pistons == PistonTick.EMPTY
      ? environment.pistonSlimeCollisionShapes(box) : pistons.collisionShapes(box, noClipPiston);
    for (BlockShape shape : pistonShapes) {
      result = add.apply(result, shape);
      if (--hitsRemaining <= 0) {
        warnCollisionLimit(user, limit, checkLimit);
        return result;
      }
    }

    BlockView blocks = user.blocks();
    WorldHeight.Bounds bounds = blocks.heightBounds();
    int minX = floor(box.minX);
    int maxX = floor(box.maxX);
    int minY = Math.max(floor(box.minY) - 1, bounds.minimum);
    int maxY = floor(box.maxY);
    int minZ = floor(box.minZ);
    int maxZ = floor(box.maxZ);
    // Include the block owning a protruding lid. The row below is already scanned.
    for (Map.Entry<BlockPosition, ShulkerBox> entry : environment.shulkerBoxes().entrySet()) {
      BlockPosition position = entry.getKey();
      int x = position.getX();
      int y = position.getY();
      int z = position.getZ();
      if (entry.getValue().intersectsAt(x, y, z, box)) {
        minX = Math.min(minX, x);
        maxX = Math.max(maxX, x);
        maxY = Math.max(maxY, y);
        minZ = Math.min(minZ, z);
        maxZ = Math.max(maxZ, z);
      }
    }
    if (minY > maxY) {
      return result;
    }

    boolean checkEntities = !stableScan || StaticEntityCollisions.hasCollidingEntities(user);
    boolean checkBorder = !stableScan || !blockInsideBorder(environment, minX, minZ)
      || !blockInsideBorder(environment, maxX, maxZ);

    for (int sectionX = minX >> 4; sectionX <= maxX >> 4; ++sectionX) {
      int startX = Math.max(minX, sectionX << 4);
      int endX = Math.min(maxX, (sectionX << 4) + 15);
      for (int sectionZ = minZ >> 4; sectionZ <= maxZ >> 4; ++sectionZ) {
        int startZ = Math.max(minZ, sectionZ << 4);
        int endZ = Math.min(maxZ, (sectionZ << 4) + 15);
        for (int sectionY = minY >> 4; sectionY <= maxY >> 4; ++sectionY) {
          int startY = Math.max(minY, sectionY << 4);
          int endY = Math.min(maxY, (sectionY << 4) + 15);
          SectionView section = blocks.sectionViewAt(sectionX, sectionY, sectionZ);

          if (section == SectionView.AIR && !checkEntities && !checkBorder) {
            remaining -= (endX - startX + 1) * (endZ - startZ + 1) * (endY - startY + 1);
            if (remaining <= 0) {
              return result;
            }
            continue;
          }

          for (int x = startX; x <= endX; ++x) {
            for (int z = startZ; z <= endZ; ++z) {
              boolean border = checkBorder && !blockInsideBorder(environment, x, z) && !playerOutsideBorder(environment);
              int count = Math.min(endY - startY + 1, remaining);
              remaining -= count;
              for (int offset = 0; offset < count; ++offset) {
                int y = startY + offset;
                if (border) {
                  BlockShape cube = BlockShapes.cubeAt(x, y, z);
                  if (cube.intersectsWith(box)) {
                    result = add.apply(result, cube);
                    if (--hitsRemaining <= 0) {
                      warnCollisionLimit(user, limit, checkLimit);
                      return result;
                    }
                    if (!stableScan) {
                      section = blocks.sectionViewAt(sectionX, sectionY, sectionZ);
                    }
                  }
                }
                if (pistons != PistonTick.EMPTY && pistons.replaces(x, y, z)) {
                  continue;
                }

                BlockState state = section.stateAt(x & 15, y & 15, z & 15);
                boolean air = state.material().isAir();
                if (air && !checkEntities) {
                  continue;
                }
                BlockShape shape = air ? StaticEntityCollisions.inducedEntityShape(user, x, y, z)
                  : blocks.collisionShapeAt(environment, state, x, y, z);
                if (shape.intersectsWith(box)) {
                  result = add.apply(result, shape);
                  if (--hitsRemaining <= 0) {
                    warnCollisionLimit(user, limit, checkLimit);
                    return result;
                  }
                  if (!stableScan) {
                    section = blocks.sectionViewAt(sectionX, sectionY, sectionZ);
                  }
                }
              }
              if (remaining == 0) {
                return result;
              }
            }
          }
        }
      }
    }
    return result;
  }

  public static <C, R> R collectCollidingPositions(
    User user,
    BoundingBox playerBox,
    int collisionLimit,
    Collector<Position, C, R> collector
  ) {
    C container = collector.supplier().get();
    BiConsumer<C, Position> accumulator = collector.accumulator();
    Function<C, R> finisher = collector.finisher();
    int minX = floor(playerBox.minX);
    int maxX = floor(playerBox.maxX);
    int minY = floor(playerBox.minY);
    int maxY = floor(playerBox.maxY);
    int minZ = floor(playerBox.minZ);
    int maxZ = floor(playerBox.maxZ);
    BlockView stateAccess = user.blocks();
    WorldHeight.Bounds bounds = stateAccess.heightBounds();
    int ystart = Math.max(minY - 1, bounds.minimum);
    maxY = Math.min(maxY, bounds.maximumExclusive - 1);
    int collisionLimitAdjusted = scaleAdjustedCollisionLimitOf(user);
    int blocksRemaining = collisionLimitAdjusted;
    int collisionsRemaining = Math.min(collisionLimit, collisionLimitAdjusted);
    exit:
    for (int x = minX; x <= maxX; ++x) {
      for (int z = minZ; z <= maxZ; ++z) {
        for (int y = ystart; y <= maxY; ++y) {
          if (blocksRemaining-- <= 0) {
            break exit;
          }
          BlockShape resolve = stateAccess.collisionShapeAt(x, y, z);
          if (resolve.intersectsWith(playerBox)) {
            accumulator.accept(container, new Position(x, y, z));
            if (--collisionsRemaining <= 0) {
              return finisher.apply(container);
            }
          }
        }
      }
    }
    return finisher.apply(container);
  }

  private static void warnCollisionLimit(User user, int requested, int adjusted) {
    if (requested > 64 && --OVER_COLLISION_WARNINGS_LEFT > 0) {
      IntaveLogger.logger().warn(String.format("User %s has exceeded the collision limit of %d.", user.name(), adjusted));
    }
  }

  private static int scaleAdjustedCollisionLimitOf(User user) {
    double scale = user.meta().abilities().scale();
    if (Double.isNaN(scale) || Double.isInfinite(scale)) {
      return COLLISION_CHECK_LIMIT;
    }
    return scale <= 1 ? COLLISION_CHECK_LIMIT : (int) Math.ceil(COLLISION_CHECK_LIMIT * scale);
  }

  private static boolean intersects(
    BoundingBox boundingBox, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
    return boundingBox.maxX > minX
      && boundingBox.minX < maxX
      && (boundingBox.maxY > minY
      && boundingBox.minY < maxY
      && boundingBox.maxZ > minZ
      && boundingBox.minZ < maxZ);
  }

  @Deprecated
  // I suck, please remove
  public static List<BoundingBox> __INVALID__resolveBoxes__OnlyForBoxIntersectionChecks__(
    User user, BoundingBox playerBoundingBox
  ) {
    int minX = floor(playerBoundingBox.minX);
    int maxX = floor(playerBoundingBox.maxX + 1.0D);
    int minY = floor(playerBoundingBox.minY);
    int maxY = floor(playerBoundingBox.maxY + 1.0D);
    int minZ = floor(playerBoundingBox.minZ);
    int maxZ = floor(playerBoundingBox.maxZ + 1.0D);
    List<BoundingBox> resolvedBoundingBoxes = null;
    MovementMetadata movementData = user.meta().movement();
    boolean outsideBorderLast = movementData.outsideBorder;
    boolean outsideBorderCurrent = playerOutsideBorder(movementData);
    if (outsideBorderLast && outsideBorderCurrent) {
      movementData.outsideBorder = false;
    } else if (!outsideBorderLast && !outsideBorderCurrent) {
      movementData.outsideBorder = true;
    }
    BlockView stateAccess = user.blocks();
    int ystart = Math.max(minY - 1, stateAccess.heightBounds().minimum);
    maxY = Math.min(maxY, stateAccess.heightBounds().maximumExclusive);
    int blockRemaining = scaleAdjustedCollisionLimitOf(user);
    exit:
    for (int chunkx = minX >> 4; chunkx <= maxX - 1 >> 4; ++chunkx) {
      int chunkXPos = chunkx << 4;
      for (int chunkz = minZ >> 4; chunkz <= maxZ - 1 >> 4; ++chunkz) {
        if (!stateAccess.isChunkLoaded(chunkx, chunkz)) {
          continue;
        }
        int chunkZPos = chunkz << 4;
        int xstart = Math.max(minX, chunkXPos);
        int zstart = Math.max(minZ, chunkZPos);
        int xend = Math.min(maxX, chunkXPos + 16);
        int zend = Math.min(maxZ, chunkZPos + 16);
        // Movement validation reports the first intersection in X, Z, Y order.
        for (int x = xstart; x < xend; ++x) {
          for (int z = zstart; z < zend; ++z) {
            for (int y = ystart; y < maxY;) {
              SectionView section = stateAccess.sectionViewAt(chunkx, y >> 4, chunkz);
              int endY = Math.min(maxY - 1, y | 15);
              for (; y <= endY; ++y) {
                if (blockRemaining-- <= 0) {
                  break exit;
                }
                BlockState state = section.stateAt(x & 15, y & 15, z & 15);
                BlockShape blockShape = ignoreIntersection(state, movementData)
                  ? BlockShapes.emptyShape() : stateAccess.collisionShapeAt(movementData, state, x, y, z);
                boolean blockOutsideBorder = !blockInsideBorder(user.meta().movement(), x, z);
                if (blockOutsideBorder && !movementData.outsideBorder) {
                  if (resolvedBoundingBoxes == null) {
                    resolvedBoundingBoxes = new ArrayList<>();
                  }
                  resolvedBoundingBoxes.add(new BoundingBox(x, y, z, x + 1, y, z + 1));
                }
                if (blockShape != null && !blockShape.isEmpty()) {
                  if (blockShape.intersectsWith(playerBoundingBox)) {
                    if (resolvedBoundingBoxes == null) {
                      resolvedBoundingBoxes = new ArrayList<>(blockShape.elementaryBoxes());
                    } else {
                      resolvedBoundingBoxes.addAll(blockShape.elementaryBoxes());
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
    if (resolvedBoundingBoxes == null) {
      resolvedBoundingBoxes = Collections.emptyList();
    } else {
      resolvedBoundingBoxes.removeIf(boundingBox -> !boundingBox.intersectsWith(playerBoundingBox));
      if (resolvedBoundingBoxes.isEmpty()) {
        resolvedBoundingBoxes = Collections.emptyList();
      }
    }
    return resolvedBoundingBoxes;
  }

  private static boolean ignoreIntersection(BlockState state, MovementMetadata movement) {
    Block block = state.block();
    if (state.material().isAir() || block instanceof DoorBlock || block instanceof TrapDoorBlock || block instanceof ShulkerBoxBlock) {
      return true;
    }
    return movement.pistonMotionToleranceRemaining() > 0
      && (block instanceof PistonBaseBlock || block instanceof MovingPistonBlock || block instanceof PistonHeadBlock);
  }

  public static boolean blockInsideBorder(SimulationEnvironment environment, double positionX, double positionZ) {
    return environment.border().shape().strictlyInside(positionX, 0, positionZ);
  }

  private static boolean playerOutsideBorder(
    SimulationEnvironment environment
  ) {
    double positionX = environment.verifiedLastPositionX();
    double positionZ = environment.verifiedLastPositionZ();
    return !environment.border().shape().strictlyInside(positionX, 0, positionZ);
  }

  public static boolean playerInImaginaryBlock(
    User user, SimulationEnvironment environment, BlockPosition position, BlockState state
  ) {
    BlockShape shape = state.collisionShape(user, user.world(), position, environment);
    return !shape.isEmpty() && shape.toWorldSpace(position).intersectsWith(environment.boundingBox().shrink(0.05));
  }

  public static boolean nearSolidBlock(User user, BoundingBox boundingBox) {
    return rasterizedTypeSearch(user, boundingBox, material -> {
      return !material.isLiquid() && !material.isAir();
    });
  }

  public static boolean rasterizedTypeSearch(
    User user, BoundingBox boundingBox, Material material
  ) {
    return rasterizedTypeSearch(user, boundingBox, material::equals);
  }

  public static boolean rasterizedTypeSearch(
    User user, BoundingBox boundingBox, Predicate<? super Material> typePredicate
  ) {
    return rasterizedSearch(
      boundingBox, blockPosition -> typePredicate.test(user.blocks().typeAt(blockPosition))
    );
  }

  public static boolean rasterizedTypeEnforcement(
    User user, BoundingBox boundingBox, Predicate<? super Material> typePredicate
  ) {
    return rasterizedEnforcement(
      boundingBox, blockPosition -> typePredicate.test(user.blocks().typeAt(blockPosition))
    );
  }

  public static boolean rasterizedLiquidSearch(
    User user, BoundingBox boundingBox, Predicate<? super Fluid> liquidPredicate
  ) {
    return rasterizedSearch(
      boundingBox, blockPosition -> liquidPredicate.test(user.blocks().fluidAt(blockPosition))
    );
  }

  public static boolean rasterizedLiquidEnforcement(
    User user, BoundingBox boundingBox, Predicate<? super Fluid> liquidPredicate
  ) {
    return rasterizedEnforcement(
      boundingBox, blockPosition -> liquidPredicate.test(user.blocks().fluidAt(blockPosition))
    );
  }

  public static boolean rasterizedLiquidPresentSearch(
    User user, BoundingBox boundingBox
  ) {
    return rasterizedSearch(
      boundingBox, blockPosition -> !user.blocks().fluidAt(blockPosition).isDry()
    );
  }

  public static boolean rasterizedLiquidPresentEnforcement(
    User user, BoundingBox boundingBox
  ) {
    return rasterizedEnforcement(
      boundingBox, blockPosition -> !user.blocks().fluidAt(blockPosition).isDry()
    );
  }

  private final static Collector<Boolean, ?, Boolean> SEARCH_COLLECTOR = Collectors.reducing(false, Boolean::logicalOr);
  private final static Collector<Boolean, ?, Boolean> ENFORCEMENT_COLLECTOR = Collectors.reducing(true, Boolean::logicalAnd);


  public static boolean rasterizedSearch(
    BoundingBox boundingBox, Function<? super MutableBlockPosition, Boolean> predicate
  ) {
    return collectRasterizedCollisions(
      boundingBox, predicate, Boolean::booleanValue, SEARCH_COLLECTOR
    );
  }

  public static boolean rasterizedEnforcement(
    BoundingBox boundingBox, Function<? super MutableBlockPosition, Boolean> predicate
  ) {
    return collectRasterizedCollisions(
      boundingBox, predicate, aBoolean -> !aBoolean, ENFORCEMENT_COLLECTOR
    );
  }

//  private final static ThreadLocal<MutableBlockPosition> TEMPORARY_BLOCK_POSITION = ThreadLocal.withInitial(MutableBlockPosition::new);
//  private final static ThreadLocal<Boolean> reentrantPrevention = ThreadLocal.withInitial(() -> false);

	public static <I, C, R> R collectRasterizedCollisions(
    BoundingBox boundingBox,
    Function<? super MutableBlockPosition, ? extends I> input,
    Predicate<? super I> isFinal,
    Collector<I, C, R> collector
  ) {
//    if (reentrantPrevention.get()) {
//      throw new IllegalStateException("Reentrant rasterized collision collection is not allowed");
//    }
//    reentrantPrevention.set(true);
//    try {
      C container = collector.supplier().get();
      BiConsumer<C, I> accumulator = collector.accumulator();
      Function<C, R> finisher = collector.finisher();
      int minX = floor(boundingBox.minX);
      int minY = floor(boundingBox.minY);
      int minZ = floor(boundingBox.minZ);
      int maxX = floor(boundingBox.maxX);
      int maxY = floor(boundingBox.maxY);
      int maxZ = floor(boundingBox.maxZ);
      MutableBlockPosition blockPosition = new MutableBlockPosition();//TEMPORARY_BLOCK_POSITION.get();
      for (int x = minX; x <= maxX; x++) {
        blockPosition.setX(x);
        for (int y = minY; y <= maxY; y++) {
          blockPosition.setY(y);
          for (int z = minZ; z <= maxZ; z++) {
            blockPosition.setZ(z);
            I apply = input.apply(blockPosition);
            accumulator.accept(container, apply);
            if (isFinal.test(apply)) {
              return finisher.apply(container);
            }
          }
        }
      }
      return finisher.apply(container);
//    } finally {
//      reentrantPrevention.set(false);
//    }
  }
}

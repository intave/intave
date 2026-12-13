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

package de.jpx3.intave.module.dispatch;

import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.test.FakeWorldFactory;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.PistonMoveReaction;
import org.openjdk.jmh.annotations.*;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(3)
public class PistonSnapshotCacheBenchmark {
  @Param({"STONE", "SLIME_BLOCK"})
  public Material movedType;
  private final Block[] pistons = new Block[1024];
  private final UUID worldId = new UUID(0, 1);
  private PistonSnapshotCache cache;
  private List<Block> moved;
  private int index;

  @Setup
  public void setUp() {
    World world = FakeWorldFactory.createWorld((method, args) -> method.equals("getUID") ? worldId : null);
    for (int i = 0; i < pistons.length; i++) pistons[i] = block(world, i, Material.PISTON);
    moved = List.of(block(world, 1, movedType));
    // Measure snapshot capture without the server's native shape lookup.
    cache = new PistonSnapshotCache((block, type) -> BlockShapes.originCube());
  }

  private static Block block(World world, int x, Material type) {
    return (Block) Proxy.newProxyInstance(Block.class.getClassLoader(), new Class<?>[]{Block.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getType" -> type;
        case "getPistonMoveReaction" -> PistonMoveReaction.MOVE;
        case "getWorld" -> world;
        case "getX" -> x;
        case "getY" -> 64;
        case "getZ" -> 0;
        default -> throw new UnsupportedOperationException(method.getName());
      });
  }

  @Benchmark
  public void captureExtension() {
    cache.capture(pistons[index++ & (pistons.length - 1)], moved, true);
  }

  @TearDown
  public void verifySources() {
    int last = (index - 1) & (pistons.length - 1);
    List<BlockPosition> expected = movedType == Material.SLIME_BLOCK ? List.of(new BlockPosition(1, 64, 0)) : List.of();
    if (!cache.lookup(worldId, new BlockPosition(last, 64, 0), true).slimeSources.equals(expected)) {
      throw new AssertionError("Unexpected captured slime sources");
    }
  }
}

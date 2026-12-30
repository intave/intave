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

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.world.PacketTerrain;
import org.bukkit.Location;
import org.openjdk.jmh.annotations.*;

import java.util.List;
import java.util.concurrent.TimeUnit;

@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(3)
public class PistonStructureBenchmark {
  @Param({"STONE", "SLIME_BLOCK"})
  public Material movedType;
  private final BlockPosition piston = new BlockPosition(0, 64, 0);
  private User user;

  @Setup
  public void setUp() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    var world = FakeWorldFactory.createWorld(-64, 320);
    var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    user = UserFactory.createTestUserFor(player, Blocks.LATEST_PROTOCOL);
    PacketTerrain.put(user, piston, Material.PISTON);
    PacketTerrain.put(user, piston.east(), movedType);
    var expected = movedType == Material.SLIME_BLOCK ? List.of(piston.east()) : List.of();
    if (!resolveExtension().equals(expected)) {
      throw new AssertionError("Unexpected slime sources");
    }
  }

  @Benchmark
  public List<BlockPosition> resolveExtension() {
    return PistonStructure.resolve(user, piston, Direction.EAST, true).slimeSources;
  }
}

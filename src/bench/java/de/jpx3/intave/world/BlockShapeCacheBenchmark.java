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

package de.jpx3.intave.world;

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import org.openjdk.jmh.annotations.*;

import java.util.concurrent.TimeUnit;

@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(2)
public class BlockShapeCacheBenchmark {
  @Param({"STONE", "OAK_STAIRS", "OAK_FENCE", "SCAFFOLDING"})
  public Material material;

  private User user;
  private BlockView blocks;
  private SimulationEnvironment environment;

  @Setup
  public void setUp() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    int protocol = material == Material.OAK_FENCE ? ProtocolVersions.VER_1_8 : Blocks.LATEST_PROTOCOL;
    user = PacketTerrain.client(protocol);
    blocks = user.blocks();
    environment = user.meta().movement();
    user.meta().movement().positionY = 65;
    BlockPosition position = new BlockPosition(-1, 64, 0);
    PacketTerrain.put(user, position, material);
    PacketTerrain.put(user, position.east(), Material.STONE);
  }

  @Benchmark
  public BlockShape cachedOutline() {
    return blocks.outlineShapeAt(-1, 64, 0);
  }

  @Benchmark
  public BlockShape uncachedOutline() {
    BlockState state = blocks.stateAt(-1, 64, 0);
    BlockPosition position = new BlockPosition(-1, 64, 0);
    return state.outlineShape(user, user.world(), position, environment).toWorldSpace(position);
  }

  @Benchmark
  public BlockShape cachedCollision() {
    BlockState state = blocks.stateAt(-1, 64, 0);
    return blocks.collisionShapeAt(environment, state, -1, 64, 0);
  }

  @Benchmark
  public BlockShape uncachedCollision() {
    BlockState state = blocks.stateAt(-1, 64, 0);
    BlockPosition position = new BlockPosition(-1, 64, 0);
    return state.collisionShape(user, user.world(), position, environment).toWorldSpace(position);
  }
}

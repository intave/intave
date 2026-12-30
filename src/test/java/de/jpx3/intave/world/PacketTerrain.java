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
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.share.ChunkColumnData;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.ServerProtocolVersion;
import org.junit.jupiter.api.DynamicTest;

import java.util.List;
import java.util.function.IntConsumer;
import java.util.stream.Stream;

public final class PacketTerrain {
  private PacketTerrain() {
  }

  public static Stream<DynamicTest> forEachVersion(IntConsumer check) {
    return Stream.of("1.8.8", "1.12.2", "1.13", "1.16.5", "1.17.1", "1.18.2", "1.21.11", "26.4.1")
      .map(version -> DynamicTest.dynamicTest(version, () -> {
        MinecraftVersion.setCurrent(new MinecraftVersion(version));
        check.accept(ServerProtocolVersion.current());
      }));
  }

  public static User client(int protocol) {
    var world = FakeWorldFactory.createWorld((method, args) -> {
      throw new AssertionError(method);
    });
    var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getWorld" -> world;
      case "getLocation" -> new org.bukkit.Location(world, 0.5, 64.5, 0.5);
      default -> null;
    });
    return UserFactory.createTestUserFor(player, protocol);
  }

  public static Runnable pendingChunk(User user, int x, int z) {
    int protocol = user.protocolVersion();
    var registry = Blocks.forProtocol(Blocks.supportedProtocolVersions().contains(protocol) ? protocol : Blocks.LATEST_PROTOCOL);
    return user.world().stageChunkUpdate(x, z, registry, ChunkColumnData.EMPTY, true);
  }

  public static void put(User user, BlockPosition position, Material type) {
    put(user, position, Blocks.forProtocol(user.protocolVersion()).get(type).defaultBlockState());
  }

  public static void put(User user, BlockPosition position, BlockState state) {
    var registry = Blocks.forProtocol(user.protocolVersion());
    var world = user.world();
    int x = position.getX() >> 4;
    int z = position.getZ() >> 4;
    if (!world.isChunkLoaded(x, z)) {
      world.stageChunkUpdate(x, z, registry, ChunkColumnData.EMPTY, true).run();
    }
    world.stageBlockUpdates(List.of(new BlockUpdate(position, registry.stateId(state)))).run();
  }
}

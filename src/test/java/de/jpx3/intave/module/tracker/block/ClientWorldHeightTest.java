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

package de.jpx3.intave.module.tracker.block;

import com.viaversion.nbt.tag.CompoundTag;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.JoinGamePacket;
import de.jpx3.intave.packet.contract.mutable.MutableRespawnPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.ConfigurationAckWirePacket;
import de.jpx3.intave.packet.wire.connection.HandshakeWirePacket;
import de.jpx3.intave.packet.wire.connection.JoinGameFixture;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.share.ChunkColumnData;
import de.jpx3.intave.share.PalettedContainer;
import de.jpx3.intave.share.PalettedContainerType;
import de.jpx3.intave.share.ChunkSectionData;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Location;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.*;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.packet.wire.connection.JoinGameFixture.dimension;
import static de.jpx3.intave.packet.wire.connection.JoinGameFixture.registryData;
import static org.junit.jupiter.api.Assertions.*;

final class ClientWorldHeightTest {
  @TestFactory
  Stream<DynamicTest> resolvesSectionCoordinatesOnJoinAndRespawn() {
    return IntStream.of(47, 477, 754, 755, 758, 759, 763, 764, 765, 766, 776, 777, 778, 779)
      .mapToObj(protocol -> DynamicTest.dynamicTest("Protocol " + protocol, () -> checkDimension(protocol)));
  }

  private void checkDimension(int protocol) {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    var channel = new EmbeddedChannel();
    var linker = new PacketPerfectSubscriptionLinker();
    try (Binding binding = connect(channel, protocol)) {
      if (protocol >= 764) {
        configure(channel, binding);
      }
      var user = user(binding);
      var world = user.world();
      linker.linkSubscriptionsIn(new BlockUpdateTracker());
      PacketEventBus.dispatch(new PacketSendEvent(user, join(protocol)));
      ChunkSectionData empty = new ChunkSectionData(0, PalettedContainer.single(PalettedContainerType.BLOCK_STATES, 0), null);
      ChunkSectionData section = new ChunkColumnData(List.of(empty, empty)).sections().get(1);
      assertEquals(protocol < 755 ? 1 : -7, section.absoluteSectionY(world.knownDimensionBounds()));
      assertEquals(1, section.relativeSectionY());
      var registry = Blocks.forProtocol(protocol);
      world.stageChunkUpdate(-15, 15, registry, ChunkColumnData.EMPTY, true).run();
      world.stageChunkUpdate(-16, 15, registry, ChunkColumnData.EMPTY, true).run();
      assertTrue(world.isChunkLoaded(-15, 15));
      assertEquals(protocol < 477, world.isChunkLoaded(-16, 15));
      if (protocol < 755) {
        return;
      }

      MutableRespawnPacket respawn = WirePackets.createPlayPacket(RESPAWN, protocol);
      if (protocol < 759) {
        respawn.setDimensionTypeData(dimension(-64));
      } else if (protocol < 766) {
        respawn.setDimensionTypeKey(MinecraftKey.parse("custom:high"));
      } else {
        respawn.setDimensionTypeId(0);
      }
      PacketEventBus.dispatch(new PacketSendEvent(user, respawn, true));
      assertEquals(-7, section.absoluteSectionY(world.knownDimensionBounds()));
      PacketEventBus.dispatch(new PacketSendEvent(user, respawn));
      assertEquals(protocol >= 759 && protocol < 766 ? 3 : -3, section.absoluteSectionY(world.knownDimensionBounds()));
      assertFalse(world.isChunkLoaded(-15, 15));
      world.stageChunkUpdate(16, 0, registry, ChunkColumnData.EMPTY, true).run();
      assertFalse(world.isChunkLoaded(16, 0));
      if (protocol >= 766) {
        respawn.setDimensionTypeId(1);
        PacketEventBus.dispatch(new PacketSendEvent(user, respawn));
        assertNull(world.knownDimensionBounds());
      }
      if (protocol >= 764) {
        PacketEventBus.dispatch(new PacketReceiveEvent(user, new ConfigurationAckWirePacket()));
        assertNull(world.knownDimensionBounds());
      }
    } finally {
      linker.disable();
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void retainsTypesAcrossTagUpdatesAndReplacesThemOnRegistrySync() {
    var channel = new EmbeddedChannel();
    try (Binding binding = connect(channel, 777)) {
      configure(channel, binding);
      var registries = binding.registries();
      acknowledge(channel, binding, PacketType.Client.CONFIGURATION_ACK);
      acknowledge(channel, binding, PacketType.Client.FINISH_CONFIGURATION);
      assertEquals(-128, registries.dimensionTypes().get(2).minimum);

      acknowledge(channel, binding, PacketType.Client.CONFIGURATION_ACK);
      sendDimension(channel, 777, "minecraft:the_nether", null);
      acknowledge(channel, binding, PacketType.Client.FINISH_CONFIGURATION);
      assertEquals(0, registries.dimensionTypes().get(0).minimum);
      assertNull(registries.dimensionTypes().get(2));
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  private static Binding connect(EmbeddedChannel channel, int protocol) {
    channel.pipeline().addLast("via-decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("via-encoder", new ChannelOutboundHandlerAdapter());
    Binding binding = Binding.bind(channel);
    ByteBuf handshake = channel.alloc().buffer();
    WirePackets.encodePacket(ConnectionState.HANDSHAKING,
      new HandshakeWirePacket(protocol, "localhost", 25565, ConnectionState.LOGIN), protocol, handshake);
    assertTrue(channel.writeInbound(handshake));
    channel.<ByteBuf>readInbound().release();
    return binding;
  }

  private static void configure(EmbeddedChannel channel, Binding binding) {
    int protocol = binding.protocolVersion();
    acknowledge(channel, binding, PacketType.Client.LOGIN_ACK);
    if (protocol < 766) {
      ByteBuf registry = registryPacket(channel, protocol);
      COMPOUND_TAG.encode(registry, registryData());
      send(channel, registry);
    } else {
      sendDimension(channel, protocol, "minecraft:overworld_caves", null);
      sendDimension(channel, protocol, "custom:unknown", null);
      sendDimension(channel, protocol, "minecraft:overworld", dimension(-128));
    }
    acknowledge(channel, binding, PacketType.Client.FINISH_CONFIGURATION);
  }

  private static void sendDimension(EmbeddedChannel channel, int protocol, String name, CompoundTag data) {
    ByteBuf packet = registryPacket(channel, protocol);
    VARINT_STRING.encode(packet, "minecraft:dimension_type");
    packet.writeByte(1);
    VARINT_STRING.encode(packet, name);
    packet.writeBoolean(data != null);
    if (data != null) {
      COMPOUND_TAG.encode(packet, data);
    }
    send(channel, packet);
  }

  private static User user(Binding binding) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    return UserFactory.createTestUserFor(player, (u, key) -> switch (key) {
      case "binding" -> binding;
      case "protocolVersion" -> binding.protocolVersion();
      default -> null;
    });
  }

  private static JoinGamePacket join(int protocol) {
    return roundTrip(CLIENTBOUND, LOGIN, protocol, input -> JoinGameFixture.write(input, protocol, 12));
  }

  private static void acknowledge(EmbeddedChannel channel, Binding binding, PacketType.Client type) {
    if (type == PacketType.Client.CONFIGURATION_ACK) {
      ByteBuf start = channel.alloc().buffer();
      VARINT.encode(start, PacketTypeRegistries.clientbound().idOf(ConnectionState.PLAY, PacketType.Server.START_CONFIGURATION, binding.protocolVersion()));
      send(channel, start);
    }
    ByteBuf packet = channel.alloc().buffer();
    VARINT.encode(packet, PacketTypeRegistries.serverbound().idOf(binding.connectionState(), type, binding.protocolVersion()));
    assertTrue(channel.writeInbound(packet));
    channel.<ByteBuf>readInbound().release();
  }

  private static ByteBuf registryPacket(EmbeddedChannel channel, int protocol) {
    ByteBuf packet = channel.alloc().buffer();
    VARINT.encode(packet, PacketTypeRegistries.clientbound().idOf(ConnectionState.CONFIGURATION, REGISTRY_DATA, protocol));
    return packet;
  }

  private static void send(EmbeddedChannel channel, ByteBuf packet) {
    assertTrue(channel.writeOutbound(packet));
    channel.<ByteBuf>readOutbound().release();
  }
}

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

import ac.intave.samples.event.Event;
import ac.intave.samples.event.EventSink;
import ac.intave.samples.event.TimeEvent;
import ac.intave.samples.event.WeatherEvent;
import ac.intave.samples.share.ClockState;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.RespawnPacket;
import de.jpx3.intave.packet.contract.immutable.TimeUpdatePacket;
import de.jpx3.intave.packet.contract.mutable.MutableGameStateChangePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.HandshakeWirePacket;
import de.jpx3.intave.registry.PacketTypeRegistries;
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
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.share.GameStateChangeType.*;
import static org.junit.jupiter.api.Assertions.*;

final class PlayerEnvironmentRecorderTest {
  private static Player player() {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    return FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
  }

  @Test
  void recordsDeliveredWeatherAndRespawnOnTheClientWire() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    User user = UserFactory.createTestUserFor(player(), 776);
    List<Event> events = new ArrayList<>();
    var recorder = new PlayerEnvironmentRecorder((u, event) -> events.add(event));
    var linker = new PacketPerfectSubscriptionLinker();
    linker.linkSubscriptionsIn(recorder);
    try {
      MutableGameStateChangePacket weather = WirePackets.createPlayPacket(GAME_STATE_CHANGE, 776);
      weather.setGameStateChangeType(BEGIN_RAIN);
      RespawnPacket respawn = WirePackets.createPlayPacket(RESPAWN, 776);
      PacketEventBus.dispatch(new PacketSendEvent(user, weather, true));
      PacketEventBus.dispatch(new PacketSendEvent(user, weather));
      PacketEventBus.dispatch(new PacketSendEvent(user, respawn, true));
      assertEquals(1, events.size());
      assertTrue(assertInstanceOf(WeatherEvent.class, events.get(0)).raining());
      PacketEventBus.dispatch(new PacketSendEvent(user, respawn));
      assertEquals(3, events.size());
      assertNull(assertInstanceOf(WeatherEvent.class, events.get(1)).raining());
      assertNull(assertInstanceOf(TimeEvent.class, events.get(2)).time());
    } finally {
      linker.disable();
    }
  }

  @Test
  void recordsOnlyDeliveredDayTimeInBothDayTimeLayouts() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    List<TimeEvent> events = new ArrayList<>();
    var linker = new PacketPerfectSubscriptionLinker();
    linker.linkSubscriptionsIn(new PlayerEnvironmentRecorder((u, event) -> events.add((TimeEvent) event)));
    try {
      for (int protocol : new int[]{47, 774}) {
        User user = UserFactory.createTestUserFor(player(), protocol);
        TimeUpdatePacket time = roundTrip(CLIENTBOUND, UPDATE_TIME, protocol, b -> {
          b.writeLong(42).writeLong(-1);
          if (protocol == 774) b.writeBoolean(true);
        });
        PacketEventBus.dispatch(new PacketSendEvent(user, time, true));
        PacketEventBus.dispatch(new PacketSendEvent(user, time));
      }
      assertEquals(2, events.size());
      assertEquals(1L, events.get(0).time());
      assertFalse(events.get(0).ticking());
      assertEquals(-1L, events.get(1).time());
      assertTrue(events.get(1).ticking());
    } finally {
      linker.disable();
    }
  }

  @Test
  void recordsClockNamesFromTheClientsConfiguration() throws ReflectiveOperationException {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    int protocol = 777;
    var channel = new EmbeddedChannel();
    channel.pipeline().addLast("via-decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("via-encoder", new ChannelOutboundHandlerAdapter());
    List<Event> events = new ArrayList<>();
    var linker = new PacketPerfectSubscriptionLinker();
    linker.linkSubscriptionsIn(new PlayerEnvironmentRecorder((u, event) -> events.add(event)));
    try (Binding binding = Binding.bind(channel)) {
      ByteBuf handshake = channel.alloc().buffer();
      WirePackets.encodePacket(ConnectionState.HANDSHAKING, new HandshakeWirePacket(protocol, "localhost", 25565, ConnectionState.LOGIN), protocol, handshake);
      assertTrue(channel.writeInbound(handshake));
      channel.<ByteBuf>readInbound().release();
      acknowledge(channel, binding, PacketType.Client.LOGIN_ACK);
      sendRegistryEntries(channel, binding, "minecraft:world_clock", true, "custom:moon", "overworld");
      sendRegistryEntries(channel, binding, "world_clock", false, "custom:fixed");
      acknowledge(channel, binding, PacketType.Client.FINISH_CONFIGURATION);

      User user = UserFactory.createTestUserFor(player(), (u, key) -> switch (key) {
        case "binding" -> binding;
        case "protocolVersion" -> protocol;
        default -> null;
      });
      var boundUser = Binding.class.getDeclaredField("user");
      boundUser.setAccessible(true);
      boundUser.set(binding, user);
      ByteBuf time = channel.alloc().buffer();
      VARINT.encode(time, PacketTypeRegistries.clientbound().idOf(ConnectionState.PLAY, UPDATE_TIME, protocol));
      time.writeLong(42).writeByte(2);
      time.writeByte(1).writeByte(25).writeFloat(0.5F).writeFloat(0);
      time.writeByte(0).writeByte(10).writeFloat(0.25F).writeFloat(0.5F);
      assertTrue(channel.writeOutbound(time));
      channel.<ByteBuf>readOutbound().release();
      assertEquals(1, events.size());
      var first = assertInstanceOf(TimeEvent.class, events.get(0));
      assertEquals(25L, first.clocks().get("minecraft:overworld").time());
      assertEquals(10L, first.clocks().get("custom:moon").time());
      assertEquals(0.25F, first.clocks().get("custom:moon").partialTick());
      assertNull(first.time());
      assertEquals("custom:fixed", binding.registries().worldClockName(2));

      acknowledge(channel, binding, PacketType.Client.CONFIGURATION_ACK);
      assertNull(assertInstanceOf(TimeEvent.class, events.get(2)).clocks());
      acknowledge(channel, binding, PacketType.Client.FINISH_CONFIGURATION);
      assertEquals("custom:moon", binding.registries().worldClockName(0));
      acknowledge(channel, binding, PacketType.Client.CONFIGURATION_ACK);
      sendRegistryEntries(channel, binding, "minecraft:worldgen/biome", true, "custom:delta");
      sendRegistryEntries(channel, binding, "minecraft:world_clock", false, "custom:sun");
      acknowledge(channel, binding, PacketType.Client.FINISH_CONFIGURATION);
      assertEquals("custom:sun", binding.registries().worldClockName(0));
      assertNull(binding.registries().worldClockName(1));
    } finally {
      linker.disable();
      channel.finishAndReleaseAll();
    }
  }

  private static void acknowledge(EmbeddedChannel channel, Binding binding, PacketType.Client type) {
    if (type == PacketType.Client.CONFIGURATION_ACK) {
      ByteBuf start = channel.alloc().buffer();
      VARINT.encode(start, PacketTypeRegistries.clientbound().idOf(ConnectionState.PLAY, PacketType.Server.START_CONFIGURATION, binding.protocolVersion()));
      assertTrue(channel.writeOutbound(start));
      channel.<ByteBuf>readOutbound().release();
    }
    ByteBuf packet = channel.alloc().buffer();
    VARINT.encode(packet, PacketTypeRegistries.serverbound().idOf(binding.connectionState(), type, binding.protocolVersion()));
    assertTrue(channel.writeInbound(packet));
    channel.<ByteBuf>readInbound().release();
  }

  private static void sendRegistryEntries(EmbeddedChannel channel, Binding binding, String registry, boolean withData, String... names) {
    ByteBuf packet = channel.alloc().buffer();
    VARINT.encode(packet, PacketTypeRegistries.clientbound().idOf(ConnectionState.CONFIGURATION,
      PacketType.Server.REGISTRY_DATA, binding.protocolVersion()));
    VARINT_STRING.encode(packet, registry);
    VARINT.encode(packet, names.length);
    for (String name : names) {
      VARINT_STRING.encode(packet, name);
      packet.writeBoolean(withData);
      if (withData) packet.writeByte(10).writeByte(0); // Empty unnamed NBT compound.
    }
    assertTrue(channel.writeOutbound(packet));
    channel.<ByteBuf>readOutbound().release();
  }

  @Test
  void emitsUnknownPacketSnapshotsBeforeAttaching() {
    List<Event> events = new ArrayList<>();
    PlayerEnvironmentRecorder recorder = new PlayerEnvironmentRecorder((user, event) -> events.add(event));
    User fallback = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> {
        if (method.getName().equals("hasPlayer")) return false;
        throw new UnsupportedOperationException(method.getName());
      });
    EventSink sink = new EventSink() {
      @Override public void visitAny(Event event) { events.add(event); }
      @Override public String name() { return "test"; }
    };

    recorder.start(fallback, sink, () -> assertEquals(2, events.size()));

    assertNull(((WeatherEvent) events.get(0)).raining());
    assertNull(((TimeEvent) events.get(1)).time());
  }

  @Test
  void combinesIndependentWeatherPacketsAndPreservesFades() {
    PlayerEnvironmentRecorder.State state = new PlayerEnvironmentRecorder.State();
    WeatherEvent start = state.weather(BEGIN_RAIN, 0);
    assertTrue(start.raining());
    assertEquals(0.0F, start.rainLevel());
    state.weather(RAIN_LEVEL_CHANGE, 0.75F);
    WeatherEvent thunder = state.weather(THUNDER_LEVEL_CHANGE, 0.5F);
    assertTrue(thunder.raining());
    assertEquals(0.75F, thunder.rainLevel());
    assertEquals(0.5F, thunder.thunderLevel());
    assertNull(thunder.thundering());
    WeatherEvent stop = state.weather(END_RAIN, 0);
    assertFalse(stop.raining());
    assertEquals(1.0F, stop.rainLevel());
    assertEquals(0.5F, stop.thunderLevel());
    assertEquals(0.0F, start.rainLevel(), "Previously emitted snapshots must not change");
    assertNull(state.weather(CHANGE_GAME_MODE, 1));
    assertNull(state.weather(RAIN_LEVEL_CHANGE, Float.NaN));
    assertNull(state.weather(THUNDER_LEVEL_CHANGE, Float.POSITIVE_INFINITY));
    assertEquals(1.0F, state.weatherSnapshot().rainLevel());
  }

  @Test
  void mergesPartialClockPacketsWithoutSerializingGameTime() {
    PlayerEnvironmentRecorder.State state = new PlayerEnvironmentRecorder.State();
    TimeEvent first = state.time(100L, new TimeEvent(null, null,
      Collections.singletonMap("custom:moon", new ClockState(18000, 0.25F, 0.5F))));
    TimeEvent second = state.time(103L, new TimeEvent(null, null,
      Collections.singletonMap("minecraft:overworld", new ClockState(6000, 0.5F, 0))));

    assertEquals(2, second.clocks().size());
    assertEquals(18001, second.clocks().get("custom:moon").time());
    assertEquals(0.75F, second.clocks().get("custom:moon").partialTick());
    assertEquals(6000, second.clocks().get("minecraft:overworld").time());
    assertEquals(1, first.clocks().size());
    assertEquals(18000, first.clocks().get("custom:moon").time());

    TimeEvent emptyUpdate = state.time(105L, new TimeEvent(null, null, Collections.emptyMap()));
    assertEquals(6000, emptyUpdate.clocks().get("minecraft:overworld").time());
    assertEquals(18002, emptyUpdate.clocks().get("custom:moon").time());
  }

  @Test
  void usesLegacyPlayerTimeAndClearsAllPacketStateOnRespawn() {
    PlayerEnvironmentRecorder.State state = new PlayerEnvironmentRecorder.State();
    state.weather(BEGIN_RAIN, 0);
    state.time(100L, new TimeEvent(18000L, false));

    assertEquals(18000L, state.timeSnapshot().time());
    assertFalse(state.timeSnapshot().ticking());

    state.reset();
    assertNull(state.weatherSnapshot().raining());
    assertNull(state.timeSnapshot().time());
    assertNull(state.timeSnapshot().ticking());
    assertNull(state.timeSnapshot().clocks());
  }
}

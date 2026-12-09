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

import ac.intave.samples.event.ClientMetadataEvent;
import ac.intave.samples.event.EventSink;
import ac.intave.samples.share.ClientSettings;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.payload.PayloadInWirePacket;
import de.jpx3.intave.user.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.CUSTOM_PAYLOAD_IN;
import static de.jpx3.intave.packet.contract.PacketType.Client.SETTINGS;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class ClientMetadataRecorderTest {
  private final Map<User, Set<EventSink>> sinks = new IdentityHashMap<>();
  private final ClientMetadataRecorder recorder = new ClientMetadataRecorder(
    user -> sinks.computeIfAbsent(user, ignored -> new CopyOnWriteArraySet<>()));
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();

  @BeforeEach void link() { linker.linkSubscriptionsIn(recorder); }
  @AfterEach void unlink() { linker.removeSubscriptionsOf(recorder); }

  @Test
  void initialSnapshotUsesOnlyObservedSettingsAndRespectsEachWireLayout() {
    for (int protocol : new int[]{47, 107, 755, 757, 764, 768, 777}) {
      User user = session();
      Packet packet = roundTrip(SERVERBOUND, SETTINGS, protocol, b -> {
        VARINT_STRING.encode(b, "de_de");
        b.writeByte(12).writeByte(1).writeBoolean(false).writeByte(65);
        if (protocol >= 107) b.writeByte(0);
        if (protocol >= 755) b.writeBoolean(false);
        if (protocol >= 757) b.writeBoolean(true);
        if (protocol >= 768) b.writeByte(2);
      });
      receive(null, packet, false);
      receive(user, packet, true);
      Capture live = new Capture();
      recorder.start(user, live);
      assertUnknown(live.events.get(0));
      receive(user, packet, false);
      receive(user, packet, false);
      recorder.start(user, live);
      assertEquals(2, live.events.size());
      ClientSettings expected = new ClientSettings("de_de", 12, ClientSettings.ChatVisibility.SYSTEM, false,
        65, protocol >= 107 ? ClientSettings.MainHand.LEFT : null, protocol >= 755 ? false : null,
        protocol >= 757 ? true : null, protocol >= 768 ? ClientSettings.ParticleStatus.MINIMAL : null);
      assertEquals(expected, live.events.get(1).settings());
      Capture late = new Capture();
      recorder.start(user, late);
      assertEquals(expected, late.events.get(0).settings());
    }
  }

  @Test
  void tracksWitnessedBrandsAndChannelChangesWithoutInventingAHandshakeOrEmptyBaseline() {
    for (int protocol : new int[]{47, 777}) {
      User user = session();
      boolean modern = protocol >= 393;
      String register = modern ? "minecraft:register" : "REGISTER";
      String unregister = modern ? "minecraft:unregister" : "UNREGISTER";
      receive(user, roundTrip(SERVERBOUND, CUSTOM_PAYLOAD_IN, protocol, b -> {
        VARINT_STRING.encode(b, modern ? "minecraft:brand" : "MC|Brand");
        VARINT_STRING.encode(b, "fabric");
      }), false);
      receive(user, channels(register, "mod:b\0mod:a"), false);
      Capture live = new Capture();
      recorder.start(user, live);
      ClientMetadataEvent initial = live.events.get(0);
      assertEquals("fabric", initial.clientBrand());
      assertEquals(List.of("mod:a", "mod:b"), initial.registeredChannels());
      assertNull(initial.handshakeHost());
      assertNull(initial.handshakePort());

      receive(user, channels(register, "mod:a"), false);
      receive(user, channels(unregister, "mod:b"), true);
      receive(user, new PayloadInWirePacket(register, new byte[]{(byte) 0xff}), false);
      assertEquals(1, live.events.size());
      receive(user, channels(unregister, "mod:b"), false);
      assertEquals(List.of("mod:a"), live.events.get(1).registeredChannels());
      receive(user, channels(unregister, "mod:a"), false);
      assertNull(live.events.get(2).registeredChannels());
      assertEquals(List.of("mod:a", "mod:b"), initial.registeredChannels());

      Capture reconnected = new Capture();
      recorder.start(session(), reconnected);
      assertUnknown(reconnected.events.get(0));
    }
  }

  private static PayloadInWirePacket channels(String tag, String names) {
    return new PayloadInWirePacket(tag, names.getBytes(StandardCharsets.UTF_8));
  }

  private static void receive(User user, Packet packet, boolean cancelled) {
    PacketReceiveEvent event = new PacketReceiveEvent(user, packet, cancelled);
    PacketEventBus.dispatch(event);
    assertFalse(event.dirty());
  }

  private static void assertUnknown(ClientMetadataEvent event) {
    assertNull(event.settings());
    assertNull(event.clientBrand());
    assertNull(event.registeredChannels());
    assertNull(event.handshakeHost());
    assertNull(event.handshakePort());
  }

  private static User session() {
    return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class}, (proxy, method, args) -> {
      if (method.getName().equals("hasPlayer")) return true;
      throw new AssertionError("Unexpected user access: " + method.getName());
    });
  }

  private static final class Capture extends EventSink {
    final List<ClientMetadataEvent> events = new ArrayList<>();
    @Override public String name() { return "metadata"; }
    @Override public void visit(ClientMetadataEvent event) { events.add(event); }
  }
}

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

package de.jpx3.intave.module.tracker.player;

import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableEntityEffectPacket;
import de.jpx3.intave.packet.contract.mutable.MutableRemoveEntityEffectPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.player.effect.Effect;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_EFFECT;
import static de.jpx3.intave.packet.contract.PacketType.Server.REMOVE_ENTITY_EFFECT;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class EffectTrackerTest {
  private NativeFeedbackTestSupport feedback;
  private final List<Player> players = new ArrayList<>();

  @BeforeEach
  void linkTracker() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    feedback.linker.linkSubscriptionsIn(new EffectTracker());
  }

  @AfterEach
  void unlinkTracker() throws Exception {
    players.forEach(UserRepository::unregisterUser);
    feedback.close();
  }

  @Test
  void readingSpeedDoesNotActivateAnAbsentEffect() {
    Harness h = client(777);
    var effects = h.user.meta().abilities().potions();
    h.send(ENTITY_EFFECT, h.effect("speed", 0, 100), false);
    assertEquals(0, effects.speed().level());
    assertFalse(effects.has(Effect.SPEED));
    h.acknowledgeNext();
    assertEquals(0, effects.speed().amplifier());
    assertEquals(1, effects.speed().level());
    h.send(REMOVE_ENTITY_EFFECT, h.removal("speed"), false);
    h.acknowledgeNext();
    assertEquals(0, effects.speed().level());
    assertFalse(effects.has(Effect.SPEED));
  }

  @Test
  void effectsAndRemovalsFollowAcknowledgementsInOrder() {
    for (int protocol : new int[]{47, 758, 759, 764, 766, 777}) {
      Harness h = client(protocol);
      var data = h.user.meta().abilities().potions();
      for (String effect : new String[]{"speed", "slowness", "jump_boost"}) {
        h.send(ENTITY_EFFECT, h.effect(effect, 2, 100), false);
      }
      assertEquals(0, data.speed().durationAt(0));
      assertEquals(0, data.slowness().durationAt(0));
      assertEquals(0, data.jumpBoost().durationAt(0));
      h.acknowledgeNext();
      assertEquals(3, data.speed().level());
      assertEquals(100, data.speed().durationAt(0));
      assertEquals(0, data.slowness().durationAt(0));
      h.acknowledgeNext();
      assertEquals(3, data.slowness().level());
      assertEquals(100, data.slowness().durationAt(0));
      h.acknowledgeNext();
      assertEquals(2, data.jumpBoost().amplifier());
      assertEquals(100, data.jumpBoost().durationAt(0));

      for (String effect : new String[]{"speed", "slowness", "jump_boost"}) {
        h.send(REMOVE_ENTITY_EFFECT, h.removal(effect), false);
      }
      assertEquals(100, data.speed().durationAt(0));
      h.acknowledgeNext();
      assertEquals(0, data.speed().level());
      assertEquals(0, data.speed().durationAt(0));
      assertEquals(100, data.slowness().durationAt(0));
      h.acknowledgeNext();
      assertEquals(0, data.slowness().level());
      assertEquals(0, data.slowness().durationAt(0));
      h.acknowledgeNext();
      assertEquals(0, data.jumpBoost().amplifier());
      assertEquals(0, data.jumpBoost().durationAt(0));
      assertTrue(h.pending.isEmpty());
    }
  }

  @Test
  void cancelledPacketsAndOtherEntitiesDoNotScheduleChanges() {
    Harness h = client(777);
    var data = h.user.meta().abilities().potions();
    h.send(ENTITY_EFFECT, h.effect("speed", 2, 100), false);
    h.acknowledgeNext();
    h.send(ENTITY_EFFECT, h.effect("speed", 5, 200), true);
    h.send(REMOVE_ENTITY_EFFECT, h.removal("speed"), true);
    var otherEffect = h.effect("speed", 5, 200);
    otherEffect.setEntityId(13);
    h.send(ENTITY_EFFECT, otherEffect, false);
    var otherRemoval = h.removal("speed");
    otherRemoval.setEntityId(13);
    h.send(REMOVE_ENTITY_EFFECT, otherRemoval, false);
    assertTrue(h.pending.isEmpty());
    assertEquals(3, data.speed().level());
    assertEquals(100, data.speed().durationAt(0));
  }

  @Test
  void feedbackCapturesSentValuesAndPreservesInfiniteDurationHandling() {
    for (int protocol : new int[]{762, 763, 777}) {
      Harness h = client(protocol);
      var effect = h.effect("speed", 4, -1);
      h.send(ENTITY_EFFECT, effect, false);
      effect.setEffectType(MinecraftKey.withDefaultNamespace("slowness"));
      effect.setEffectAmplifier(10);
      effect.setEffectDuration(200);
      h.acknowledgeNext();
      var data = h.user.meta().abilities().potions();
      assertEquals(5, data.speed().level());
      assertEquals(-1, data.speed().durationAt(0));
      var speed = data.speed();
      assertEquals(4, speed.amplifier());
      assertEquals(-1, speed.durationAt(100));
      assertEquals(1, data.size());
      assertEquals(0, data.slowness().durationAt(0));
      var removal = h.removal("speed");
      h.send(REMOVE_ENTITY_EFFECT, removal, false);
      removal.setEffectType(MinecraftKey.withDefaultNamespace("slowness"));
      h.acknowledgeNext();
      assertEquals(0, data.speed().durationAt(0));
      assertTrue(data.isEmpty());
    }
  }

  @Test
  void acknowledgedEffectsDrivePresenceAndAmplifierUntilRemoval() {
    Harness h = client(777);
    var effects = h.user.meta().abilities().potions();
    for (MinecraftKey type : List.of(Effect.LEVITATION, Effect.SLOW_FALLING,
      Effect.DOLPHINS_GRACE, Effect.WEAVING)) {
      h.send(ENTITY_EFFECT, h.effect(type.path(), 0, 20), false);
      h.send(ENTITY_EFFECT, h.effect(type.path(), 3, 10), false);
      h.send(REMOVE_ENTITY_EFFECT, h.removal(type.path()), false);
      assertFalse(effects.has(type));
      h.acknowledgeNext();
      assertEquals(0, effects.get(type).amplifier());
      assertEquals(20, effects.get(type).durationAt(0));
      h.acknowledgeNext();
      assertEquals(3, effects.get(type).amplifier());
      assertEquals(9, effects.get(type).durationAt(1));
      assertEquals(0, effects.get(type).durationAt(20));
      h.acknowledgeNext();
      assertFalse(effects.has(type));
    }
  }

  @Test
  void unmappedRemovalCannotClearAnActiveMovementEffect() {
    Harness h = client(777);
    h.send(ENTITY_EFFECT, h.effect("speed", 2, 100), false);
    h.acknowledgeNext();
    MutableRemoveEntityEffectPacket removal = roundTrip(CLIENTBOUND, REMOVE_ENTITY_EFFECT, 777, buffer -> {
      VARINT.encode(buffer, h.user.player().getEntityId());
      VARINT.encode(buffer, 255);
    });
    h.send(REMOVE_ENTITY_EFFECT, removal, false);
    h.acknowledgeNext();
    var effects = h.user.meta().abilities().potions();
    assertEquals(Set.of(Effect.SPEED), effects.keys());
    assertEquals(3, effects.speed().level());
  }

  @Test
  void unrelatedEffectsLeaveMovementEffectsIntact() {
    Harness h = client(777);
    var data = h.user.meta().abilities().potions();
    h.send(ENTITY_EFFECT, h.effect("speed", 2, 100), false);
    h.acknowledgeNext();
    h.send(ENTITY_EFFECT, h.effect("haste", 4, 200), false);
    h.send(REMOVE_ENTITY_EFFECT, h.removal("haste"), false);
    h.acknowledgeNext();
    assertTrue(data.has(MinecraftKey.withDefaultNamespace("haste")));
    h.acknowledgeNext();
    assertEquals(Set.of(Effect.SPEED), data.keys());
    assertEquals(3, data.speed().level());
    assertEquals(100, data.speed().durationAt(0));
  }

  private Harness client(int protocol) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    UUID id = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      case "getUniqueId" -> id;
      case "getEntityId" -> 12;
      case "getActivePotionEffects" -> throw new AssertionError("Player effects must come from packets");
      default -> null;
    });
    User user = UserFactory.createTestUserFor(player, protocol);
    UserRepository.manuallyRegisterUser(player, user);
    players.add(player);
    return new Harness(user);
  }

  private static final class Harness {
    private final User user;
    private final Queue<Packet> pending = new ArrayDeque<>();

    private Harness(User user) {
      this.user = user;
    }

    private MutableEntityEffectPacket effect(String name, int amplifier, int duration) {
      MutableEntityEffectPacket packet = WirePackets.createPlayPacket(ENTITY_EFFECT, user.protocolVersion());
      packet.setEntityId(12);
      packet.setEffectType(MinecraftKey.withDefaultNamespace(name));
      packet.setEffectAmplifier(amplifier);
      packet.setEffectDuration(duration);
      return packet;
    }

    private MutableRemoveEntityEffectPacket removal(String name) {
      MutableRemoveEntityEffectPacket packet = WirePackets.createPlayPacket(REMOVE_ENTITY_EFFECT, user.protocolVersion());
      packet.setEntityId(12);
      packet.setEffectType(MinecraftKey.withDefaultNamespace(name));
      return packet;
    }

    private void send(PacketType.Server type, Packet packet, boolean cancelled) {
      assertSame(type, packet.type());
      PacketSendEvent event = new PacketSendEvent(user, packet, cancelled);
      List<Packet> sent = PacketEventBus.dispatch(event);
      if (cancelled) {
        assertTrue(sent.isEmpty());
      } else {
        assertSame(packet, sent.get(0));
        pending.addAll(sent.subList(1, sent.size()));
      }
    }

    private void acknowledgeNext() {
      assertFalse(pending.isEmpty(), "Expected a pending acknowledgement");
      var reply = NativeFeedbackTestSupport.acknowledgement(user, pending.remove());
      PacketEventBus.dispatch(reply);
      assertTrue(reply.isCancelled());
    }
  }
}

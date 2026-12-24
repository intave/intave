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

import ac.intave.samples.event.EventSink;
import ac.intave.samples.event.PlayerVitalsEvent;
import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableExperiencePacket;
import de.jpx3.intave.packet.contract.mutable.MutableRespawnPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUpdateHealthPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityStatusWirePacket;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserLocal;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.AbilityMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.*;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.EXPERIENCE;
import static de.jpx3.intave.packet.contract.PacketType.Server.LOGIN;
import static de.jpx3.intave.packet.contract.PacketType.Server.RESPAWN;
import static de.jpx3.intave.packet.contract.PacketType.Server.UPDATE_HEALTH;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class PlayerVitalsTrackerTest {
  @Test
  void invalidatesCachedMaxHealthWhenTheAttributeChanges() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
    AbilityMetadata abilities = new AbilityMetadata(
      FakePlayerFactory.createPlayer((ignored, arguments) -> null), ProtocolMetadata.VER_1_21_4
    );

    assertEquals(20.0, abilities.maxHealth());
    abilities.modifyBaseValue(AttributeType.MAX_HEALTH, 24.0);
    assertEquals(24.0, abilities.maxHealth());
  }

  @Test
  void invalidatesCachedArmorWhenTheAttributesChange() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
    AbilityMetadata abilities = new AbilityMetadata(
      FakePlayerFactory.createPlayer((ignored, arguments) -> null), ProtocolMetadata.VER_1_21_4
    );

    assertEquals(0.0, abilities.armor());
    assertEquals(0.0, abilities.armorToughness());
    abilities.modifyBaseValue(AttributeType.ARMOR, 8.0);
    abilities.modifyBaseValue(AttributeType.ARMOR_TOUGHNESS, 3.0);
    assertEquals(8.0, abilities.armor());
    assertEquals(3.0, abilities.armorToughness());
  }

  @Test
  void combinesAcknowledgedHealthAndExperienceUpdates() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
    AbilityMetadata abilities = new AbilityMetadata(
      FakePlayerFactory.createPlayer((ignored, arguments) -> null), ProtocolMetadata.VER_1_21_4
    );
    abilities.synchronizeExperience(0.25F, 4, 80);

    abilities.synchronizeVitals(13.5F, 7, 1.5F);
    PlayerVitalsEvent afterHealth = PlayerVitalsTracker.event(abilities);
    assertEquals(13.5F, afterHealth.health());
    assertEquals(7, afterHealth.foodLevel());
    assertEquals(1.5F, afterHealth.saturation());
    assertEquals(0.25F, afterHealth.xpProgress());
    assertEquals(4, afterHealth.xpLevel());
    assertEquals(80, afterHealth.totalXp());
    assertEquals(20.0, afterHealth.maxHealth());
    assertEquals(0.0, afterHealth.armor());
    assertEquals(0.0, afterHealth.armorToughness());
    assertNull(afterHealth.absorption());
    assertNull(afterHealth.exhaustion());

    abilities.synchronizeExperience(0.75F, 12, 325);
    PlayerVitalsEvent afterExperience = PlayerVitalsTracker.event(abilities);
    assertEquals(13.5F, afterExperience.health());
    assertEquals(7, afterExperience.foodLevel());
    assertEquals(1.5F, afterExperience.saturation());
    assertEquals(0.75F, afterExperience.xpProgress());
    assertEquals(12, afterExperience.xpLevel());
    assertEquals(325, afterExperience.totalXp());
  }

  @Nested
  class PacketSubscriptions {
    private NativeFeedbackTestSupport feedback;
    private final List<Player> players = new ArrayList<>();
    private final List<PlayerVitalsEvent> emitted = new ArrayList<>();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void linkTrackerAndRecordEvents() throws Exception {
      feedback = new NativeFeedbackTestSupport();
      feedback.linker.linkSubscriptionsIn(new PlayerVitalsTracker());
      Nayoro nayoro = new Nayoro();
      EventSink sink = new EventSink() {
        @Override
        public void visit(PlayerVitalsEvent event) {
          emitted.add(event);
        }

        @Override
        public String name() {
          return "vitals-test";
        }
      };
      Field sinks = Nayoro.class.getDeclaredField("eventSinks");
      sinks.setAccessible(true);
      sinks.set(nayoro, UserLocal.withInitial(() -> Collections.singleton(sink)));
      Field poolField = Modules.class.getDeclaredField("pool");
      poolField.setAccessible(true);
      Object pool = poolField.get(null);
      Field mappings = pool.getClass().getDeclaredField("moduleClassMappings");
      mappings.setAccessible(true);
      ((Map<Class<? extends Module>, Module>) mappings.get(pool)).put(Nayoro.class, nayoro);
    }

    @AfterEach
    void unlinkTracker() throws Exception {
      players.forEach(UserRepository::unregisterUser);
      feedback.close();
    }

    @Test
    void updatesAndEmitsAcknowledgedVitalsInPacketOrder() {
      for (int protocol : new int[]{47, 755, 777}) {
        User user = client(protocol);
        var abilities = user.meta().abilities();
        var movement = user.meta().movement();
        MutableUpdateHealthPacket health = health(user, 13.5F, 7, 1.5F);
        MutableExperiencePacket experience = experience(user, 0.75F, 12, 325);
        Packet healthAck = send(user, UPDATE_HEALTH, health, false).get(1);
        Packet experienceAck = send(user, EXPERIENCE, experience, false).get(1);
        health.setHealth(1);
        health.setFoodLevel(0);
        health.setSaturation(0);
        experience.setProgress(0);
        experience.setLevel(0);
        experience.setTotalExperience(0);
        assertEquals(13.5F, abilities.unsynchronizedHealth);
        assertEquals(7, abilities.unsynchronizedFoodLevel);
        assertEquals(1.5F, abilities.unsynchronizedSaturation);
        assertEquals(20, abilities.health);
        assertEquals(20, abilities.foodLevel);
        assertEquals(4, abilities.experienceLevel);
        assertTrue(movement.isSprinting());
        assertTrue(emitted.isEmpty());

        acknowledge(user, healthAck);
        assertEquals(13.5F, abilities.health);
        assertEquals(7, abilities.foodLevel);
        assertEquals(1.5F, abilities.saturation);
        assertTrue(movement.isSprinting(), "Food above six must preserve sprinting");
        assertEquals(1, emitted.size());
        PlayerVitalsEvent first = emitted.get(0);
        assertEquals(13.5F, first.health());
        assertEquals(7, first.foodLevel());
        assertEquals(1.5F, first.saturation());
        assertEquals(0.25F, first.xpProgress());
        assertEquals(4, first.xpLevel());
        assertEquals(80, first.totalXp());

        acknowledge(user, experienceAck);
        assertEquals(0.75F, abilities.experienceProgress);
        assertEquals(12, abilities.experienceLevel);
        assertEquals(325, abilities.totalExperience);
        assertEquals(2, emitted.size());
        PlayerVitalsEvent second = emitted.get(1);
        assertEquals(13.5F, second.health());
        assertEquals(7, second.foodLevel());
        assertEquals(1.5F, second.saturation());
        assertEquals(0.75F, second.xpProgress());
        assertEquals(12, second.xpLevel());
        assertEquals(325, second.totalXp());
        assertEquals(4, first.xpLevel(), "Earlier emitted snapshots remain unchanged");
        assertEquals(0, user.meta().connection().feedbackQueue().size());
      }
    }

    @Test
    void deathAndRespawnAreImmediateOnTheServerAndAcknowledgedInOrderOnTheClient() {
      for (int protocol : new int[]{47, 755, 777}) {
        User user = client(protocol);
        Packet death = send(user, UPDATE_HEALTH, health(user, 0, 20, 5), false).get(1);
        assertTrue(user.isDeadOnServer());
        assertFalse(user.isDead());
        assertEquals(20, user.meta().abilities().health);
        assertTrue(emitted.isEmpty());

        Packet respawn = WirePackets.createPlayPacket(RESPAWN, protocol);
        assertTrue(send(user, RESPAWN, respawn, true).isEmpty());
        assertTrue(user.isDeadOnServer());
        Packet respawnAck = send(user, RESPAWN, respawn, false).get(1);
        assertFalse(user.isDeadOnServer());
        assertFalse(user.isDead());

        acknowledge(user, death);
        assertEquals(0, emitted.getFirst().health());
        assertTrue(user.isDead());
        assertFalse(user.isDeadOnServer());
        acknowledge(user, respawnAck);
        assertFalse(user.isDead());
        assertFalse(user.isDeadOnServer());
        assertEquals(1, emitted.size());
      }
    }

    @Test
    void respawnHonorsTheClientKeepMaskAndJoinClearsDeath() {
      for (int protocol : new int[]{767, 768, 777}) {
        User user = client(protocol);
        acknowledge(user, send(user, UPDATE_HEALTH, health(user, 0, 20, 5), false).get(1));
        MutableRespawnPacket respawn = WirePackets.createPlayPacket(RESPAWN, protocol);
        respawn.setKeepMask((byte) 2);
        var sent = PacketEventBus.dispatch(new PacketSendEvent(user, respawn));
        assertTrue(user.isDead());
        assertEquals(protocol >= 768, user.isDeadOnServer());
        if (protocol >= 768) {
          assertEquals(1, sent.size());
        } else {
          acknowledge(user, sent.get(1));
        }
        assertEquals(protocol >= 768, user.isDead());

        Packet login = WirePackets.createPlayPacket(LOGIN, protocol);
        assertTrue(send(user, LOGIN, login, true).isEmpty());
        assertEquals(protocol >= 768, user.isDeadOnServer());
        Packet loginAck = send(user, LOGIN, login, false).get(1);
        assertFalse(user.isDeadOnServer());
        assertEquals(protocol >= 768, user.isDead());
        acknowledge(user, loginAck);
        assertFalse(user.isDead());
      }
    }

    @Test
    void onlyLegacyClientsApplyDeathStatusToTheirOwnHealth() {
      for (int protocol : new int[]{47, 498, 573, 777}) {
        User user = client(protocol);
        int self = user.player().getEntityId();
        PacketEventBus.dispatch(new PacketSendEvent(user, new EntityStatusWirePacket(self + 1, (byte) 3)));
        PacketEventBus.dispatch(new PacketSendEvent(user, new EntityStatusWirePacket(self, (byte) 2)));
        Packet death = new EntityStatusWirePacket(self, (byte) 3);
        PacketEventBus.dispatch(new PacketSendEvent(user, death, true));
        assertFalse(user.isDeadOnServer());
        assertEquals(0, user.meta().connection().feedbackQueue().size());
        var sent = PacketEventBus.dispatch(new PacketSendEvent(user, death));
        assertFalse(user.isDead());
        assertEquals(protocol < 573, user.isDeadOnServer());
        if (protocol >= 573) {
          assertEquals(1, sent.size());
          continue;
        }
        acknowledge(user, sent.get(1));
        assertTrue(user.isDead());
        Packet revived = send(user, UPDATE_HEALTH, health(user, 1, 20, 5), false).get(1);
        assertFalse(user.isDeadOnServer());
        assertTrue(user.isDead());
        acknowledge(user, revived);
        assertFalse(user.isDead());
      }
    }

    @Test
    void lowFoodPreservesAcknowledgedSprintForLegacyAttacksUntilMovement() {
      feedback.linker.linkSubscriptionsIn(new MetadataTracker());
      User user = client(47);
      var movement = user.meta().movement();
      movement.setSprinting(false);
      Packet flags = roundTrip(CLIENTBOUND, PacketType.Server.ENTITY_METADATA, 47, b -> {
        VARINT.encode(b, user.player().getEntityId());
        b.writeByte(0).writeByte(8).writeByte(127);
      });
      acknowledge(user, send(user, PacketType.Server.ENTITY_METADATA, flags, false).get(1));
      assertTrue(movement.sprintingAtAttack());
      acknowledge(user, send(user, UPDATE_HEALTH, health(user, 20, 6, 0), false).get(1));
      assertFalse(movement.isSprinting());
      assertTrue(movement.sprintingAtAttack());
      movement.completeClientTick();
      assertFalse(movement.sprintingAtAttack());
    }

    @Test
    void lowFoodStopsSprintingAtAcknowledgementAndRefillingDoesNotRestartIt() {
      for (int protocol : new int[]{47, 755, 777}) {
        for (int food : new int[]{6, 0}) {
          User user = client(protocol);
          var movement = user.meta().movement();
          Packet hungry = send(user, UPDATE_HEALTH, health(user, 18, food, 0), false).get(1);
          Packet refilled = send(user, UPDATE_HEALTH, health(user, 20, 20, 5), false).get(1);
          assertTrue(movement.isSprinting());
          acknowledge(user, hungry);
          assertFalse(movement.isSprinting());
          assertEquals(protocol == 47, movement.sprintingAtAttack());
          assertEquals(food, emitted.get(0).foodLevel());
          assertEquals(20, user.meta().abilities().unsynchronizedFoodLevel);
          assertEquals(5, user.meta().abilities().unsynchronizedSaturation);
          acknowledge(user, refilled);
          assertFalse(movement.isSprinting());
          assertEquals(20, emitted.get(1).foodLevel());
        }
      }
    }

    @Test
    void cancelledPacketsDoNotQueueFeedbackOrEmitVitals() {
      for (int protocol : new int[]{47, 755, 777}) {
        User user = client(protocol);
        assertTrue(send(user, UPDATE_HEALTH, health(user, 0, 0, 0), true).isEmpty());
        assertFalse(user.isDead());
        assertFalse(user.isDeadOnServer());
        assertTrue(send(user, EXPERIENCE, experience(user, 0.75F, 12, 325), true).isEmpty());
        var abilities = user.meta().abilities();
        assertEquals(20, abilities.health);
        assertEquals(20, abilities.foodLevel);
        assertEquals(5, abilities.saturation);
        assertEquals(0.25F, abilities.experienceProgress);
        assertEquals(4, abilities.experienceLevel);
        assertEquals(80, abilities.totalExperience);
        assertTrue(user.meta().movement().isSprinting());
        assertEquals(0, user.meta().connection().feedbackQueue().size());
        assertTrue(emitted.isEmpty());
      }
    }

    private User client(int protocol) {
      emitted.clear();
      var world = FakeWorldFactory.createWorld((name, args) -> null);
      UUID id = UUID.randomUUID();
      var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, 0, 64, 0);
        case "getUniqueId" -> id;
        default -> null;
      });
      User user = UserFactory.createTestUserFor(player, protocol);
      UserRepository.manuallyRegisterUser(player, user);
      players.add(player);
      user.meta().abilities().synchronizeVitals(20, 20, 5);
      user.meta().abilities().synchronizeExperience(0.25F, 4, 80);
      user.meta().movement().setSprinting(true);
      return user;
    }

    private MutableUpdateHealthPacket health(User user, float health, int food, float saturation) {
      return roundTrip(CLIENTBOUND, UPDATE_HEALTH, user.protocolVersion(), b -> {
        b.writeFloat(health);
        VARINT.encode(b, food);
        b.writeFloat(saturation);
      });
    }

    private MutableExperiencePacket experience(User user, float progress, int level, int total) {
      return roundTrip(CLIENTBOUND, EXPERIENCE, user.protocolVersion(), b -> {
        b.writeFloat(progress);
        VARINT.encode(b, level);
        VARINT.encode(b, total);
      });
    }

    private List<Packet> send(User user, PacketType.Server type, Packet packet, boolean cancelled) {
      assertSame(type, packet.type());
      PacketSendEvent event = new PacketSendEvent(user, packet, cancelled);
      List<Packet> sent = PacketEventBus.dispatch(event);
      if (!cancelled) {
        assertEquals(2, sent.size());
        assertSame(packet, sent.get(0));
      }
      return sent;
    }

    private void acknowledge(User user, Packet packet) {
      var reply = NativeFeedbackTestSupport.acknowledgement(user, packet);
      PacketEventBus.dispatch(reply);
      assertTrue(reply.isCancelled());
    }
  }
}

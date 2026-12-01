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

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.check.movement.physics.update.Reduce;
import de.jpx3.intave.entity.size.HitboxSize;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.mutable.MutableArmAnimationPacket;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityUsePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static de.jpx3.intave.check.movement.physics.environment.MoveMetric.ATTACK_REDUCE;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static org.junit.jupiter.api.Assertions.*;

final class AttackDispatcherTest {
  @Test
  void sprintHitsRespectPossibleMissesAndConfirmedCooldownResets() throws ReflectiveOperationException {
    try (var runtime = new NativeFeedbackTestSupport()) {
      MinecraftVersion.setCurrent(new MinecraftVersion("26.1.2"));
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      var world = FakeWorldFactory.createWorld((name, args) -> null);
      var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, 0, 64, 0);
        case "isDead" -> false;
        default -> null;
      });
      User user = UserFactory.createTestUserFor(player, 775);
      UserRepository.manuallyRegisterUser(player, user);
      try {
        var movement = user.meta().movement();
        movement.setSprinting(true);
        user.meta().connection().enterEntity(new Entity(42,
          new EntityTypeData("Player", HitboxSize.playerDefault(), 0, true, 11), true));
        MutableEntityUsePacket attack = WirePackets.createPlayPacket(ATTACK_ENTITY, 775);
        attack.setEntityId(42);
        for (int tick = 0; tick < 5; tick++) dispatch(user, CLIENT_TICK_END);
        dispatch(user, ARM_ANIMATION);
        for (int tick = 0; tick < 4; tick++) dispatch(user, CLIENT_TICK_END);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, ATTACK_ENTITY, attack));
        assertEquals(1, movement.allTickAmbiguousUpdates().size());
        assertFalse(((Reduce) movement.allTickAmbiguousUpdates().get(0)).mandatory());
        movement.recordTickMovement(false, true);
        assertEquals(1, movement.allTickAmbiguousUpdates().size());
        movement.recordTickMovement(true, false);
        assertTrue(movement.allTickAmbiguousUpdates().isEmpty());

        dispatch(user, ARM_ANIMATION); // The swing paired with the hit.
        for (int tick = 0; tick < 4; tick++) dispatch(user, CLIENT_TICK_END);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, ATTACK_ENTITY, attack));
        assertTrue(movement.allTickAmbiguousUpdates().isEmpty());

        for (int tick = 0; tick < 5; tick++) dispatch(user, CLIENT_TICK_END);
        MutableArmAnimationPacket swing = WirePackets.createPlayPacket(ARM_ANIMATION, 775);
        swing.setHand(PlayerHand.OFF_HAND);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, ARM_ANIMATION, swing));
        PacketEventBus.dispatch(new PacketReceiveEvent(user, ATTACK_ENTITY, attack));
        assertTrue(((Reduce) movement.allTickAmbiguousUpdates().get(0)).mandatory());

        for (int tick = 0; tick < 5; tick++) dispatch(user, CLIENT_TICK_END);
        MutableBlockDigPacket dig = WirePackets.createPlayPacket(BLOCK_DIG, 775);
        dig.setAction(PlayerDigAction.ABORT_DESTROY_BLOCK);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, BLOCK_DIG, dig));
        var cooldown = user.meta().attack().attackCooldown();
        assertFalse(cooldown.definitelyCharged(4.0));
        assertTrue(cooldown.possiblyCharged(4.0));
        dig.setAction(PlayerDigAction.STAB);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, BLOCK_DIG, dig));
        assertFalse(cooldown.possiblyCharged(4.0));
      } finally {
        UserRepository.unregisterUser(player);
      }
    }
  }

  @Test
  void usesTheClientsTickBoundaryAndCancelsEntityUseFromDeadPlayers() throws ReflectiveOperationException {
    var version = MinecraftVersion.class.getDeclaredField("currentVersion");
    version.setAccessible(true);
    var previous = version.get(null);
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
    try {
      linker.linkSubscriptionsIn(new AttackDispatcher());
      for (int protocol : new int[]{47, 767, 768, 776, 777}) {
        var world = FakeWorldFactory.createWorld((name, args) -> null);
        var dead = new AtomicBoolean();
        var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
          case "getWorld" -> world;
          case "getLocation" -> new Location(world, 0, 64, 0);
          case "isDead" -> dead.get();
          default -> null;
        });
        User user = UserFactory.createTestUserFor(player, protocol);
        var cooldown = user.meta().attack().attackCooldown();
        user.meta().movement().activeTick(ATTACK_REDUCE);
        dispatch(user, LOOK);
        if (protocol >= 768) {
          assertEquals(0, cooldown.minimumTicksSinceLastAttack());
          assertEquals(0, user.meta().movement().ticksPast(ATTACK_REDUCE));
          dispatch(user, CLIENT_TICK_END);
          assertEquals(1, user.meta().movement().ticksPast(ATTACK_REDUCE));
        } else if (protocol >= 107) {
          dispatch(user, VEHICLE_MOVE);
        }
        assertEquals(1, cooldown.minimumTicksSinceLastAttack());
        MutableEntityUsePacket interact = WirePackets.createPlayPacket(USE_ENTITY, protocol);
        interact.setAction(protocol >= 775 ? EntityUseAction.INTERACT_AT : EntityUseAction.INTERACT);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, USE_ENTITY, interact));
        assertEquals(1, cooldown.minimumTicksSinceLastAttack());

        Client type = protocol >= 775 ? ATTACK_ENTITY : USE_ENTITY;
        MutableEntityUsePacket attack = WirePackets.createPlayPacket(type, protocol);
        attack.setAction(EntityUseAction.ATTACK);
        dead.set(true);
        var cancelled = new PacketReceiveEvent(user, type, attack);
        PacketEventBus.dispatch(cancelled);
        assertTrue(cancelled.isCancelled());
        assertEquals(1, cooldown.minimumTicksSinceLastAttack());
        dead.set(false);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, type, attack));
        assertEquals(0, cooldown.minimumTicksSinceLastAttack());
        dispatch(user, protocol >= 768 ? CLIENT_TICK_END : LOOK);
        dispatch(user, protocol >= 777 ? PUNCH : ARM_ANIMATION);
        assertEquals(protocol == 47 ? 1 : 0, cooldown.minimumTicksSinceLastAttack());
      }
    } finally {
      linker.disable();
      version.set(null, previous);
    }
  }

  private static void dispatch(User user, Client type) {
    PacketEventBus.dispatch(new PacketReceiveEvent(user, type, WirePackets.createPlayPacket(type, user.protocolVersion())));
  }
}

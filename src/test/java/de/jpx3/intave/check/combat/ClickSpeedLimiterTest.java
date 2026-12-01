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

package de.jpx3.intave.check.combat;

import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.MetaCheck;
import de.jpx3.intave.check.combat.ClickSpeedLimiter.ClickSpeedLimiterMeta;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.mutable.MutableEntityUsePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Arrays;

import static de.jpx3.intave.packet.contract.PacketType.Client.ATTACK_ENTITY;
import static de.jpx3.intave.packet.contract.PacketType.Client.USE_ENTITY;
import static org.junit.jupiter.api.Assertions.*;

final class ClickSpeedLimiterTest {
  @Nested
  class EntityUseSubscription {
    private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
    private final ClickSpeedLimiterMeta meta = new ClickSpeedLimiterMeta();

    @BeforeEach
    void link() throws ReflectiveOperationException {
      // The check constructor reads configuration from a running Bukkit plugin.
      var check = (ClickSpeedLimiter) ReflectionFactory.getReflectionFactory()
        .newConstructorForSerialization(ClickSpeedLimiter.class, Object.class.getConstructor()).newInstance();
      field(Check.class, "enabled").setBoolean(check, true);
      field(MetaCheck.class, "metaClass").set(check, ClickSpeedLimiterMeta.class);
      linker.linkSubscriptionsIn(check);
    }

    @AfterEach
    void unlink() {
      linker.disable();
    }

    @Test
    void legacyUseEntityCountsOnlyAttacksEvenWhenCancelled() {
      User user = user(ProtocolMetadata.VER_1_8);
      MutableEntityUsePacket use = WirePackets.createPlayPacket(USE_ENTITY, user.protocolVersion());
      use.setAction(EntityUseAction.INTERACT);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, USE_ENTITY, use));
      assertEquals(0, meta.attackCountArray[0]);

      use.setAction(EntityUseAction.ATTACK);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, USE_ENTITY, use, true));
      assertEquals(1, meta.attackCountArray[0]);
      assertTrue(meta.attacksDuringFlyingPackets.isEmpty());
    }

    @Test
    void modernAttacksAreTimestampedAndFlaggedInteractionsAreCancelled() throws ReflectiveOperationException {
      User user = user(ProtocolMetadata.VER_26_1_1);
      assertFalse(receive(user, ATTACK_ENTITY).isCancelled());
      assertEquals(1, meta.attacksDuringFlyingPackets.size());

      Field lastFlag = field(ClickSpeedLimiterMeta.class, "lastFlag");
      lastFlag.setLong(meta, System.currentTimeMillis());
      assertTrue(receive(user, USE_ENTITY).isCancelled());
      assertEquals(1, meta.attacksDuringFlyingPackets.size());
      assertTrue(receive(user, ATTACK_ENTITY).isCancelled());
      assertEquals(2, meta.attacksDuringFlyingPackets.size());

      lastFlag.setLong(meta, System.currentTimeMillis() - 1000);
      assertFalse(receive(user, USE_ENTITY).isCancelled());
    }

    private User user(int protocol) {
      return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
        (proxy, method, args) -> switch (method.getName()) {
          case "hasPlayer" -> true;
          case "protocolVersion" -> protocol;
          case "checkMetadata" -> {
            assertEquals(ClickSpeedLimiterMeta.class, args[0]);
            yield meta;
          }
          default -> throw new AssertionError(method);
        });
    }

    private PacketReceiveEvent receive(User user, Client type) {
      var event = new PacketReceiveEvent(user, type, WirePackets.createPlayPacket(type, user.protocolVersion()));
      PacketEventBus.dispatch(event);
      return event;
    }

    private Field field(Class<?> owner, String name) throws NoSuchFieldException {
      Field field = owner.getDeclaredField(name);
      field.setAccessible(true);
      return field;
    }
  }

  @Test
  void identifiesLegacyPositionReminderThreshold() {
    assertTrue(ClickSpeedLimiter.isWithinPositionReminderThreshold(
      ProtocolMetadata.VER_1_9, 0.03, 0, 0
    ));
    assertFalse(ClickSpeedLimiter.isWithinPositionReminderThreshold(
      ProtocolMetadata.VER_1_9, Math.nextUp(0.03), 0, 0
    ));
  }

  @Test
  void identifiesModernPositionReminderThreshold() {
    assertTrue(ClickSpeedLimiter.isWithinPositionReminderThreshold(
      ProtocolMetadata.VER_1_18_2, 0.0002, 0, 0
    ));
    assertFalse(ClickSpeedLimiter.isWithinPositionReminderThreshold(
      ProtocolMetadata.VER_1_18_2, Math.nextUp(0.0002), 0, 0
    ));
  }

  @Test
  void redistributesTwentyClicksAcrossPositionReminderInterval() {
    ClickSpeedLimiter.ClickSpeedLimiterMeta meta = new ClickSpeedLimiter.ClickSpeedLimiterMeta();
    meta.lastTickTimeStamp = 0;
    meta.attackArrayIndex = 1;
    for (long timestamp = 50; timestamp <= 1_000; timestamp += 50) {
      meta.attacksDuringFlyingPackets.add(timestamp);
    }

    ClickSpeedLimiter.redistributeAttacks(meta, 1_000, 20);

    assertEquals(20, Arrays.stream(meta.attackCountArray).sum());
    assertEquals(1, meta.attackArrayIndex);
  }

  @Test
  void positionReminderAdvancesTwentyTicksRegardlessOfArrivalTime() {
    ClickSpeedLimiter.ClickSpeedLimiterMeta meta = new ClickSpeedLimiter.ClickSpeedLimiterMeta();
    meta.attackArrayIndex = 7;

    ClickSpeedLimiter.redistributeAttacks(meta, 850, 20);

    assertEquals(7, meta.attackArrayIndex);
  }

  @Test
  void dropsAttacksOutsidePositionReminderWindow() {
    ClickSpeedLimiter.ClickSpeedLimiterMeta meta = new ClickSpeedLimiter.ClickSpeedLimiterMeta();
    Arrays.fill(meta.attackCountArray, 4);
    meta.lastTickTimeStamp = 0;
    meta.attacksDuringFlyingPackets.addAll(Arrays.asList(0L, 1L, 950L, 1_000L));

    ClickSpeedLimiter.redistributeAttacks(meta, 1_000, 20);

    assertEquals(3, Arrays.stream(meta.attackCountArray).sum());
  }
}

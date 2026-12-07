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

package de.jpx3.intave.check.combat.clickpatterns;

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.combat.ClickPatterns;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityUsePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.util.*;

import static de.jpx3.intave.check.combat.clickpatterns.TickAlignedHistoryBlueprint.TickAction.*;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static org.junit.jupiter.api.Assertions.*;

final class ClickPatternsPacketTest {
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private MinecraftVersion savedVersion;
  private ClickPatterns parent;

  @BeforeEach
  void setUp() throws Exception {
    savedVersion = (MinecraftVersion) field(MinecraftVersion.class, "currentVersion").get(null);
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    // The normal check constructor reads its settings from a running Bukkit plugin.
    parent = (ClickPatterns) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(ClickPatterns.class, Object.class.getConstructor()).newInstance();
    field(Check.class, "enabled").set(parent, true);
    field(Check.class, "configurationKey").set(parent, "clickpatterns");
    field(ClickPatterns.class, "decrementer").set(parent, new CheckViolationLevelDecrementer(parent, 1));
    linker.linkSubscriptionsIn(parent);
  }

  @AfterEach
  void tearDown() throws Exception {
    linker.disable();
    field(MinecraftVersion.class, "currentVersion").set(null, savedVersion);
  }

  @Test
  void swingReachesEachIntervalCheckOnceIncludingWhenCancelled() throws Exception {
    User user = user(47);
    var checks = List.of(new Deviation(parent), new Entropy(parent), new Fluctuation(parent),
      new Repetitive(parent), new Kurtosis(parent));
    checks.forEach(linker::linkSubscriptionsIn);
    var swing = new PacketReceiveEvent(user, WirePackets.createPlayPacket(ARM_ANIMATION, 47), true);
    PacketEventBus.dispatch(swing);
    for (var check : checks) {
      var meta = check.metaOf(user);
      assertTrue(field(meta.getClass(), "lastSwing").getLong(meta) > 0);
      // Only the first swing, with no previous timestamp, leaves the sample queue empty.
      assertTrue(((Collection<?>) field(meta.getClass(), "attacks").get(meta)).isEmpty());
    }
    assertTrue(user.meta().violationLevel().violationLevel.containsKey("clickpatterns"));
  }

  @Test
  void fishingRodExemptsOnlySwingsWithTheRodSelectedAndAcknowledged() throws Exception {
    User user = user(47);
    var check = new Kurtosis(parent);
    linker.linkSubscriptionsIn(check);
    var inventory = user.meta().inventory();
    inventory.setHeldItemSlot(1);
    var rod = new ItemStack(MinecraftKey.withDefaultNamespace("fishing_rod"), 1, 47);
    inventory.playerInventory().restoreContents(Collections.singletonMap(1, null));
    Runnable equip = inventory.playerInventory().update(47, 0, false, Map.of(37, rod), false, null);
    var meta = check.metaOf(user);
    var attacks = (Collection<?>) field(meta.getClass(), "attacks").get(meta);
    receive(user, ARM_ANIMATION);
    receive(user, ARM_ANIMATION);
    assertEquals(1, attacks.size());
    equip.run();
    receive(user, ARM_ANIMATION);
    assertTrue(attacks.isEmpty());
    inventory.setHeldItemSlot(0);
    receive(user, ARM_ANIMATION);
    assertEquals(1, attacks.size());
  }

  @Test
  void historyKeepsAttackPrecedenceAndSamplesDigStateAfterDownstreamProcessing() {
    var bursts = new Bursts(parent);
    var equalDelay = new EqualDelay(parent);
    linker.linkSubscriptionsIn(bursts);
    linker.linkSubscriptionsIn(equalDelay);
    User user = user(47);
    var histories = List.of(bursts.metaOf(user), equalDelay.metaOf(user));

    receive(user, ARM_ANIMATION);
    MutableEntityUsePacket use = WirePackets.createPlayPacket(USE_ENTITY, 47);
    use.setAction(EntityUseAction.INTERACT);
    receive(user, USE_ENTITY, use);
    receive(user, FLYING);
    use.setAction(EntityUseAction.ATTACK);
    receive(user, USE_ENTITY, use);
    receive(user, USE_ENTITY, use);
    receive(user, ARM_ANIMATION);
    MutableBlockDigPacket dig = WirePackets.createPlayPacket(BLOCK_DIG, 47);
    dig.setAction(PlayerDigAction.START_DESTROY_BLOCK);
    receive(user, BLOCK_DIG, dig);
    user.meta().attack().inBreakProcess = true;
    // An empty-hand drop is ignored. Its downstream processing must not overwrite the previous dig sample.
    user.meta().inventory().playerInventory().restoreContents(Collections.singletonMap(0, null));
    dig.setAction(PlayerDigAction.DROP_ITEM);
    receive(user, BLOCK_DIG, dig);
    user.meta().attack().inBreakProcess = false;
    receive(user, POSITION);
    dig.setAction(PlayerDigAction.STOP_DESTROY_BLOCK);
    receive(user, BLOCK_DIG, dig);
    receive(user, LOOK);
    receive(user, POSITION_LOOK);

    for (TickAlignedMeta meta : histories) {
      int start = meta.historyLength - 4;
      assertEquals(4, meta.tickCount);
      assertEquals(List.of(CLICK, ATTACK, PLACE, NOTHING), meta.tickActions.subList(start, meta.historyLength));
      assertEquals(List.of(1, 2, 1, 0), meta.tickIntensity.subList(start, meta.historyLength));
      assertEquals(List.of(false, true, false, false), meta.inBlockBreak.subList(start, meta.historyLength));
    }
  }

  @Test
  void modernHistoryAccumulatesActionsUntilTickEndAndRecordsIdleTicks() {
    User user = user(776);
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    var meta = bursts.metaOf(user);
    receive(user, ATTACK_ENTITY);
    assertEquals(0, meta.attacks);
    receive(user, ARM_ANIMATION);
    receive(user, POSITION);
    receive(user, ARM_ANIMATION);
    receive(user, LOOK);
    receive(user, VEHICLE_MOVE);
    assertEquals(0, meta.tickCount);
    receive(user, CLIENT_TICK_END);
    assertEquals(1, meta.tickCount);
    assertEquals(CLICK, meta.tickActions.getLast());
    assertEquals(2, meta.tickIntensity.getLast());
    receive(user, CLIENT_TICK_END);
    assertEquals(2, meta.tickCount);
    assertEquals(NOTHING, meta.tickActions.getLast());
    assertEquals(0, meta.tickIntensity.getLast());
  }

  private User user(int protocol) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    UUID id = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getUniqueId" -> id;
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    return UserFactory.createTestUserFor(player, protocol);
  }

  private static void receive(User user, Client type) {
    receive(user, type, WirePackets.createPlayPacket(type, user.protocolVersion()));
  }

  private static void receive(User user, Client type, Packet packet) {
    assertSame(type, packet.type());
    PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}

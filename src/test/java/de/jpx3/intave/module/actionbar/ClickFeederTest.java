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

package de.jpx3.intave.module.actionbar;

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.tracker.player.InventoryTracker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.immutable.PunchPacket;
import de.jpx3.intave.packet.contract.mutable.MutableAttackEntityPacket;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityUsePacket;
import de.jpx3.intave.packet.contract.mutable.MutableItemUseRequest;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerPositionPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemOnPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.*;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserLocal;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.i18n.Language;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.Function;

import static de.jpx3.intave.module.actionbar.ClickFeeder.TickAction.*;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ClickFeederTest {
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private final ClickFeeder feeder = new ClickFeeder();
  private final List<Function<Language, String>> displays = new ArrayList<>();
  private UUID actionTarget;

  @AfterEach
  void unlink() {
    linker.disable();
  }

  @SuppressWarnings("unchecked")
  private User watchedUser(int clientProtocol) {
    linker.linkSubscriptionsIn(feeder);
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    User user = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
      case "protocolVersion" -> clientProtocol;
      default -> null;
    });
    return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "anyActionSubscriptions" -> true;
        case "actionTarget" -> actionTarget;
        case "pushActionDisplayToSubscribers" -> {
          displays.add((Function<Language, String>) args[1]);
          yield null;
        }
        default -> method.invoke(user, args);
      });
  }

  @SuppressWarnings("unchecked")
  private ClickFeeder.ClickBufferData history(User user) throws ReflectiveOperationException {
    var buffers = ClickFeeder.class.getDeclaredField("bufferData");
    buffers.setAccessible(true);
    return ((UserLocal<ClickFeeder.ClickBufferData>) buffers.get(feeder)).get(user);
  }

  private void receive(User user, Client type) {
    Packet packet = WirePackets.createPlayPacket(type, user.protocolVersion());
    PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
  }

  @Test
  void viewersShareClickDataButReadTheDisplayInTheirOwnLanguage() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    User target = watchedUser(47);
    var buffer = history(target);
    for (int i = 0; i < 41; i++) receive(target, FLYING);
    assertEquals("§7Intave CPS-Anzeige", displays.get(0).apply(Language.GERMAN));
    assertEquals("§7Intave Recordbar Display", displays.get(0).apply(Language.ENGLISH));
    assertEquals("§7空手按 Q 切换视图", displays.get(15).apply(Language.SIMPLIFIED_CHINESE));
    var basic = displays.get(40);
    assertEquals("TESTPLAYER | Angriffe/Klicks", ChatColor.stripColor(basic.apply(Language.GERMAN)));
    assertEquals("TESTPLAYER | Attacks/Clicks", ChatColor.stripColor(basic.apply(Language.ENGLISH)));

    buffer.nextTab();
    for (int i = 0; i < 11; i++) receive(target, FLYING);
    var tabs = displays.get(41);
    var legend = displays.get(51);
    assertTrue(legend.apply(Language.GERMAN).contains("C = Klicks, A = Angriffe, P = Platzierungen"));
    assertTrue(legend.apply(Language.RUSSIAN).contains("§a1§7, §e2§7, §c3+ §7за тик"));
    buffer.append(ATTACK, 1);
    buffer.append(CLICK, 2);
    var chart = buffer.buildActionBar();
    assertEquals(chart.apply(Language.ENGLISH), chart.apply(Language.ARABIC));
    assertTrue(chart.apply(Language.GERMAN).contains("1/3 | §eC§aA"));

    buffer.nextTab();
    for (int i = 0; i < 11; i++) receive(target, FLYING);
    assertTrue(displays.get(62).apply(Language.UKRAINIAN).contains("§c6(§7серія§c)"));
    buffer.nextTab();
    var stats = buffer.buildActionBar();
    assertTrue(stats.apply(Language.TRADITIONAL_CHINESE).endsWith("峰度  偏度  標準差"));
    assertTrue(stats.apply(Language.GERMAN).endsWith("Wölbung  Schiefe  Std.-Abw."));

    // A queued update must keep its original tab even after the target changes views.
    assertTrue(tabs.apply(Language.GERMAN).contains("§nVerlauf§7"));
    assertEquals("Basic | History | Streak | Stats", ChatColor.stripColor(tabs.apply(Language.ENGLISH)));
    assertEquals("TESTPLAYER | Angriffe/Klicks", ChatColor.stripColor(basic.apply(Language.GERMAN)));
  }

  @Test
  void countsDelivered263PunchesAtClientTickEnd() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    User user = watchedUser(777);
    PunchPacket punch = roundTrip(SERVERBOUND, PUNCH, 777, payload -> {});
    assertEquals(PlayerHand.MAIN_HAND, punch.hand());
    PacketEventBus.dispatch(new PacketReceiveEvent(user, punch));
    PacketEventBus.dispatch(new PacketReceiveEvent(user, punch, true));
    receive(user, CLIENT_TICK_END);
    assertEquals(CLICK, history(user).actionAtAge(0));
    assertEquals(1, history(user).intensityAtAge(0));
    receive(user, ATTACK_ENTITY);
    receive(user, PUNCH);
    receive(user, CLIENT_TICK_END);
    assertEquals(ATTACK, history(user).actionAtAge(0));
    assertEquals(1, history(user).intensityAtAge(0));
  }

  @Test
  void countsAcceptedAttacksWithBothPacketLayouts() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_2);
    User oldClient = watchedUser(47);
    MutableEntityUsePacket legacy = WirePackets.createPlayPacket(USE_ENTITY, 47);
    legacy.setAction(EntityUseAction.INTERACT);
    PacketEventBus.dispatch(new PacketReceiveEvent(oldClient, legacy));
    legacy.setAction(EntityUseAction.ATTACK);
    PacketEventBus.dispatch(new PacketReceiveEvent(oldClient, legacy));
    receive(oldClient, LOOK);
    assertEquals(ATTACK, history(oldClient).actionAtAge(0));
    assertEquals(1, history(oldClient).intensityAtAge(0));

    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    User modern = watchedUser(776);
    MutableAttackEntityPacket attack = WirePackets.createPlayPacket(ATTACK_ENTITY, 776);
    PacketEventBus.dispatch(new PacketReceiveEvent(modern, attack, true));
    receive(modern, ATTACK_ENTITY);
    receive(modern, POSITION);
    receive(modern, CLIENT_TICK_END);
    assertEquals(ATTACK, history(modern).actionAtAge(0));
    assertEquals(1, history(modern).intensityAtAge(0));
    assertEquals(2, displays.size());
  }

  @Test
  void countsDirectUseOnceOnLegacyAndModernClients() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    for (int protocol : new int[]{47, 776}) {
      User user = watchedUser(protocol);
      MutableUseItemOnPacket block = WirePackets.createPlayPacket(USE_ITEM_ON, protocol);
      block.setDirection(Direction.UP);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, block));
      Client directType = protocol == 47 ? USE_ITEM_ON : USE_ITEM;
      var direct = (Packet & MutableItemUseRequest) WirePackets.createPlayPacket(directType, protocol);
      if (protocol == 47) direct.clearDirection();
      PacketEventBus.dispatch(new PacketReceiveEvent(user, direct, true));
      PacketEventBus.dispatch(new PacketReceiveEvent(user, direct));
      receive(user, protocol == 47 ? FLYING : CLIENT_TICK_END);
      assertEquals(PLACE, history(user).actionAtAge(0));
      assertEquals(1, history(user).intensityAtAge(0));
    }
  }

  @Test
  void capturesBreakStateAfterTheDigAndCyclesTheWatchedTabOnEmptyHandDrop() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    User target = watchedUser(47);
    User viewer = watchedUser(47);
    viewer.meta().inventory().playerInventory().restoreContents(Collections.singletonMap(0, null));
    actionTarget = target.id();
    UserRepository.manuallyRegisterUser(target.player(), target);
    try {
      MutableBlockDigPacket dig = WirePackets.createPlayPacket(BLOCK_DIG, 47);
      dig.setAction(PlayerDigAction.DROP_ITEM);
      PacketEventBus.dispatch(new PacketReceiveEvent(viewer, dig, true));
      PacketEventBus.dispatch(new PacketReceiveEvent(viewer, dig));
      receive(viewer, FLYING);
      assertEquals(NOTHING, history(viewer).actionAtAge(0));

      dig.setAction(PlayerDigAction.START_DESTROY_BLOCK);
      PacketEventBus.dispatch(new PacketReceiveEvent(target, dig));
      target.meta().attack().inBreakProcess = true;
      receive(target, FLYING);
      assertEquals(PLACE, history(target).actionAtAge(0));
      String bar = history(target).buildActionBar().apply(Language.ENGLISH);
      assertTrue(bar.contains(ChatColor.STRIKETHROUGH + "P"), bar);

      dig.setAction(PlayerDigAction.STOP_DESTROY_BLOCK);
      PacketEventBus.dispatch(new PacketReceiveEvent(target, dig));
      target.meta().attack().inBreakProcess = false;
      receive(target, FLYING);
      String latestFirst = history(target).buildActionBar().apply(Language.ENGLISH);
      assertTrue(latestFirst.contains(ChatColor.GREEN + "P" + ChatColor.GREEN + ChatColor.STRIKETHROUGH + "P"), latestFirst);
    } finally {
      UserRepository.unregisterUser(target.player());
    }
  }

  @Test
  void aDropOnlyCountsAsAnEmptyHandActionIfTheHandWasEmptyBeforeThePacket() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    User viewer = watchedUser(47);
    linker.linkSubscriptionsIn(new InventoryTracker());
    var inventory = viewer.meta().inventory();
    inventory.setHeldItemSlot(3);
    MutableBlockDigPacket dig = WirePackets.createPlayPacket(BLOCK_DIG, 47);
    dig.setAction(PlayerDigAction.DROP_ITEM);
    PacketEventBus.dispatch(new PacketReceiveEvent(viewer, dig));
    receive(viewer, FLYING);
    assertEquals(PLACE, history(viewer).actionAtAge(0));

    inventory.playerInventory().restoreContents(Map.of(3, new ItemStack(MinecraftKey.withDefaultNamespace("stone"), 1, 47)));
    PacketEventBus.dispatch(new PacketReceiveEvent(viewer, dig));
    receive(viewer, FLYING);
    assertEquals(PLACE, history(viewer).actionAtAge(0));
    assertTrue(inventory.isKnownEmpty(EquipmentSlot.MAIN_HAND));
    PacketEventBus.dispatch(new PacketReceiveEvent(viewer, dig));
    receive(viewer, FLYING);
    assertEquals(NOTHING, history(viewer).actionAtAge(0));
    assertTrue(inventory.isKnownEmpty(EquipmentSlot.MAIN_HAND));
  }

  @Test
  void onlyDeliveredPlayerTicksAdvanceThePositionReminderHistory() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_2);
    User user = watchedUser(767);
    MutablePlayerPositionPacket position = WirePackets.createPlayPacket(POSITION, 767);
    position.setPosition(new Position(1, 64, 1));
    receive(user, ARM_ANIMATION);
    PacketEventBus.dispatch(new PacketReceiveEvent(user, position, true));
    receive(user, VEHICLE_MOVE);
    assertTrue(displays.isEmpty());
    PacketEventBus.dispatch(new PacketReceiveEvent(user, position));
    assertEquals(CLICK, history(user).actionAtAge(0));
    PacketEventBus.dispatch(new PacketReceiveEvent(user, position));
    assertEquals(CLICK, history(user).actionAtAge(20));
    assertEquals(NOTHING, history(user).actionAtAge(19));
    assertEquals(2, displays.size());
  }

  @Test
  void usesElapsedTimeForLegacyGapsButAdvancesOnceBetweenDistinctPositions() {
    var buffer = new ClickFeeder.ClickBufferData(null);
    MutablePlayerMovement move = WirePackets.createPlayPacket(POSITION, 340);
    MutablePlayerMovement look = WirePackets.createPlayPacket(LOOK, 340);
    move.setPosition(new Position(0, 64, 0));
    buffer.finishTick(move, 340, 1_000, true);

    buffer.recordAttack(1_150);
    buffer.finishTick(look, 340, 1_500, true);
    assertEquals(NOTHING, buffer.actionAtAge(0));
    assertEquals(ATTACK, buffer.actionAtAge(7));

    move.setPosition(new Position(1, 64, 0));
    buffer.finishTick(move, 340, 1_550, true);
    buffer.recordClick(1_600);
    move.setPosition(new Position(2, 64, 0));
    buffer.finishTick(move, 340, 2_000, true);
    assertEquals(CLICK, buffer.actionAtAge(0));
  }

  @Test
  void reconstructsTwentyPositionReminderTicks() {
    ClickFeeder.ClickBufferData buffer = new ClickFeeder.ClickBufferData(null);
    buffer.recordClick(50);
    buffer.recordAttack(50);
    buffer.recordClick(950);
    buffer.recordPlace(950);
    buffer.recordClick(1_000);
    buffer.recordClick(1_000);

    buffer.appendBufferedTicks(1_000, 20);

    assertEquals(ATTACK, buffer.actionAtAge(19));
    assertEquals(1, buffer.intensityAtAge(19));
    assertEquals(PLACE, buffer.actionAtAge(1));
    assertEquals(1, buffer.intensityAtAge(1));
    assertEquals(CLICK, buffer.actionAtAge(0));
    assertEquals(2, buffer.intensityAtAge(0));
    assertEquals(NOTHING, buffer.actionAtAge(18));
  }

  @Test
  void excludesActionsOlderThanPositionReminderWindow() {
    ClickFeeder.ClickBufferData buffer = new ClickFeeder.ClickBufferData(null);
    buffer.recordAttack(0);

    buffer.appendBufferedTicks(1_000, 20);

    for (int age = 0; age < 20; age++) {
      assertEquals(NOTHING, buffer.actionAtAge(age));
      assertEquals(0, buffer.intensityAtAge(age));
    }
  }
}

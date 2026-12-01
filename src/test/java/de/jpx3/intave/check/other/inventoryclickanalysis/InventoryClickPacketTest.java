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

package de.jpx3.intave.check.other.inventoryclickanalysis;

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.other.InventoryClickAnalysis;
import de.jpx3.intave.item.HashedItemStack;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.packet.contract.immutable.WindowClickHeaderPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.WindowClickType;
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
import java.util.List;
import java.util.Map;
import java.util.Set;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.WINDOW_CLICK;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.share.WindowClickType.*;
import static org.junit.jupiter.api.Assertions.*;

final class InventoryClickPacketTest {
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private InventoryClickAnalysis check;
  private MinecraftVersion previousVersion;

  @BeforeEach
  void setUp() throws Exception {
    previousVersion = (MinecraftVersion) field(MinecraftVersion.class, "currentVersion").get(null);
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    check = (InventoryClickAnalysis) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(InventoryClickAnalysis.class, Object.class.getConstructor()).newInstance();
    field(Check.class, "enabled").setBoolean(check, true);
  }

  @AfterEach
  void tearDown() throws Exception {
    linker.disable();
    field(MinecraftVersion.class, "currentVersion").set(null, previousVersion);
  }

  @Test
  void samplesLegacyClickedItemsAndModernFullAndHashedCursorItems() throws Exception {
    var analyzer = new RegrDelayAnalyzer(check);
    linker.linkSubscriptionsIn(analyzer);
    for (int protocol : new int[]{47, 755, 769, 770, 777}) {
      User user = user(protocol);
      var history = (List<?>) field(RegrDelayAnalyzer.ClickDelayMeta.class, "slotTime").get(analyzer.metaOf(user));
      click(user, 0, 1, PICKUP, "stone");
      click(user, 0, 2, PICKUP, "stone");
      click(user, 0, 3, PICKUP, "apple");
      click(user, 0, 4, QUICK_MOVE, "apple");
      click(user, 0, 5, THROW, "apple", true);
      click(user, 0, 6, SWAP, "stone");
      click(user, 0, 7, QUICK_CRAFT, "apple");
      click(user, 0, 8, PICKUP, null);
      click(user, 0, -999, THROW, "stone");
      click(user, 0, 9, PICKUP, "apple");
      assertEquals(List.of(3, 4, 5), history.stream().map(entry -> (int) ((double[]) entry)[0]).toList());
    }
  }

  @Test
  void samplesLegacyDropsAndHonorsServerAndClientVersionGates() {
    var analyzer = new DelayAnalyzer(check, true);
    linker.linkSubscriptionsIn(analyzer);
    User legacy = user(47);
    var history = analyzer.metaOf(legacy).clickDelayList;
    click(legacy, 0, 1, PICKUP, "stone");
    click(legacy, 0, 2, THROW, "stone");
    assertTrue(history.isEmpty());
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    click(legacy, 0, 1, PICKUP, "stone");
    click(legacy, 0, 2, PICKUP, "stone");
    click(legacy, 0, 3, THROW, "stone");
    assertEquals(1, history.size());
    User newer = user(335);
    click(newer, 0, 1, PICKUP, "stone");
    click(newer, 0, 2, THROW, "stone");
    assertTrue(analyzer.metaOf(newer).clickDelayList.isEmpty());
  }

  @Test
  void tracksTotemsFromThePlayerInventorySnapshotAndCancelsLockedOffhandClicks() throws Exception {
    User user = user(777);
    var totem = new AutoTotem(check);
    linker.linkSubscriptionsIn(totem);
    linker.linkSubscriptionsIn(new NotOpenCheck(check));
    var inventory = user.meta().inventory();
    inventory.setItems(List.of("AIR", "TOTEM_OF_UNDYING"));
    var meta = totem.metaOf(user);
    var pickup = field(meta.getClass(), "pickupClick");
    click(user, 1, 1, PICKUP, "totem_of_undying");
    assertFalse(inventory.inventoryOpen());
    inventory.forceInventoryOnClickOpen = false;
    click(user, 0, -999, PICKUP, null);
    click(user, 0, 50, PICKUP, null);
    click(user, 0, 1, QUICK_MOVE, null);
    assertEquals(0, pickup.getLong(meta));
    assertFalse(inventory.inventoryOpen());
    inventory.forceInventoryOnClickOpen = true;
    click(user, 0, 1, PICKUP, null, true);
    assertTrue(inventory.inventoryOpen());
    assertTrue(pickup.getLong(meta) > 0);
    field(meta.getClass(), "locked").setBoolean(meta, true);
    assertTrue(click(user, 0, 45, PICKUP, null).isCancelled());
  }

  private User user(int protocol) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    return UserFactory.createTestUserFor(player, protocol);
  }

  private static PacketReceiveEvent click(User user, int container, int slot, WindowClickType type, String itemName) {
    return click(user, container, slot, type, itemName, false);
  }

  private static PacketReceiveEvent click(User user, int container, int slot, WindowClickType type, String itemName, boolean cancelled) {
    int protocol = user.protocolVersion();
    MinecraftKey item = itemName == null ? null : MinecraftKey.withDefaultNamespace(itemName);
    WindowClickHeaderPacket packet = roundTrip(SERVERBOUND, WINDOW_CLICK, protocol, out -> {
      if (protocol >= 768) VARINT.encode(out, container);
      else out.writeByte(container);
      if (protocol >= 756) VARINT.encode(out, 0);
      out.writeShort(slot).writeByte(0);
      if (protocol < 755) out.writeShort(0);
      if (protocol < 107) out.writeByte(type.ordinal());
      else VARINT.encode(out, type.ordinal());
      if (protocol >= 755) VARINT.encode(out, 0);
      if (protocol < 770) {
        ItemStack.codecFor(protocol).encode(out, item == null ? null : new ItemStack(item, 1, protocol));
      } else {
        HashedItemStack.codecFor(protocol).encode(out, item == null ? null : new HashedItemStack(item, 1, Map.of(), Set.of()));
      }
    });
    var event = new PacketReceiveEvent(user, WINDOW_CLICK, packet, cancelled);
    PacketEventBus.dispatch(event);
    return event;
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}

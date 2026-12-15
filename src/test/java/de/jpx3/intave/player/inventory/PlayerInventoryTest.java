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

package de.jpx3.intave.player.inventory;

import com.viaversion.nbt.tag.CompoundTag;
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.item.ItemEnchantments;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.share.MinecraftKey;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.registry;
import static org.junit.jupiter.api.Assertions.*;

final class PlayerInventoryTest {
  private static final MinecraftKey STONE = MinecraftKey.withDefaultNamespace("stone");
  private final PlayerInventory inventory = new PlayerInventory();

  @Test
  void stationaryHornPredictionExpiresWithoutServerFeedbackOrExplicitClientTicks() {
    var clock = new AtomicLong();
    var items = new PlayerInventory(clock::get);
    var horn = new ItemStack(MinecraftKey.withDefaultNamespace("goat_horn"), 1, 767);
    items.predictHornCooldown(horn, false);
    for (int tick = 0; tick < 7; tick++) items.tickCooldowns();
    clock.set(TimeUnit.SECONDS.toNanos(7) - 1);
    assertTrue(items.onCooldown(horn));
    assertEquals(Map.of(horn.type(), 1), items.cooldownSnapshot());
    clock.incrementAndGet();
    assertFalse(items.onCooldown(horn));
    assertTrue(items.cooldownSnapshot().isEmpty());
  }

  @Test
  void serverCooldownReplacesPredictionAndExplicitTicksIgnoreElapsedTime() {
    var clock = new AtomicLong();
    var items = new PlayerInventory(clock::get);
    var horn = new ItemStack(MinecraftKey.withDefaultNamespace("goat_horn"), 1, 767);
    items.predictHornCooldown(horn, false);
    items.setCooldown(horn.type(), 2);
    clock.addAndGet(TimeUnit.SECONDS.toNanos(8));
    items.tickCooldowns();
    assertTrue(items.onCooldown(horn));
    items.tickCooldowns();
    assertFalse(items.onCooldown(horn));

    var modern = new ItemStack(horn.type(), 1, 768);
    items.predictHornCooldown(modern, true);
    clock.addAndGet(TimeUnit.SECONDS.toNanos(8));
    assertEquals(Map.of(horn.type(), 140), items.cooldownSnapshot());
    items.setCooldown(horn.type(), 0);
    assertFalse(items.onCooldown(modern));
  }

  @Test
  void equipmentQueriesFollowTheSelectedHandAndFixedSlotsIndependently() {
    inventory.selectHotbarSlot(4);
    EquipmentSlot[] slots = {EquipmentSlot.MAIN_HAND, EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST,
      EquipmentSlot.HEAD, EquipmentSlot.OFF_HAND, EquipmentSlot.BODY, EquipmentSlot.SADDLE};
    int[] indices = {4, 36, 37, 38, 39, 40, 41, 42};
    for (int i = 0; i < slots.length; i++) {
      EquipmentSlot slot = slots[i];
      var stack = stone(i + 1);
      Runnable update = inventory.update(777, -2, false, Map.of(indices[i], stack), false, null);
      assertFalse(inventory.isKnown(slot));
      assertFalse(inventory.isKnownEmpty(slot));
      assertFalse(inventory.hasEquipped(slot, STONE));
      update.run();
      assertEquals(i + 1, inventory.equipped(slot).amount());
      assertTrue(inventory.hasEquipped(slot, STONE));
      assertFalse(inventory.hasEquipped(slot, new MinecraftKey("custom", "stone")));
    }

    inventory.selectHotbarSlot(5);
    assertFalse(inventory.isKnown(EquipmentSlot.MAIN_HAND));
    assertEquals(6, inventory.equipped(EquipmentSlot.OFF_HAND).amount());
    inventory.selectHotbarSlot(4);
    assertEquals(1, inventory.equipped(EquipmentSlot.MAIN_HAND).amount());
  }

  @Test
  void movementEnchantmentsFollowConfirmedAndInvalidatedArmorSlots() {
    var depth = MinecraftKey.withDefaultNamespace("depth_strider");
    var soul = MinecraftKey.withDefaultNamespace("soul_speed");
    for (int protocol : new int[]{47, 754, 765, 766}) {
      var inv = new PlayerInventory();
      var boots = new ItemStack(MinecraftKey.withDefaultNamespace("leather_boots"), 1, protocol);
      var helmet = new ItemStack(MinecraftKey.withDefaultNamespace("iron_helmet"), 1, protocol);
      boots.setEnchantments(ItemEnchantments.of(protocol == 47 ? Map.of(depth, 1) : Map.of(depth, 1, soul, 2)));
      helmet.setEnchantments(ItemEnchantments.of(Map.of(depth, 3)));
      Runnable equip = inv.update(protocol, 0, false, Map.of(8, boots, 5, helmet), false, null);
      assertEquals(0, inv.depthStriderLevel());
      equip.run();
      assertEquals(3, inv.depthStriderLevel());
      assertEquals(protocol == 47 ? 0 : 2, inv.soulSpeedLevel());
      var book = new ItemStack(MinecraftKey.withDefaultNamespace("enchanted_book"), 1, protocol);
      book.setEnchantments(ItemEnchantments.of(Map.of(depth, 3)));
      Runnable replace = inv.update(protocol, 0, false, Map.of(5, book), false, null);
      assertEquals(3, inv.depthStriderLevel());
      replace.run();
      assertEquals(1, inv.depthStriderLevel());
      inv.creativeEdit(protocol, 8);
      assertEquals(0, inv.depthStriderLevel());
      assertEquals(0, inv.soulSpeedLevel());
    }
  }

  @Test
  void fireworkPowerReadsTheLegacyRocketTagAndIgnoresFireworkStars() {
    for (int protocol : new int[]{340, 765}) {
      var inv = new PlayerInventory();
      var rocket = new ItemStack(MinecraftKey.withDefaultNamespace(protocol < 393 ? "fireworks" : "firework_rocket"), 1, protocol);
      var flight = new CompoundTag();
      flight.putByte("Flight", (byte) 3);
      var tag = new CompoundTag();
      tag.put("Fireworks", flight);
      rocket.setTag(tag);
      var star = new ItemStack(MinecraftKey.withDefaultNamespace(protocol < 393 ? "firework_charge" : "firework_star"), 1, protocol);
      star.setTag(tag);
      inv.restoreContents(Map.of(0, star, 40, rocket));
      assertEquals(3, inv.fireworkPower());
      rocket.setTag(null);
      inv.restoreContents(Map.of(0, rocket, 40, star));
      assertEquals(1, inv.fireworkPower());
    }
  }

  @Test
  void creativeEditsOnlyInvalidateWritablePersonalMenuSlots() {
    for (int protocol : registry(CLIENTBOUND).supportedProtocolVersions()) {
      var inv = new PlayerInventory();
      var stack = new ItemStack(STONE, 2, protocol);
      inv.restoreContents(Map.of(40, stack));
      inv.update(protocol, 0, true, Map.of(0, stack, 1, stack, 44, stack), true, stack).run();
      var changes = inv.applyWithDebug(() -> {
        for (int slot : new int[]{-1, 0, 46}) inv.creativeEdit(protocol, slot);
      });
      assertTrue(changes.isEmpty());
      inv.creativeEdit(protocol, 1);
      assertNull(inv.menuItem(0, 1));
      assertEquals(2, inv.menuItem(0, 0).amount());
      inv.creativeEdit(protocol, 44);
      assertFalse(inv.isKnown(8));
      inv.creativeEdit(protocol, 45);
      assertEquals(protocol < 107, inv.isKnown(40), "offhand on protocol " + protocol);
    }
  }

  @TestFactory
  List<DynamicTest> personalAndRawSlotAddressesByProtocol() {
    List<DynamicTest> tests = new ArrayList<>();
    for (int protocol : registry(CLIENTBOUND).supportedProtocolVersions()) {
      tests.add(DynamicTest.dynamicTest("personal and raw inventory, protocol " + protocol, () -> {
        var inv = new PlayerInventory();
        int size = protocol < 107 ? 40 : protocol < 771 ? 41 : 43;
        assertEquals(size, PlayerInventory.slotCount(protocol));
        Map<Integer, ItemStack> contents = new HashMap<>();
        for (int slot = 0; slot <= 45; slot++) contents.put(slot, new ItemStack(STONE, slot + 1, protocol));
        Runnable sync = inv.update(protocol, 0, true, contents, false, null);
        assertTrue(inv.contents().isEmpty());
        sync.run();
        for (int slot = 0; slot < 9; slot++) assertEquals(37 + slot, inv.item(slot).amount());
        for (int slot = 9; slot < 36; slot++) assertEquals(1 + slot, inv.item(slot).amount());
        for (int slot = 36; slot <= 39; slot++) assertEquals(45 - slot, inv.item(slot).amount());
        if (protocol >= 107) assertEquals(46, inv.equipped(EquipmentSlot.OFF_HAND).amount());
        else assertNull(inv.menuItem(0, 45));
        assertFalse(inv.isKnown(41));
        assertFalse(inv.isKnown(42));
        assertNull(inv.update(protocol, -2, false, Map.of(size, contents.get(0)), false, null));
        Runnable last = inv.update(protocol, -2, false, Map.of(size - 1, contents.get(0)), false, null);
        if (protocol <= 47) assertNull(last);
        else {
          assertNotNull(last);
          last.run();
          assertEquals(1, inv.item(size - 1).amount());
        }
      }));
    }
    return tests;
  }

  @Test
  void externalMenusShareExactlyThePlayersStorageAndHotbar() {
    for (int rows = 1; rows <= 6; rows++) {
      verifyMenuLayout(MinecraftKey.withDefaultNamespace("generic_9x" + rows), rows * 9, 0);
    }
    verifyMenuLayout(MinecraftKey.withDefaultNamespace("crafter_3x3"), 9, 1);
  }

  @Test
  void customMenuKeysKeepTheirOwnNamespace() {
    assertFalse(inventory.recordMenuOpen(1, new MinecraftKey("example", "generic_9x1")).isChest());
    verifyMenuLayout(new MinecraftKey("example", "crafter_3x3"), 9, 0);
  }

  private static void verifyMenuLayout(MinecraftKey type, int firstPlayerSlot, int previewSlots) {
    var inv = new PlayerInventory();
    inv.recordMenuOpen(7, type).acknowledgeOpen();
    Map<Integer, ItemStack> contents = new HashMap<>();
    for (int i = 0; i < firstPlayerSlot + 36 + previewSlots; i++) {
      contents.put(i, stone(1 + i % 64));
    }
    inv.update(777, 7, true, contents, true, null).run();
    for (int i = 0; i < 36; i++) {
      int raw = (i + 9) % 36;
      assertEquals(contents.get(firstPlayerSlot + i).amount(), inv.item(raw).amount(), type::fullKey);
    }
    assertEquals(36, inv.contents().size());
    inv.update(777, -2, false, Map.of(8, stone(63)), false, null).run();
    assertEquals(63, inv.menuItem(7, firstPlayerSlot + 35).amount());
    inv.closeMenu(7).run();
    assertNull(inv.menuItem(7, 0));
    assertEquals(63, inv.menuItem(0, 44).amount());
  }

  @Test
  void aWindowZeroSlotUpdateFollowsTheClientRulesWhileAChestIsOpen() {
    for (int protocol : new int[]{47, 107, 754, 755, 767, 768, 777}) {
      var inv = new PlayerInventory();
      inv.recordMenuOpen(2, MinecraftKey.withDefaultNamespace("chest")).acknowledgeOpen();
      for (int slot : new int[]{5, 35, 36, 44, 45}) {
        var update = inv.update(protocol, 0, false, Map.of(slot, new ItemStack(STONE, 1, protocol)), false, null);
        boolean applies = protocol >= 768 || slot == 36 || slot == 44 || slot == 45 && protocol >= 755;
        assertEquals(applies, update != null, "protocol " + protocol + ", slot " + slot);
        if (applies) {
          update.run();
          assertNotNull(inv.menuItem(0, slot));
        }
      }
    }
  }

  @Test
  void snapshotsAndEquipmentReadersReturnDetachedStacks() {
    var source = stone(8);
    var contents = new HashMap<Integer, ItemStack>();
    contents.put(36, source);
    var ack = inventory.update(777, 0, false, contents, false, null);
    source.setAmount(1);
    contents.clear();
    ack.run();
    inventory.item(0).setAmount(2);
    inventory.menuItem(0, 36).setAmount(3);
    inventory.equipped(EquipmentSlot.MAIN_HAND).setAmount(4);
    assertTrue(inventory.hasEquipped((slot, item) -> {
      item.setAmount(5);
      return slot == EquipmentSlot.MAIN_HAND;
    }));
    Map<Integer, ItemStack> snapshot = inventory.contents();
    snapshot.get(0).setAmount(6);
    snapshot.clear();
    assertEquals(8, inventory.item(0).amount());
  }

  @Test
  void restoreDistinguishesKnownEmptyFromUnknownAndSupersedesPendingSlots() {
    Runnable pending = inventory.update(777, 0, false, Map.of(36, stone(4), 37, stone(5)), false, null);
    Map<Integer, ItemStack> saved = new HashMap<>();
    saved.put(0, null);
    saved.put(2, stone(3));
    inventory.restoreContents(saved);
    saved.get(2).setAmount(1);
    pending.run();
    assertTrue(inventory.isKnown(0));
    assertNull(inventory.item(0));
    assertFalse(inventory.isKnown(1));
    assertEquals(3, inventory.item(2).amount());
    assertEquals(2, inventory.contents().size());
  }

  @Test
  void acknowledgementReorderingAndRetriesKeepTheNewestValuePerSlot() {
    List<Runnable> replies = new ArrayList<>();
    for (int count = 1; count <= 32; count++) {
      for (int slot = 0; slot < 9; slot++) {
        replies.add(inventory.update(777, -2, false, Map.of(slot, stone(count)), false, null));
      }
    }
    replies.addAll(new ArrayList<>(replies));
    Collections.shuffle(replies, new Random(687));
    int[] previous = new int[9];
    for (Runnable reply : replies) {
      reply.run();
      for (int slot = 0; slot < 9; slot++) {
        int current = inventory.isKnown(slot) ? inventory.item(slot).amount() : 0;
        assertTrue(current >= previous[slot]);
        previous[slot] = current;
      }
    }
    for (int count : previous) assertEquals(32, count);
  }

  @Test
  void duplicateCursorAcknowledgementsPreserveTheFirstDecision() {
    var creative = new AtomicBoolean(false);
    var update = inventory.updateCursor(stone(2), creative::get);
    assertEquals("stone ×2", inventory.applyWithDebug(update).get("Cursor"));
    creative.set(true);
    assertTrue(inventory.applyWithDebug(update).isEmpty());
    var next = inventory.updateCursor(stone(3), creative::get);
    assertEquals("unknown", inventory.applyWithDebug(next).get("Cursor"));
    creative.set(false);
    assertTrue(inventory.applyWithDebug(next).isEmpty());
  }

  @Test
  void respawnAndWindowIdReuseIsolateOldMenusAndRetainLaterUpdates() {
    var old = inventory.recordMenuOpen(1, MinecraftKey.withDefaultNamespace("generic_9x1"));
    var previous = inventory.update(777, 1, true, Map.of(0, stone(1)), true, stone(3));
    var previousArmor = inventory.update(777, 0, false, Map.of(5, stone(3)), false, null);
    Runnable reset = inventory.respawn();
    var fresh = inventory.recordMenuOpen(1, MinecraftKey.withDefaultNamespace("generic_9x3"));
    inventory.update(777, 1, true, Map.of(0, stone(2)), true, null).run();
    inventory.update(777, 0, false, Map.of(36, stone(4)), false, null).run();
    reset.run();
    previous.run();
    previousArmor.run();
    assertFalse(old.acknowledgeOpen());
    assertTrue(fresh.acknowledgeOpen());
    assertEquals(2, inventory.menuItem(1, 0).amount());
    assertEquals(4, inventory.item(0).amount());
    assertFalse(inventory.isKnown(39));
  }

  @Test
  void dropsOnlyChangeTheSelectedHotbarSlot() {
    inventory.restoreContents(Map.of(0, stone(3), 8, stone(1), 9, stone(2), 38, stone(1)));
    inventory.drop(false);
    assertEquals(2, inventory.item(0).amount());
    inventory.selectHotbarSlot(8);
    inventory.drop(false);
    assertTrue(inventory.isKnown(8));
    assertNull(inventory.item(8));
    inventory.selectHotbarSlot(0);
    inventory.drop(true);
    assertTrue(inventory.isKnown(0));
    assertNull(inventory.item(0));
    for (int slot : new int[]{-1, 9, 38, Integer.MAX_VALUE}) {
      inventory.selectHotbarSlot(slot);
      assertEquals(0, inventory.selectedHotbarSlot());
      inventory.drop(true);
      assertTrue(inventory.isKnownEmpty(EquipmentSlot.MAIN_HAND));
    }
    assertEquals(2, inventory.item(9).amount());
    assertEquals(1, inventory.item(38).amount());
  }

  @Test
  void aDropFromAnUnobservedSlotSupersedesItsPendingUpdate() {
    var pending = inventory.update(777, -2, false, Map.of(2, stone(3)), false, null);
    inventory.selectHotbarSlot(2);
    inventory.drop(false);
    pending.run();
    assertFalse(inventory.isKnown(2));
    inventory.update(777, -2, false, Map.of(2, stone(2)), false, null).run();
    assertEquals(2, inventory.item(2).amount());
  }

  @Test
  void concurrentAcknowledgementsKeepBulkUpdatesAtomic() throws Exception {
    var start = new CountDownLatch(1);
    var pool = Executors.newFixedThreadPool(3);
    var replies = new ArrayList<Runnable>();
    for (int count = 1; count <= 24; count++) {
      replies.add(inventory.update(777, 0, false, Map.of(36, stone(count), 37, stone(count)), false, null));
    }
    try {
      var tasks = new ArrayList<Future<?>>();
      for (int worker = 0; worker < 3; worker++) {
        var order = new ArrayList<>(replies);
        Collections.shuffle(order, new Random(worker));
        tasks.add(pool.submit(() -> {
          start.await();
          for (Runnable reply : order) {
            reply.run();
            var snapshot = inventory.contents();
            assertEquals(snapshot.get(0).amount(), snapshot.get(1).amount());
          }
          return null;
        }));
      }
      start.countDown();
      for (Future<?> task : tasks) task.get(10, TimeUnit.SECONDS);
      assertEquals(24, inventory.item(0).amount());
      assertEquals(24, inventory.item(1).amount());
    } finally {
      pool.shutdownNow();
    }
  }

  private static ItemStack stone(int count) {
    return new ItemStack(STONE, count, 777);
  }
}

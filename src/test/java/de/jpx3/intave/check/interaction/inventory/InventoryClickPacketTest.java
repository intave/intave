/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.check.interaction.inventory;

import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.interaction.Inventory;
import de.jpx3.intave.item.HashedItemStack;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.CorrectionTestExtension;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.tracker.player.InventoryTracker;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.OpenScreenPacket;
import de.jpx3.intave.packet.contract.immutable.WindowClickHeaderPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.player.inventory.InventoryTestConnection;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.Input;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.WindowClickType;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Server;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntUnaryOperator;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.CLIENT_TICK_END;
import static de.jpx3.intave.packet.contract.PacketType.Client.CLOSE_WINDOW;
import static de.jpx3.intave.packet.contract.PacketType.Client.PLAYER_INPUT;
import static de.jpx3.intave.packet.contract.PacketType.Client.WINDOW_CLICK;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.player.inventory.InventoryTestConnection.user;
import static de.jpx3.intave.share.WindowClickType.*;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(CorrectionTestExtension.class)
final class InventoryClickPacketTest {
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private Inventory check;
  private MinecraftVersion previousVersion;

  @BeforeEach
  void setUp() throws Exception {
    previousVersion = (MinecraftVersion) field(MinecraftVersion.class, "currentVersion").get(null);
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    check = (Inventory) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(Inventory.class, Object.class.getConstructor()).newInstance();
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
  void swappingBackOnTheSameSlotDoesNotMeasureCursorTravel() throws Exception {
    withCursorReports((user, clock, history, reports) -> {
      openChest(user, 1);
      click(user, 1, 45, PICKUP, "stone");
      for (int i = 0; i < 16; i++) {
        int slot = i % 2 == 0 ? 19 : 25;
        // Swap the held stone for an apple, then restore both stacks without moving.
        clock.addAndGet(400);
        click(user, 1, slot, PICKUP, "apple");
        clock.addAndGet(i % 2 == 0 ? 350 : 407);
        click(user, 1, slot, PICKUP, "stone");
      }
      closeMenu(user, 1);
      assertEquals(0, reports.get());
      assertEquals(16, history.size());
      assertEquals(0.4, ((double[]) history.get(1))[1], 1e-6, "Time from the last click in the slot");
    });
  }

  @FunctionalInterface
  private interface CursorScenario {
    void run(User user, AtomicLong clock, List<?> history, AtomicInteger reports);
  }

  private void withCursorReports(CursorScenario scenario) throws Exception {
    withCursorReports(47, scenario);
  }

  private void withCursorReports(int protocol, CursorScenario scenario) throws Exception {
    MinecraftVersion.setCurrent(protocol == 47 ? MinecraftVersions.VER1_8_0 : MinecraftVersions.VER26_3);
    var clock = new AtomicLong(10_000);
    var analyzer = new RegrDelayAnalyzer(check, clock::get);
    linker.linkSubscriptionsIn(analyzer);
    var server = field(Bukkit.class, "server");
    var previous = server.get(null);
    var reports = new AtomicInteger();
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.register(new ViolationProcessor());
      server.set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
        (proxy, method, args) -> {
          if (method.getName().equals("getPlayer")) reports.incrementAndGet();
          return null;
        }));
      User user = user(protocol);
      var history = (List<?>) field(RegrDelayAnalyzer.ClickDelayMeta.class, "slotTime").get(analyzer.metaOf(user));
      scenario.run(user, clock, history, reports);
    } finally {
      server.set(null, previous);
    }
  }

  @Test
  void sortingAdjacentStorageSlotsBelowAHopperDoesNotWrapAcrossTheScreen() throws Exception {
    withCursorReports((user, clock, history, reports) -> {
      openMenu(user, 1, "minecraft:hopper", 5);
      // ContainerHopper puts the first player row at 5..13. Slots 8 and 9 are neighbors.
      swapOccupiedSlots(user, clock, 1, 7, 8, 9, 380);
      closeMenu(user, 1);
      assertEquals(31, history.size());
      assertEquals(0, reports.get());
    });
  }

  @Test
  void crossingTheWholePlayerRowBelowAHopperStillFlagsExcessiveSpeed() throws Exception {
    withCursorReports((user, clock, history, reports) -> {
      openMenu(user, 1, "minecraft:hopper", 5);
      // Slot 13 is on the far right. Slot 14 starts the next row on the left.
      swapOccupiedSlots(user, clock, 1, 5, 13, 14, 260);
      closeMenu(user, 1);
      assertEquals(31, history.size());
      assertEquals(1, reports.get(), "Only the independent speed check should flag");
    });
  }

  @Test
  void sortingAdjacentStorageSlotsBelowAFurnaceDoesNotWrapAcrossTheScreen() throws Exception {
    withCursorReports(777, (user, clock, history, reports) -> {
      openModernMenu(user, 14); // furnace
      // The three furnace slots come first. The first player row spans slots 3..11.
      swapOccupiedSlots(user, clock, 1, 7, 8, 9, 380);
      closeMenu(user, 1);
      assertEquals(31, history.size());
      assertEquals(0, reports.get());
    });
  }

  @Test
  void crossingTheWholePlayerRowBelowAFurnaceStillFlagsExcessiveSpeed() throws Exception {
    withCursorReports(777, (user, clock, history, reports) -> {
      openModernMenu(user, 14); // furnace
      swapOccupiedSlots(user, clock, 1, 3, 11, 12, 260);
      closeMenu(user, 1);
      assertEquals(31, history.size());
      assertEquals(1, reports.get(), "Only the independent speed check should flag");
    });
  }

  @Test
  void furnaceMenusUseTheVisibleInputFuelAndOutputPositions() {
    for (String type : List.of("minecraft:furnace", "minecraft:blast_furnace", "minecraft:smoker")) {
      SlotLayout layout = SlotLayout.menu(type, 777);
      assertEquals(2d, layout.distance(0, 1));
      assertEquals(Math.hypot(60 / 18d, 1), layout.distance(1, 2));
      assertEquals(Math.hypot(48 / 18d, 31 / 18d), layout.distance(1, 3));
      assertEquals(22 / 18d, layout.distance(21, 30));
    }
  }

  @Test
  void sortingAdjacentSlotsBelowASmithingTableDoesNotWrapAcrossTheScreen() throws Exception {
    withCursorReports(777, (user, clock, history, reports) -> {
      openModernMenu(user, 21); // smithing
      // The first player row spans slots 4..12, so 7, 8 and 9 are neighbors.
      swapOccupiedSlots(user, clock, 1, 7, 8, 9, 380);
      closeMenu(user, 1);
      assertEquals(31, history.size());
      assertEquals(0, reports.get());
    });
  }

  @Test
  void crossingTheWholePlayerRowBelowABrewingStandStillFlagsExcessiveSpeed() throws Exception {
    withCursorReports(774, (user, clock, history, reports) -> {
      openModernMenu(user, 11); // brewing stand
      swapOccupiedSlots(user, clock, 1, 5, 13, 14, 260);
      closeMenu(user, 1);
      assertEquals(31, history.size());
      assertEquals(1, reports.get(), "Only the independent speed check should flag");
    });
  }

  @Test
  void workstationDistancesIncludeTheGapToTheFirstPlayerSlot() {
    assertEquals(Math.hypot(19 / 18d, 37 / 18d), SlotLayout.menu("minecraft:anvil", 777).distance(0, 3));
    assertEquals(Math.hypot(48 / 18d, 33 / 18d), SlotLayout.menu("minecraft:brewing_stand", 777).distance(0, 5));
    assertEquals(Math.hypot(28 / 18d, 47 / 18d), SlotLayout.menu("minecraft:merchant", 777).distance(0, 3));
    assertEquals(2d, SlotLayout.menu("minecraft:smithing", 777).distance(0, 4));
    assertEquals(Math.hypot(12 / 18d, 51 / 18d), SlotLayout.menu("minecraft:stonecutter", 777).distance(0, 2));
  }

  @Test
  void brewingFuelAndSmithingTemplatesShiftPlayerStorage() {
    assertEquals(Math.hypot(48 / 18d, 38 / 18d), SlotLayout.menu("minecraft:brewing_stand", 47).distance(0, 4));
    assertEquals(1d, SlotLayout.menu("minecraft:brewing_stand", 107).distance(8, 9));
    assertSame(SlotLayout.menu("minecraft:anvil", 761), SlotLayout.menu("minecraft:smithing", 761));
    assertSame(SlotLayout.GRID, SlotLayout.menu("minecraft:smithing", 762));
    assertEquals(2d, SlotLayout.menu("minecraft:smithing", 763).distance(0, 4));
  }

  @Test
  void adjacentPersonalCraftingSlotsAreOneStepApartInBothDirections() throws Exception {
    withCursorReports(777, (user, clock, history, reports) -> {
      // InventoryMenu puts slots 1 and 2 above 3 and 4, with the result in slot 0.
      swapOccupiedSlots(user, clock, 0, 1, 2, 4, 380);
      closeMenu(user, 0);
      assertEquals(31, history.size());
      assertEquals(0, reports.get());
    });
  }

  @Test
  void adjacentCraftingTableSlotsDoNotLookLikeThreeSlotMoves() throws Exception {
    withCursorReports((user, clock, history, reports) -> {
      openMenu(user, 1, "minecraft:crafting_table", 0);
      // ContainerWorkbench starts its three-column crafting grid after the result.
      swapOccupiedSlots(user, clock, 1, 1, 2, 5, 380);
      closeMenu(user, 1);
      assertEquals(31, history.size());
      assertEquals(0, reports.get());
    });
  }

  private void swapOccupiedSlots(User user, AtomicLong clock, int container, int start, int first, int second, int firstDelay) {
    swapOccupiedSlots(user, clock, container, start, first, second, i -> i == 1 ? firstDelay : 290 + i * 19 % 65);
  }

  private void swapOccupiedSlots(User user, AtomicLong clock, int container, int start, int first, int second,
                                 IntUnaryOperator elapsedMillis) {
    // Both the legacy clicked stack and modern post-click cursor contain the previous slot contents.
    String[] items = {"stone", "apple", "dirt"};
    click(user, container, start, PICKUP, items[0]);
    for (int i = 1; i <= 31; i++) {
      clock.addAndGet(elapsedMillis.applyAsInt(i));
      click(user, container, i % 2 == 1 ? first : second, PICKUP, items[i % items.length]);
    }
  }

  @Test
  void crossingFromAChestToStorageTakesLongerThanADiagonalWithinStorage() throws Exception {
    withCursorReports(777, (user, clock, history, reports) -> {
      openModernMenu(user, 2); // generic_9x3
      // ChestMenu puts 18 and 27 in the same column, 31 pixels apart.
      // The following diagonals from 27 to 37 are only about 25 pixels.
      swapOccupiedSlots(user, clock, 1, 18, 27, 37, 390);
      closeMenu(user, 1);
      assertEquals(31, history.size());
      assertEquals(0, reports.get());
    });
  }

  @Test
  void chestDistanceStillFlagsFasterTravelOverTheLongerGap() throws Exception {
    withCursorReports(777, (user, clock, history, reports) -> {
      openModernMenu(user, 2); // generic_9x3
      swapOccupiedSlots(user, clock, 1, 18, 27, 37, 120);
      closeMenu(user, 1);
      assertEquals(1, reports.get());
    });
  }

  private void openModernMenu(User user, int menuType) {
    OpenScreenPacket open = roundTrip(PacketDirection.CLIENTBOUND, PacketType.Server.OPEN_WINDOW, user.protocolVersion(), out -> {
      VARINT.encode(out, 1);
      VARINT.encode(out, menuType);
      out.writeByte(8).writeShort(0); // Empty string title
    });
    var sent = PacketEventBus.dispatch(new PacketSendEvent(user, open));
    PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, sent.get(1)));
  }

  @Test
  void chestAndShulkerLayoutsUseTheGapsAboveStorageAndTheHotbar() {
    for (int rows = 1; rows <= 6; rows++) {
      SlotLayout layout = SlotLayout.menu("minecraft:generic_9x" + rows, 777);
      int storage = rows * 9;
      assertEquals(31 / 18d, layout.distance(storage - 9, storage));
      assertEquals(22 / 18d, layout.distance(storage + 18, storage + 27));
      assertEquals(1d, layout.distance(storage, storage + 9));
    }
    assertEquals(30 / 18d, SlotLayout.menu("minecraft:shulker_box", 777).distance(18, 27));
    assertSame(SlotLayout.GRID, SlotLayout.menu("minecraft:chest", 47), "No row count in the legacy menu name");
  }

  @Test
  void equalDiagonalsMatchAcrossMenusAndLegacyCraftingKeepsItsOwnCoordinates() {
    assertEquals(SlotLayout.GRID.distance(0, 10), SlotLayout.player(777).distance(1, 4));
    assertEquals(SlotLayout.GRID.distance(0, 10), SlotLayout.menu("minecraft:generic_3x3", 777).distance(0, 4));
    assertEquals(SlotLayout.GRID.distance(0, 10), SlotLayout.menu("minecraft:crafting", 777).distance(1, 5));
    assertEquals(Math.hypot(80 / 18d, 18 / 18d), SlotLayout.player(47).distance(1, 5));
    assertEquals(Math.hypot(90 / 18d, 10 / 18d), SlotLayout.player(777).distance(1, 5));
  }

  @Test
  void distancesFollowTheVisibleMenuAndResetWhenItChanges() throws Exception {
    var analyzer = new RegrDelayAnalyzer(check, () -> 10000L);
    linker.linkSubscriptionsIn(analyzer);
    try (var feedback = new NativeFeedbackTestSupport()) {
      MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
      User user = user(47);
      var history = (List<?>) field(RegrDelayAnalyzer.ClickDelayMeta.class, "distanceTime").get(analyzer.metaOf(user));
      openMenu(user, 1, "minecraft:hopper", 5);
      click(user, 1, 0, PICKUP, "stone");
      click(user, 1, 7, PICKUP, "apple");
      // The first hopper slot is centered over the third player column.
      assertEquals(31 / 18d, ((double[]) history.get(0))[0], 1e-6);
      openChest(user, 2);
      click(user, 2, 8, PICKUP, "stone");
      click(user, 2, 9, PICKUP, "apple");
      assertEquals(Math.hypot(8, 1), ((double[]) history.get(1))[0], 1e-6);
      // A server close can return the player to their personal inventory without a client close.
      click(user, 0, 1, PICKUP, "dirt");
      click(user, 0, 3, PICKUP, "apple");
      assertEquals(3, history.size());
      assertEquals(1, ((double[]) history.get(2))[0], 1e-6);
    }
  }

  @Test
  void readingAnItemDoesNotCreateAnArtificialTwoSecondCursorMove() throws Exception {
    withCursorReports((user, clock, history, reports) -> {
      openChest(user, 1);
      // Vanilla 1.8.9 Container.slotClick returns the previous contents of the clicked slot.
      // Keep swapping the held stack with unlike stacks in the same row of the chest.
      int[] slots = {18, 19, 22, 21};
      String[] items = {"stone", "apple", "dirt", "sand", "coal"};
      click(user, 1, 0, PICKUP, items[0]);
      for (int i = 0; i < 32; i++) {
        int pause = i == 9 ? 3000 : 0;
        clock.addAndGet(pause + (i % 2 == 1 ? 300 : 370) + (i * 43 % 91));
        click(user, 1, slots[i % slots.length], PICKUP, items[(i + 1) % items.length]);
      }
      closeMenu(user, 1);
      assertEquals(0, reports.get());
      assertEquals(31, history.size(), "Only consecutive movements within the measured interval");
      assertEquals(0.436, ((double[]) history.get(9))[1], 1e-6, "Use the click after the pause as the new start");
    });
  }

  @Test
  void longPausesKeepTheLastSlotAndAnyPendingQuickMove() throws Exception {
    withCursorReports((user, clock, history, reports) -> {
      openChest(user, 1);
      click(user, 1, 0, PICKUP, "stone");
      clock.addAndGet(2000);
      click(user, 1, 1, QUICK_MOVE, "apple");
      clock.addAndGet(2001);
      click(user, 1, 2, PICKUP, "dirt");
      clock.addAndGet(320);
      click(user, 1, 3, QUICK_MOVE, "sand");
      closeMenu(user, 1);
      assertEquals(2, history.size());
      assertEquals(2, ((double[]) history.get(0))[1], 1e-6);
      assertEquals(0.32, ((double[]) history.get(1))[1], 1e-6);
    });
  }

  @Test
  void equalTravelDistancesDoNotImplyIgnoredDistanceOnClose() throws Exception {
    withCursorReports((user, clock, history, reports) -> {
      repeatChestSwaps(user, clock, 5, 50, 400);
      assertEquals(31, history.size());
      closeMenu(user, 1);
      assertEquals(0, reports.get());
    });
  }

  @Test
  void equalDiagonalMovesDoNotTriggerDistanceChecks() throws Exception {
    withCursorReports((user, clock, history, reports) -> {
      repeatChestSwaps(user, clock, 10, 20, 400);
      closeMenu(user, 1);
      assertEquals(0, reports.get());
    });
  }

  @Test
  void differentTravelDistancesStillAllowDelayRegression() throws Exception {
    withCursorReports((user, clock, history, reports) -> {
      // Five slots on the first move and two thereafter, at nearly identical delays.
      repeatChestSwaps(user, clock, 5, 23, 400);
      closeMenu(user, 1);
      assertEquals(1, reports.get(), "The distance check should still flag");
    });
  }

  @Test
  void queuedInventoryClicksMeasureTheSpeedOfTheWholeWindow() throws Exception {
    assertQueuedSwapReports(400, 1, 0);
  }

  @Test
  void twoSwapsReceivedInTheSameMillisecondDoNotDominateTheWindow() throws Exception {
    assertQueuedSwapReports(400, 0, 0);
  }

  @Test
  void sustainedFastSwapsStillFlagWithOneQueuedPair() throws Exception {
    assertQueuedSwapReports(150, 1, 1);
  }

  @Test
  void aWindowWithNoElapsedTimeStillReportsFastSwaps() throws Exception {
    assertQueuedSwapReports(0, 0, 1);
  }

  private void assertQueuedSwapReports(int interval, int gap, int expected) throws Exception {
    // QueuedSwaps on 26.3. Pick up a stack, then swap two other stacks across the first player row.
    // A single delivery pause bunches clicks 16 and 17 without changing their total elapsed time.
    withCursorReports(777, (user, clock, history, reports) -> {
      swapOccupiedSlots(user, clock, 0, 9, 13, 17, i -> {
        if (i == 16) return 2 * interval - gap;
        if (i == 17) return gap;
        return interval;
      });
      closeMenu(user, 0);
      assertEquals(31, history.size());
      assertEquals(expected, reports.get());
    });
  }

  @Test
  void equalTravelDistancesStillAllowExcessiveSpeedDetection() throws Exception {
    withCursorReports((user, clock, history, reports) -> {
      repeatChestSwaps(user, clock, 5, 50, 150);
      closeMenu(user, 1);
      assertEquals(1, reports.get(), "Only the independent speed check should flag");
    });
  }

  private void repeatChestSwaps(User user, AtomicLong clock, int first, int second, int delay) {
    openChest(user, 1);
    swapOccupiedSlots(user, clock, 1, 0, first, second, i -> delay + i % 2 * 20);
  }

  @Test
  void firstClicksInSeparateChestsDoNotMeasureCursorTravel() throws Exception {
    withCursorReports((user, clock, history, reports) -> {
      int[] slots = {19, 27, 16, 30, 53, 0, 7, 25};
      int[] delays = {599, 741, 2149, 956, 667, 968, 786, 303};
      for (int id = 1; id <= 31; id++) {
        clock.addAndGet(1500);
        openChest(user, id);
        clock.addAndGet(delays[id % delays.length]);
        click(user, id, slots[id % slots.length], QUICK_MOVE, "stone");
        closeMenu(user, id);
      }
      assertEquals(0, reports.get());
      assertTrue(history.isEmpty());

      openChest(user, 32);
      click(user, 32, 19, PICKUP, "stone");
      clock.addAndGet(100);
      click(user, 32, 27, PICKUP, "apple");
      assertEquals(1, history.size(), "A second click in the same chest provides a real distance");
      for (int i = 0; i < 30; i++) {
        clock.addAndGet(100);
        click(user, 32, slots[i % slots.length], PICKUP, i % 2 == 0 ? "stone" : "apple");
      }
      closeMenu(user, 32);
      assertTrue(reports.get() > 0, "Uniform timing across varying distances should still flag");
    });
  }

  private void openChest(User user, int id) {
    openMenu(user, id, "minecraft:chest", 54);
  }

  private void openMenu(User user, int id, String type, int slots) {
    OpenScreenPacket open = roundTrip(PacketDirection.CLIENTBOUND, PacketType.Server.OPEN_WINDOW, 47, out -> {
      out.writeByte(id);
      VARINT_STRING.encode(out, type);
      VARINT_STRING.encode(out, "\"Chest\"");
      out.writeByte(slots);
    });
    var sent = PacketEventBus.dispatch(new PacketSendEvent(user, open));
    PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, sent.get(1)));
  }

  private void closeMenu(User user, int id) {
    var close = roundTrip(SERVERBOUND, CLOSE_WINDOW, user.protocolVersion(), out -> {
      if (user.protocolVersion() >= 768) VARINT.encode(out, id);
      else out.writeByte(id);
    });
    PacketEventBus.dispatch(new PacketReceiveEvent(user, close));
  }

  @Test
  void bulkQuickMovesDoNotContributeCursorTravel() throws Exception {
    var analyzer = new RegrDelayAnalyzer(check);
    linker.linkSubscriptionsIn(analyzer);
    for (int protocol : new int[]{47, 755, 777}) {
      User user = user(protocol);
      var history = (List<?>) field(RegrDelayAnalyzer.ClickDelayMeta.class, "slotTime").get(analyzer.metaOf(user));
      click(user, 1, 0, PICKUP, "stone");
      for (int slot = 1; slot <= 40; slot++) {
        click(user, 1, slot, QUICK_MOVE, "stone");
      }
      click(user, 1, 0, PICKUP, "apple");
      assertTrue(history.isEmpty(), "bulk transfer on protocol " + protocol);

      click(user, 1, 3, QUICK_MOVE, "stone");
      var movement = user.meta().movement();
      field(movement.getClass(), "currentTick").setLong(movement, movement.currentTick() + 1);
      click(user, 1, 5, QUICK_MOVE, "stone");
      click(user, 1, 6, PICKUP, "apple");
      click(user, 1, 7, QUICK_MOVE, "stone");
      var close = roundTrip(SERVERBOUND, CLOSE_WINDOW, protocol, out -> out.writeByte(1));
      PacketEventBus.dispatch(new PacketReceiveEvent(user, close));
      assertEquals(List.of(3, 5, 6, 7), history.stream().map(entry -> (int) ((double[]) entry)[0]).toList());
    }
  }

  @Test
  void samplesLegacyDropsUntilTheClientChangesItsClickFormat() {
    var analyzer = new DelayAnalyzer(check, true);
    linker.linkSubscriptionsIn(analyzer);
    for (MinecraftVersion server : List.of(MinecraftVersions.VER1_8_0, MinecraftVersions.VER26_3)) {
      MinecraftVersion.setCurrent(server);
      for (int protocol : new int[]{47, 316, 335}) {
        User user = user(protocol);
        click(user, 0, 1, PICKUP, "stone");
        click(user, 0, 2, PICKUP, "stone");
        click(user, 0, 3, THROW, "stone");
        assertEquals(protocol < 335 ? 1 : 0, analyzer.metaOf(user).clickDelayList.size(),
          () -> "client " + protocol + ", server " + server);
      }
    }
  }

  @Test
  void checksWalkingOnClicksAndExcludesDragsAndStaleWindows() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport(); var connection = new InventoryTestConnection(777)) {
      enableWalkingCheck(feedback);
      User user = connection.user;
      input(user, Input.none().withKeysSetTo(1, 0, false, false, false));
      var movement = user.meta().movement();
      movement.keyForward = movement.input.forward();
      movement.updateMovement(0, 64, 0.06, 0, 0, true, false);
      assertFalse(click(user, 0, 5, PICKUP, null).isCancelled());
      movement.setSneaking(true);
      assertFalse(click(user, 0, 5, QUICK_CRAFT, null).isCancelled());
      assertFalse(click(user, 2, 5, PICKUP, null).isCancelled());
      assertFalse(click(user, 0, 60, PICKUP, null).isCancelled());
      assertTrue(click(user, 0, 5, PICKUP, null).isCancelled());
      connection.assertClose(0);
      connection.assertNoPackets();
    }
  }

  @Test
  void allowsChestShiftClickAfterReleasingMovementWithoutAnotherPositionPacket() throws Exception {
    for (int protocol : new int[]{768, 774, 777}) {
      try (var feedback = new NativeFeedbackTestSupport(); var connection = new InventoryTestConnection(protocol)) {
        enableWalkingCheck(feedback);
        User user = connection.user;
        var movement = user.meta().movement();
        // ChestAfterSprintGameTest measured a final 0.10192-block step through a berry bush.
        input(user, Input.none().withKeysSetTo(1, 0, false, false, true));
        assertTrue(movement.input.sprintKey());
        movement.keyForward = movement.input.forward();
        movement.setVerifiedLastPosition(new Position(0, 64, 0), "before last sprint step");
        movement.updateMovement(new Position(0, 64, 0.10192), movement.rotation());
        movement.recordTickMovement(true, false);
        tickEnd(user);

        var inventory = user.meta().inventory().playerInventory();
        inventory.recordMenuOpen(1, MinecraftKey.withDefaultNamespace("generic_9x3")).acknowledgeOpen();
        var contents = new HashMap<Integer, ItemStack>();
        for (int slot = 0; slot < 63; slot++) {
          contents.put(slot, null);
        }
        contents.put(27, new ItemStack(MinecraftKey.withDefaultNamespace("apple"), 1, protocol));
        inventory.update(protocol, 1, true, contents, false, null).run();

        // The client releases both keys as the chest opens and clicks before the next position update.
        input(user, Input.none());
        for (int tick = 0; tick < 10; tick++) {
          tickEnd(user);
        }

        assertTrue(inventory.acceptsMenuClick(protocol, 1, 27));
        assertEquals(Input.none(), movement.input);
        assertEquals(1, movement.keyForward);
        assertEquals(0.10192, movement.offsetMotionZ(), 1e-6);
        assertFalse(click(user, 1, 27, QUICK_MOVE, null).isCancelled(), "protocol " + protocol);
        connection.assertNoPackets();
      }
    }
  }

  @Test
  void chestClickBeforeTheNextInputTickDoesNotUseTheApproachStep() throws Exception {
    for (int protocol : new int[]{774, 776, 777}) {
      try (var feedback = new NativeFeedbackTestSupport(); var connection = new InventoryTestConnection(protocol)) {
        enableWalkingCheck(feedback);
        User user = connection.user;
        var movement = user.meta().movement();
        input(user, Input.none().withKeysSetTo(1, 0, false, false, false));
        movement.keyForward = movement.input.forward();
        movement.setVerifiedLastPosition(new Position(0, 64, 0), "approaching the chest");
        movement.updateMovement(new Position(0, 64, 0.21570754), movement.rotation());
        movement.recordTickMovement(true, false);
        tickEnd(user);

        var inventory = user.meta().inventory().playerInventory();
        var menu = inventory.recordMenuOpen(1, MinecraftKey.withDefaultNamespace("generic_9x3"));
        assertTrue(menu.acknowledgeOpen());
        user.meta().inventory().updateInventoryOpenState(true);
        var contents = new HashMap<Integer, ItemStack>();
        for (int slot = 0; slot < 63; slot++) {
          contents.put(slot, null);
        }
        contents.put(22, new ItemStack(MinecraftKey.withDefaultNamespace("apple"), 1, protocol));
        inventory.update(protocol, 1, true, contents, false, null).run();

        // ChestFirstFrameGameTest sends a right-click before the next player input releases W.
        assertEquals(1, movement.input.forward());
        assertTrue(inventory.acceptsMenuClick(protocol, 1, 22));
        assertFalse(click(user, 1, 22, PICKUP, "apple", false, 1).isCancelled());
        connection.assertNoPackets();

        // A new step with W held belongs to the open menu, even before its first tick end.
        movement.setVerifiedLastPosition(movement.position(), "chest open");
        movement.updateMovement(new Position(0, 64, 0.43), movement.rotation());
        movement.recordTickMovement(true, false);
        assertTrue(click(user, 1, 22, PICKUP, "apple", false, 1).isCancelled());
        connection.assertClose(1);

        // A later contents refresh must not restart the exemption.
        tickEnd(user);
        inventory.update(protocol, 1, true, contents, false, null).run();
        assertTrue(click(user, 1, 22, PICKUP, "apple", false, 1).isCancelled());
        connection.assertClose(1);
        connection.assertNoPackets();
      }
    }
  }

  @Test
  void checksStrafingWithAndWithoutFullInputPackets() throws Exception {
    for (int protocol : new int[]{767, 774, 777}) {
      try (var feedback = new NativeFeedbackTestSupport(); var connection = new InventoryTestConnection(protocol)) {
        enableWalkingCheck(feedback);
        User user = connection.user;
        if (protocol == 777) {
          user.meta().protocol().setInputPacketsAvailable(false);
        }
        if (user.meta().protocol().sendsInputs()) {
          input(user, Input.none().withKeysSetTo(0, 1, false, false, false));
        }
        var movement = user.meta().movement();
        movement.keyStrafe = 1;
        movement.updateMovement(0.2, 64, 0, 0, 0, true, false);
        assertTrue(click(user, 0, 5, QUICK_MOVE, null).isCancelled(), "protocol " + protocol);
        connection.assertClose(0);
        connection.assertNoPackets();
      }
    }
  }

  @Test
  void legacyClickWithoutAnOpenClosesTheSentMenuRegardlessOfClickId() throws Exception {
    linker.linkSubscriptionsIn(new NotOpenCheck(check));
    try (var feedback = new NativeFeedbackTestSupport(); var connection = new InventoryTestConnection(47)) {
      feedback.captureReports();
      feedback.linker.linkSubscriptionsIn(new InventoryTracker());
      User user = connection.user;
      user.meta().inventory().playerInventory().recordMenuOpen(153, MinecraftKey.withDefaultNamespace("chest"));
      assertTrue(click(user, 2, 5, PICKUP, null).isCancelled());
      connection.assertClose(153);
      connection.acknowledgeClose();
      connection.assertNoPackets();
    }
  }

  private static void input(User user, Input keys) {
    var packet = roundTrip(SERVERBOUND, PLAYER_INPUT, user.protocolVersion(), out -> Input.STREAM_CODEC.encode(out, keys));
    PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
  }

  private static void tickEnd(User user) {
    var packet = roundTrip(SERVERBOUND, CLIENT_TICK_END, user.protocolVersion(), out -> {});
    PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
  }

  private void enableWalkingCheck(NativeFeedbackTestSupport feedback) throws ReflectiveOperationException {
    feedback.captureReports();
    feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
    feedback.linker.linkSubscriptionsIn(new OnMoveCheck(check));
  }

  @Test
  void skipsClickTimingWhileCreativeIsPendingOrConfirmed() throws Exception {
    var delay = new DelayAnalyzer(check, true);
    var regression = new RegrDelayAnalyzer(check);
    linker.linkSubscriptionsIn(delay);
    linker.linkSubscriptionsIn(regression);
    for (int protocol : new int[]{47, 777}) {
      User user = user(protocol);
      var abilities = user.meta().abilities();
      var lastClick = field(RegrDelayAnalyzer.ClickDelayMeta.class, "lastClickedTimestamp");
      abilities.setPendingGameMode(GameMode.CREATIVE);
      click(user, 0, 1, PICKUP, "stone");
      abilities.setGameMode(GameMode.CREATIVE);
      abilities.setPendingGameMode(GameMode.SURVIVAL);
      click(user, 0, 2, PICKUP, "apple");
      assertEquals(0, lastClick.getLong(regression.metaOf(user)));
      assertTrue(delay.metaOf(user).clickDelayList.isEmpty());
      abilities.setGameMode(GameMode.SURVIVAL);
      click(user, 0, 3, PICKUP, "stone");
      assertTrue(lastClick.getLong(regression.metaOf(user)) > 0);
    }
  }

  @Test
  void closingAWindowReenablesOpenDetectionForLegacyClientsOnANewerServer() {
    linker.linkSubscriptionsIn(new InventoryTracker());
    for (int protocol : new int[]{47, 316, 335}) {
      User user = user(protocol);
      var inventory = user.meta().inventory();
      inventory.updateInventoryOpenState(true);
      inventory.forceInventoryOnClickOpen = false;
      var close = roundTrip(SERVERBOUND, CLOSE_WINDOW, protocol, out -> out.writeByte(0));
      PacketEventBus.dispatch(new PacketReceiveEvent(user, close));
      assertFalse(inventory.inventoryOpen());
      assertEquals(protocol < 335, inventory.forceInventoryOnClickOpen, "client " + protocol);
    }
  }

  @Test
  void tracksTotemsFromThePlayerInventorySnapshotAndCancelsLockedOffhandClicks() throws Exception {
    User user = user(777);
    var totem = new AutoTotem(check);
    linker.linkSubscriptionsIn(totem);
    linker.linkSubscriptionsIn(new NotOpenCheck(check));
    var inventory = user.meta().inventory();
    inventory.playerInventory().update(user.protocolVersion(), 0, false,
      Map.of(1, new ItemStack(MinecraftKey.withDefaultNamespace("totem_of_undying"), 1, user.protocolVersion())), false, null).run();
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
    assertFalse(click(user, 1, 45, PICKUP, null).isCancelled());
    assertTrue(click(user, 0, 45, PICKUP, null).isCancelled());
  }

  @Test
  void recognizesTheOriginalTotemRegistryName() throws Exception {
    User user = user(315);
    var checkPart = new AutoTotem(check);
    linker.linkSubscriptionsIn(checkPart);
    user.meta().inventory().playerInventory().restoreContents(Map.of(0,
      new ItemStack(MinecraftKey.withDefaultNamespace("totem"), 1, 315)));
    click(user, 0, 36, PICKUP, null);
    var meta = checkPart.metaOf(user);
    assertTrue(field(meta.getClass(), "pickupClick").getLong(meta) > 0);
  }

  @Test
  void repeatedLockedTotemClicksKeepReportingAndACleanMoveResetsTheLevel() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      var reports = feedback.captureReports();
      User user = user(777);
      var clock = new AtomicLong(1000);
      var part = new AutoTotem(check, clock::get);
      linker.linkSubscriptionsIn(part);
      var meta = part.metaOf(user);
      var level = field(meta.getClass(), "vl");
      user.meta().inventory().playerInventory().restoreContents(Collections.singletonMap(5, null));
      var server = user.player().getInventory();
      var totem = new org.bukkit.inventory.ItemStack(Material.TOTEM_OF_UNDYING);
      for (int attempt = 0; attempt < 32; attempt++) {
        server.setItem(5, null);
        server.setItemInOffHand(totem);
        part.moveTotem(user, meta);
        clock.addAndGet(25);
        assertTrue(click(user, 0, 45, PICKUP, null).isCancelled());
        clock.addAndGet(400);
        part.finishTotemMove(user, meta, 5, totem);
        click(user, 0, 10, PICKUP, null);
        clock.addAndGet(25);
        click(user, 0, 45, PICKUP, null, true);
        assertEquals(attempt + 1, reports.size());
        if (attempt == 0) {
          assertEquals(8, level.getInt(meta));
        }
      }
      assertEquals(1000, level.getInt(meta));
      server.setItem(5, null);
      server.setItemInOffHand(totem);
      part.moveTotem(user, meta);
      part.finishTotemMove(user, meta, 5, totem);
      assertEquals(4, level.getInt(meta));
      assertSame(totem, server.getItemInOffHand());
    }
  }

  @Test
  void movesOnlyTheServerTotemAndRestoresItIfBothSlotsStillMatch() {
    User user = user(777);
    var part = new AutoTotem(check);
    var meta = part.metaOf(user);
    var tracked = user.meta().inventory().playerInventory();
    var server = user.player().getInventory();
    var totem = new org.bukkit.inventory.ItemStack(Material.TOTEM_OF_UNDYING);
    var stone = new org.bukkit.inventory.ItemStack(Material.STONE);
    tracked.restoreContents(Collections.singletonMap(5, null));
    server.setItemInOffHand(stone);
    part.moveTotem(user, meta);
    assertNull(server.getItem(5));

    server.setItemInOffHand(totem);
    server.setItem(5, stone);
    part.moveTotem(user, meta);
    assertSame(stone, server.getItem(5));
    server.setItem(5, null);
    part.moveTotem(user, meta);
    assertNull(server.getItemInOffHand());
    assertSame(totem, server.getItem(5));
    part.finishTotemMove(user, meta, 5, totem);
    assertSame(totem, server.getItemInOffHand());
    assertNull(server.getItem(5));

    part.moveTotem(user, meta);
    server.setItemInOffHand(stone);
    part.finishTotemMove(user, meta, 5, totem);
    assertSame(stone, server.getItemInOffHand());
    assertSame(totem, server.getItem(5));
    server.setItemInOffHand(null);
    server.setItem(5, stone);
    part.finishTotemMove(user, meta, 5, totem);
    assertNull(server.getItemInOffHand());
    assertSame(stone, server.getItem(5));
  }

  private static PacketReceiveEvent click(User user, int container, int slot, WindowClickType type, String itemName) {
    return click(user, container, slot, type, itemName, false);
  }

  private static PacketReceiveEvent click(User user, int container, int slot, WindowClickType type, String itemName, boolean cancelled) {
    return click(user, container, slot, type, itemName, cancelled, 0);
  }

  private static PacketReceiveEvent click(
    User user, int container, int slot, WindowClickType type, String itemName, boolean cancelled, int button
  ) {
    int protocol = user.protocolVersion();
    MinecraftKey item = itemName == null ? null : MinecraftKey.withDefaultNamespace(itemName);
    WindowClickHeaderPacket packet = roundTrip(SERVERBOUND, WINDOW_CLICK, protocol, out -> {
      if (protocol >= 768) VARINT.encode(out, container);
      else out.writeByte(container);
      if (protocol >= 756) VARINT.encode(out, 0);
      out.writeShort(slot).writeByte(button);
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
    var event = new PacketReceiveEvent(user, packet, cancelled);
    PacketEventBus.dispatch(event);
    return event;
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}

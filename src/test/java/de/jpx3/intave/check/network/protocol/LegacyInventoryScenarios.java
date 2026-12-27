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

package de.jpx3.intave.check.network.protocol;

import de.jpx3.intave.check.combat.killaura.inventory.PacketInventoryHeuristic;
import de.jpx3.intave.check.interaction.Inventory;
import de.jpx3.intave.check.interaction.inventory.NotOpenCheck;
import de.jpx3.intave.check.interaction.inventory.OnMoveCheck;
import de.jpx3.intave.check.interaction.inventory.RegrDelayAnalyzer;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.player.InventoryTracker;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.OpenScreenPacket;
import de.jpx3.intave.packet.contract.immutable.WindowBulkItemsPacket;
import de.jpx3.intave.packet.contract.immutable.WindowClickHeaderPacket;
import de.jpx3.intave.packet.contract.mutable.MutableClientCommandPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerLookPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.share.ClientCommand;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.WindowClickType;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.function.ThrowingConsumer;

import java.util.function.LongSupplier;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.share.WindowClickType.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;
import static org.junit.jupiter.api.Assertions.*;

final class LegacyInventoryScenarios extends LegacyPacketScenarios {
  private int actionNumber;
  private long nowMillis = 10_000;

  static DynamicTest inventory(String setting, ThrowingConsumer<LegacyInventoryScenarios> test) {
    return scenario(setting, LegacyInventoryScenarios::new, test);
  }

  private void linkInventory() throws ReflectiveOperationException {
    var inventory = enabledCheck(Inventory.class);
    linker.linkSubscriptionsIn(new InventoryTracker());
    linker.linkSubscriptionsIn(new NotOpenCheck(inventory));
    linker.linkSubscriptionsIn(new OnMoveCheck(inventory));
    linker.linkSubscriptionsIn(new PacketInventoryHeuristic(combatCheck()));
    setHotbarItem(client, 0, "stone");
    setHotbarItem(client, 1, "stone");
  }

  private void open() {
    MutableClientCommandPacket command = packet(client, CLIENT_COMMAND);
    command.setCommand(ClientCommand.OPEN_INVENTORY);
    assertFalse(receive(client, CLIENT_COMMAND, command).isCancelled());
    assertTrue(client.meta().inventory().inventoryOpen());
  }

  private boolean click(int slot, WindowClickType type) {
    return click(0, slot, type, "stone");
  }

  private boolean click(int window, int slot, WindowClickType type, String item) {
    WindowClickHeaderPacket packet = roundTrip(SERVERBOUND, WINDOW_CLICK, VER_1_8, out -> {
      out.writeByte(window).writeShort(slot).writeByte(type == SWAP ? 2 : 0);
      out.writeShort(++actionNumber).writeByte(type.ordinal());
      ItemStack.codecFor(VER_1_8).encode(out, type == PICKUP || type == QUICK_MOVE
        ? new ItemStack(MinecraftKey.withDefaultNamespace(item), 1, VER_1_8) : null);
    });
    return receive(client, WINDOW_CLICK, packet).isCancelled();
  }

  private void openChest(int id) {
    OpenScreenPacket chest = roundTrip(CLIENTBOUND, PacketType.Server.OPEN_WINDOW, VER_1_8, out -> {
      out.writeByte(id);
      VARINT_STRING.encode(out, "minecraft:chest");
      VARINT_STRING.encode(out, "\"Chest\"");
      out.writeByte(54);
    });
    var sent = PacketEventBus.dispatch(new PacketSendEvent(client, chest));
    var reply = NativeFeedbackTestSupport.acknowledgement(client, sent.get(1));
    assertTrue(receive(client, TRANSACTION_IN, reply.packet()).isCancelled());
    actionNumber = 0;
  }

  private boolean close(int id) {
    var close = roundTrip(SERVERBOUND, CLOSE_WINDOW, VER_1_8, out -> out.writeByte(id));
    return receive(client, CLOSE_WINDOW, close).isCancelled();
  }

  void rapidTransfers(int clicksPerSecond, boolean adjacent) throws ReflectiveOperationException {
    try (var feedback = new NativeFeedbackTestSupport()) {
      var analyzer = new RegrDelayAnalyzer(enabledCheck(Inventory.class));
      field(RegrDelayAnalyzer.class, "millis").set(analyzer, (LongSupplier) () -> nowMillis);
      linker.linkSubscriptionsIn(analyzer);
      openChest(1);
      // Shift-double-click can legitimately move matching stacks across the whole chest at once.
      for (int slot = 0; slot < 36; slot++) {
        assertFalse(click(1, slot, QUICK_MOVE, "stone"));
      }
      assertFalse(close(1));
      assertClean();

      openChest(2);
      boolean cancelled = false;
      long start = nowMillis;
      long nextTick = start + 50;
      for (int index = 0; index < 36; index++) {
        if (clicksPerSecond > 0) {
          nowMillis = start + index * 1000L / clicksPerSecond;
        }
        while (nowMillis >= nextTick) {
          tick();
          client.meta().movement().tickComplete(false, false, true);
          nextTick += 50;
        }
        int slot = adjacent ? index : (index % 2 == 0 ? index / 2 : 53 - index / 2);
        cancelled |= click(2, slot, QUICK_MOVE, index % 2 == 0 ? "golden_apple" : "dirt");
      }
      cancelled |= close(2);
      assertDetected(cancelled, "sustained rapid transfers between unrelated stacks");
    }
  }

  void clickWithoutOpen(WindowClickType type) throws ReflectiveOperationException {
    try (var feedback = new NativeFeedbackTestSupport()) {
      linkInventory();
      open();
      tick();
      assertFalse(click(36, type));
      assertFalse(receive(client, CLOSE_WINDOW).isCancelled());
      tick();
      assertFalse(client.meta().inventory().inventoryOpen());
      assertClean();
      assertDetected(click(37, type), type + " in a closed player inventory");
    }
  }

  void movingClick(int forward, int strafe, boolean sneaking) throws ReflectiveOperationException {
    try (var feedback = new NativeFeedbackTestSupport()) {
      linkInventory();
      open();
      tick();
      assertFalse(click(36, QUICK_MOVE));
      assertClean();

      confirmWalking(forward, strafe, sneaking);
      assertDetected(click(37, QUICK_MOVE), "a click during confirmed movement");
    }
  }

  void deferredClick(WindowClickType type) throws ReflectiveOperationException {
    deferredClick(type, 0);
  }

  private void openAndWait(int waitingTicks) {
    open();
    for (int tick = 0; tick < waitingTicks; tick++) {
      tick();
    }
  }

  void deferredClick(WindowClickType type, int waitingTicks) throws ReflectiveOperationException {
    try (var feedback = new NativeFeedbackTestSupport()) {
      linkInventory();
      openAndWait(waitingTicks);
      assertFalse(click(36, type), "replaying a click while stationary");
      tick();
      assertFalse(close(0));
      tick();
      openAndWait(waitingTicks);
      confirmWalking(1, 0, false);
      assertFalse(move(POSITION, client.meta().movement().position(), true).isCancelled());
      assertClean();
      assertTrue(click(37, type), "a queued click while still walking in the open inventory");
      assertEquals(1, reports);
    }
  }

  void movingChestClick() throws ReflectiveOperationException {
    try (var feedback = new NativeFeedbackTestSupport()) {
      linkInventory();
      openChest(1);
      WindowBulkItemsPacket contents = roundTrip(CLIENTBOUND, PacketType.Server.WINDOW_ITEMS, VER_1_8, out -> {
        int slots = 54 + 36;
        out.writeByte(1).writeShort(slots);
        var stone = new ItemStack(MinecraftKey.withDefaultNamespace("stone"), 1, VER_1_8);
        for (int slot = 0; slot < slots; slot++) {
          ItemStack.codecFor(VER_1_8).encode(out, slot < 2 ? stone : null);
        }
      });
      var sent = PacketEventBus.dispatch(new PacketSendEvent(client, contents));
      var reply = NativeFeedbackTestSupport.acknowledgement(client, sent.getLast());
      assertTrue(receive(client, TRANSACTION_IN, reply.packet()).isCancelled());
      tick();
      assertTrue(client.meta().inventory().inventoryOpen());
      assertTrue(client.meta().inventory().playerInventory().acceptsMenuClick(VER_1_8, 1, 1));
      assertFalse(click(1, 0, QUICK_MOVE, "stone"));
      assertClean();
      confirmWalking(0, 1, false);
      assertTrue(click(1, 1, QUICK_MOVE, "stone"), "moving during a chest transfer");
      assertEquals(1, reports);
    }
  }

  void instantClose() throws ReflectiveOperationException {
    linkInventory();
    open();
    tick();
    assertFalse(receive(client, CLOSE_WINDOW).isCancelled());
    tick();
    assertClean();
    open();
    boolean cancelled = click(36, QUICK_MOVE);
    cancelled |= receive(client, CLOSE_WINDOW).isCancelled();
    assertDetected(cancelled, "inventory opened, used and closed before movement");
  }

  void attackWhileOpen() throws ReflectiveOperationException {
    linkInventory();
    linkSwingChecks();
    receive(client, ARM_ANIMATION);
    assertFalse(attack().isCancelled());
    tick();
    open();
    tick();
    assertFalse(click(36, QUICK_MOVE));
    tick();
    assertTrue(client.meta().inventory().inventoryOpen());
    assertClean();
    for (int hit = 0; hit < 3; hit++) {
      receive(client, ARM_ANIMATION);
      assertTrue(attack().isCancelled(), "inventory still open on attack " + hit);
      assertEquals(hit + 1, reports);
      tick();
    }
    assertFalse(close(0));
    assertFalse(receive(client, ARM_ANIMATION).isCancelled());
    assertFalse(attack().isCancelled());
    assertEquals(3, reports);
  }

  void attackAfterInventoryClose() throws ReflectiveOperationException {
    linkInventory();
    linkSwingChecks();
    open();
    tick();
    assertFalse(close(0));
    assertFalse(receive(client, ARM_ANIMATION).isCancelled());
    assertFalse(attack().isCancelled());
    tick();
    assertClean();
  }

  void attackAfterRespawn() throws ReflectiveOperationException {
    try (var feedback = new NativeFeedbackTestSupport()) {
      linkInventory();
      linkSwingChecks();
      open();
      tick();
      var sent = sendRespawn(client, false);
      var reply = NativeFeedbackTestSupport.acknowledgement(client, sent.getLast());
      assertTrue(receive(client, TRANSACTION_IN, reply.packet()).isCancelled());
      assertFalse(client.meta().inventory().inventoryOpen());
      assertFalse(receive(client, ARM_ANIMATION).isCancelled());
      assertFalse(attack().isCancelled());
      tick();
      assertClean();
    }
  }

  void rotateWithOpenInventory(boolean clickWhileTurning) throws ReflectiveOperationException {
    linkInventory();
    for (int turn = 1; turn <= 4; turn++) {
      assertFalse(turn(turn));
    }
    assertClean();
    open();
    tick();
    boolean cancelled = false;
    for (int turn = 5; turn <= 8; turn++) {
      if (clickWhileTurning) {
        cancelled |= click(36, PICKUP);
      }
      cancelled |= turn(turn);
    }
    assertDetected(cancelled, "continued looking around without closing the inventory");
  }

  private boolean turn(int step) {
    MutablePlayerLookPacket look = packet(client, LOOK);
    look.setYaw(step * 10);
    return receive(client, LOOK, look).isCancelled();
  }
}

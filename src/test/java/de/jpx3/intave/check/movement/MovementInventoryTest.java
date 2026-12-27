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

package de.jpx3.intave.check.movement;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.access.check.MitigationStrategy;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.interaction.Inventory;
import de.jpx3.intave.check.interaction.inventory.NotOpenCheck;
import de.jpx3.intave.config.ConfigurationService;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.player.InventoryTracker;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.player.inventory.InventoryTestConnection;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.user.User;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

final class MovementInventoryTest {
  private final YamlConfiguration settings = new YamlConfiguration();
  private final IntavePlugin previousPlugin = IntavePlugin.singletonInstance();
  private NativeFeedbackTestSupport feedback;
  private InventoryTestConnection connection;
  private User user;

  @BeforeEach
  void setUp() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    feedback.linker.linkSubscriptionsIn(new InventoryTracker());
    connection = new InventoryTestConnection(774);
    user = connection.user;

    var plugin = withoutConstructor(IntavePlugin.class);
    var config = new ConfigurationService();
    field(ConfigurationService.class, "configuration").set(config, settings);
    field(IntavePlugin.class, "configService").set(plugin, config);
    field(IntavePlugin.class, "singletonInstance").set(null, plugin);
  }

  @AfterEach
  void tearDown() throws Exception {
    field(IntavePlugin.class, "singletonInstance").set(null, previousPlugin);
    connection.close();
    feedback.close();
  }

  @Test
  void eachMovementFlagRestartsTheHalfSecondDenialEvenWithInventoryClosingDisabled() {
    settings.set("check.movement.on-detection.close-inventory", false);
    var movement = new Movement();
    var violations = user.meta().violationLevel();
    long duration = TimeUnit.MILLISECONDS.toNanos(500);
    assertEquals(0, violations.denyPlacementAndAttacksUntilNanos);
    for (int flag = 0; flag < 2; flag++) {
      long before = System.nanoTime();
      movement.onViolation(user);
      long after = System.nanoTime();
      long deadline = violations.denyPlacementAndAttacksUntilNanos;
      assertTrue(deadline - before >= duration);
      assertTrue(deadline - after <= duration);
      violations.denyPlacementAndAttacksUntilNanos -= TimeUnit.MILLISECONDS.toNanos(250);
    }
  }

  @Test
  void firstFlagClosesWindowZeroInEveryMitigationMode() throws Exception {
    var inventory = withoutConstructor(Inventory.class);
    field(Check.class, "enabled").setBoolean(inventory, true);
    feedback.linker.linkSubscriptionsIn(new NotOpenCheck(inventory));
    settings.set("check.movement.on-detection.close-inventory", true);
    for (var mode : MitigationStrategy.values()) {
      if (mode == MitigationStrategy.NOT_SUPPORTED) {
        continue;
      }
      settings.set("check.movement.mitigation", mode.name());
      var movement = new Movement();
      var click = WirePackets.createPlayPacket(PacketType.Client.WINDOW_CLICK, user.protocolVersion());
      PacketEventBus.dispatch(new PacketReceiveEvent(user, click));
      assertTrue(user.meta().inventory().inventoryOpen());

      movement.onViolation(user);
      connection.assertClose(0);
      assertTrue(user.meta().inventory().inventoryOpen(), mode.name());
      connection.acknowledgeClose();
      assertFalse(user.meta().inventory().inventoryOpen());
      movement.onViolation(user);
      connection.assertNoPackets();
    }
  }

  @Test
  void closesTheLatestSentMenuWhileItsOpenIsStillPending() {
    var inventory = user.meta().inventory();
    var menus = inventory.playerInventory();
    var chest = MinecraftKey.withDefaultNamespace("generic_9x3");
    menus.recordMenuOpen(1, chest).acknowledgeOpen();
    inventory.updateInventoryOpenState(true);
    var pending = menus.recordMenuOpen(300, chest);

    new Movement().onViolation(user);

    connection.assertClose(300);
    assertTrue(inventory.inventoryOpen());
    assertEquals(0, menus.sentMenuId());
    connection.acknowledgeClose();
    assertFalse(inventory.inventoryOpen());
    assertFalse(pending.acknowledgeOpen());
    connection.assertNoPackets();
  }

  @Test
  void ignoresClosedConnections() {
    user.meta().inventory().updateInventoryOpenState(true);
    user.binding().close();
    new Movement().onViolation(user);
    connection.assertNoPackets();
    assertTrue(user.meta().inventory().inventoryOpen());
  }

  @Test
  void respectsDisabledAndLegacySettingsInSilentMode() {
    settings.set("check.movement.mitigation", "SILENT");
    user.meta().inventory().updateInventoryOpenState(true);
    settings.set("check.movement.inventory-close-mode", "SILENT");
    new Movement().onViolation(user);
    connection.assertClose(0);
    connection.acknowledgeClose();

    user.meta().inventory().updateInventoryOpenState(true);
    settings.set("check.movement.on-detection.close-inventory", false);
    new Movement().onViolation(user);
    connection.assertNoPackets();
    assertTrue(user.meta().inventory().inventoryOpen());
  }

  @Test
  void partialOnDetectionSectionUsesDefaultsForOmittedSettings() {
    user.meta().inventory().updateInventoryOpenState(true);
    settings.set("check.movement.inventory-close-mode", "false");
    settings.set("check.movement.refresh-nearby-blocks-on-detection", false);
    var legacy = new Movement();
    legacy.onViolation(user);
    connection.assertNoPackets();
    assertFalse(legacy.refreshNearbyBlocksOnDetection());

    settings.set("check.movement.on-detection.reset-item-usage", false);
    var grouped = new Movement();
    grouped.onViolation(user);
    connection.assertClose(0);
    connection.acknowledgeClose();
    connection.assertNoPackets();
    assertTrue(grouped.refreshNearbyBlocksOnDetection());
  }

  private static <T> T withoutConstructor(Class<T> type) throws ReflectiveOperationException {
    return type.cast(ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(type, Object.class.getConstructor()).newInstance());
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}

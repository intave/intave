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
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.player.InventoryTracker;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.*;

final class MovementInventoryTest {
  private final YamlConfiguration settings = new YamlConfiguration();
  private final ArrayDeque<Runnable> scheduled = new ArrayDeque<>();
  private final IntavePlugin previousPlugin = IntavePlugin.singletonInstance();
  private Object previousExecutor;
  private NativeFeedbackTestSupport feedback;
  private User user;
  private PacketReceiveEvent closeAcknowledgement;

  @BeforeEach
  void setUp() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    feedback.linker.linkSubscriptionsIn(new InventoryTracker());
    var executor = field(Synchronizer.class, "synchronizationExecutor");
    previousExecutor = executor.get(null);
    executor.set(null, (Executor) scheduled::add);
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      case "closeInventory" -> {
        var close = WirePackets.createPlayPacket(PacketType.Server.CLOSE_WINDOW, user.protocolVersion());
        var sent = PacketEventBus.dispatch(new PacketSendEvent(user, close));
        closeAcknowledgement = NativeFeedbackTestSupport.acknowledgement(user, sent.getLast());
        yield true;
      }
      default -> null;
    });
    user = UserFactory.createTestUserFor(player, 774);

    var plugin = withoutConstructor(IntavePlugin.class);
    var config = new ConfigurationService();
    field(ConfigurationService.class, "configuration").set(config, settings);
    field(IntavePlugin.class, "configService").set(plugin, config);
    field(IntavePlugin.class, "singletonInstance").set(null, plugin);
  }

  @AfterEach
  void tearDown() throws Exception {
    field(IntavePlugin.class, "singletonInstance").set(null, previousPlugin);
    field(Synchronizer.class, "synchronizationExecutor").set(null, previousExecutor);
    feedback.close();
  }

  @Test
  void firstFlagClosesWindowZeroInEveryMitigationMode() throws Exception {
    var inventory = withoutConstructor(Inventory.class);
    field(Check.class, "enabled").setBoolean(inventory, true);
    feedback.linker.linkSubscriptionsIn(new NotOpenCheck(inventory));
    settings.set("check.movement.on-detection.close-inventory", true);
    for (var mode : MitigationStrategy.values()) {
      if (mode == MitigationStrategy.NOT_SUPPORTED) continue;
      settings.set("check.movement.mitigation", mode.name());
      var movement = new Movement();
      var click = WirePackets.createPlayPacket(PacketType.Client.WINDOW_CLICK, user.protocolVersion());
      PacketEventBus.dispatch(new PacketReceiveEvent(user, click));
      assertTrue(user.meta().inventory().inventoryOpen());

      movement.onViolation(user);
      assertEquals(1, scheduled.size(), mode.name());
      assertNull(closeAcknowledgement);
      scheduled.remove().run();
      assertNotNull(closeAcknowledgement);
      assertTrue(user.meta().inventory().inventoryOpen());
      PacketEventBus.dispatch(closeAcknowledgement);
      closeAcknowledgement = null;
      assertFalse(user.meta().inventory().inventoryOpen());
      movement.onViolation(user);
      assertTrue(scheduled.isEmpty());
    }
  }

  @Test
  void respectsDisabledAndLegacySettingsInSilentMode() {
    settings.set("check.movement.mitigation", "SILENT");
    user.meta().inventory().updateInventoryOpenState(true);
    settings.set("check.movement.inventory-close-mode", "SILENT");
    new Movement().onViolation(user);
    assertEquals(1, scheduled.size());
    settings.set("check.movement.on-detection.close-inventory", false);
    new Movement().onViolation(user);
    assertEquals(1, scheduled.size());
  }

  @Test
  void partialOnDetectionSectionUsesDefaultsForOmittedSettings() {
    user.meta().inventory().updateInventoryOpenState(true);
    settings.set("check.movement.inventory-close-mode", "false");
    settings.set("check.movement.refresh-nearby-blocks-on-detection", false);
    var legacy = new Movement();
    legacy.onViolation(user);
    assertTrue(scheduled.isEmpty());
    assertFalse(legacy.refreshNearbyBlocksOnDetection());

    settings.set("check.movement.on-detection.reset-item-usage", false);
    var grouped = new Movement();
    grouped.onViolation(user);
    assertEquals(1, scheduled.size());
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

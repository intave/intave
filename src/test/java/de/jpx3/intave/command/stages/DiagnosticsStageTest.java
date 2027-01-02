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

package de.jpx3.intave.command.stages;

import ac.intave.cloud.protocol.packets.ServerboundExceptionReport;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.config.ConfigSection;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.gc.GarbageCollector;
import de.jpx3.intave.cloud.Cloud;
import de.jpx3.intave.cloud.ObjectStore;
import de.jpx3.intave.cloud.Session;
import de.jpx3.intave.cloud.protocol.CloudTokenFixture;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.test.MockEmptyInventory;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.user.meta.MetadataBundle;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.HappyGhast;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.management.BufferPoolMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import static ac.intave.cloud.protocol.Direction.SERVERBOUND;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_CRYSTALITEMS;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_FLAGS;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_INVENTORY;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_MODIFY;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_VIEW;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_5;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_6;
import static org.junit.jupiter.api.Assertions.*;

final class DiagnosticsStageTest {
  private final DiagnosticsStage diagnostics = new DiagnosticsStage(null, null);

  @Test
  void memoryRequiresDiagnosticsViewForPlayers() {
    assertTrue(diagnostics.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_VIEW), "").contains("memory"));
    assertFalse(diagnostics.canSuggest(sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY), "memory"));
  }

  @Test
  void consoleMemoryReportIncludesAllPoolsAndSystemMemory() {
    var messages = new ArrayList<String>();
    diagnostics.execute(console(messages), "memory");
    var lines = messages.stream().map(ChatColor::stripColor).toList();
    assertTrue(messages.contains(Language.ENGLISH.text("memory.jvm")));
    String nonHeap = lines.stream().filter(line -> line.startsWith("Non-heap ")).findFirst().orElseThrow();
    if (ManagementFactory.getMemoryMXBean().getNonHeapMemoryUsage().getMax() < 0) {
      assertEquals("-", nonHeap.split(" / ")[2]);
    }
    for (var pool : ManagementFactory.getMemoryPoolMXBeans()) {
      if (pool.isValid()) {
        assertTrue(lines.stream().anyMatch(line -> line.startsWith(pool.getName() + " ")), pool.getName());
      }
    }
    for (var pool : ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class)) {
      assertTrue(lines.stream().anyMatch(line -> line.startsWith(pool.getName() + " ")), pool.getName());
    }
    if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean) {
      assertTrue(lines.stream().anyMatch(line -> line.startsWith("RAM ")));
      assertTrue(lines.stream().anyMatch(line -> line.startsWith("Swap ")));
      assertTrue(lines.stream().anyMatch(line -> line.startsWith("JVM committed virtual memory ")));
    }
  }

  @Test
  void availableHeapIncludesFreeCommittedSpaceAndRemainingGrowth() {
    var messages = new ArrayList<String>();
    diagnostics.execute(console(messages), "memory");
    var lines = messages.stream().map(ChatColor::stripColor).toList();
    String heap = lines.stream().filter(line -> line.startsWith("Heap ")).findFirst().orElseThrow();
    String free = lines.stream().filter(line -> line.startsWith("Free in committed heap ")).findFirst().orElseThrow();
    String available = lines.stream().filter(line -> line.startsWith("Available up to the heap limit ")).findFirst().orElseThrow();
    long max = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getMax();
    if (max < 0) {
      assertFalse(heap.contains("%"));
      assertTrue(available.endsWith("- MiB"));
      return;
    }

    double[] sizes = numbersIn(heap);
    double usedMiB = sizes[0];
    double committedMiB = sizes[1];
    double maxMiB = sizes[2];
    double[] remaining = numbersIn(free);
    double availableMiB = numbersIn(available)[0];
    assertEquals(max / (1024.0 * 1024), maxMiB, 0.01);
    assertEquals(committedMiB - usedMiB, remaining[0], 0.02);
    assertEquals(maxMiB - committedMiB, remaining[1], 0.02);
    assertEquals(remaining[0] + remaining[1], availableMiB, 0.02);
    if (max > 0) {
      assertTrue(heap.contains("%"));
      assertEquals(100 * usedMiB / maxMiB, sizes[sizes.length - 1], 0.02);
    }
  }

  private static double[] numbersIn(String line) {
    return Pattern.compile("\\d+(?:\\.\\d+)?").matcher(line).results()
      .mapToDouble(match -> Double.parseDouble(match.group())).toArray();
  }

  @Test
  void inventoryRequiresItsOwnPermissionAndAPlayer() {
    Player player = sender(Player.class, COMMAND_DIAGNOSTICS_INVENTORY);
    assertEquals(List.of("inventory"), diagnostics.tabComplete(player, ""));
    assertEquals(List.of("replace"), diagnostics.tabComplete(player, "inventory "));
    assertFalse(diagnostics.canSuggest(sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY), "inventory"));
    assertFalse(diagnostics.canSuggest(sender(ConsoleCommandSender.class, COMMAND_DIAGNOSTICS_INVENTORY), "inventory"));
    diagnostics.inventory(UserRepository.fallback(), null);
  }

  @Test
  void inventoryLeavesStorageArmorAndOffhandUntouchedWithoutReplace() {
    var inventory = new MockEmptyInventory();
    var kit = new SurvivalInventory(inventory);
    var item = new ItemStack(Material.DIAMOND);
    inventory.setHeldItemSlot(6);
    inventory.setItem(35, item);
    assertFalse(kit.equip(false));
    assertSame(item, inventory.getItem(35));
    inventory.clear();
    inventory.setHelmet(item);
    assertFalse(kit.equip(false));
    assertSame(item, inventory.getHelmet());
    inventory.clear();
    inventory.setItemInOffHand(item);
    assertFalse(kit.equip(false));
    assertSame(item, inventory.getItemInOffHand());
    assertEquals(6, inventory.getHeldItemSlot());
    assertNull(inventory.getItem(0));
  }

  @Test
  void crystalItemsRequiresItsOwnPermissionAndASupportedPlayer() {
    Player player = sender(Player.class, COMMAND_DIAGNOSTICS_CRYSTALITEMS);
    assertEquals(List.of("crystalitems"), diagnostics.tabComplete(player, ""));
    assertFalse(diagnostics.canSuggest(sender(Player.class, COMMAND_DIAGNOSTICS_INVENTORY), "crystalitems"));
    assertFalse(diagnostics.canSuggest(sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY), "crystalitems"));
    assertFalse(diagnostics.canSuggest(sender(ConsoleCommandSender.class, COMMAND_DIAGNOSTICS_CRYSTALITEMS), "crystalitems"));
    diagnostics.crystalItems(UserRepository.fallback());

    var effects = new ArrayList<Object>();
    diagnostics.crystalItems(diagnosticUser(player, VER_1_8, effects));
    assertEquals(List.of("crystalitems.version"), effects);
  }

  @Test
  void crystalItemsGivesObsidianAndFourCrystalStacksOnlyWhenTheyFit() throws ReflectiveOperationException {
    var inventory = new MockEmptyInventory();
    var item = new ItemStack(Material.DIAMOND);
    for (int slot = 0; slot < 32; slot++) {
      inventory.setItem(slot, item);
    }
    inventory.setHeldItemSlot(4);
    inventory.setItemInOffHand(item);
    inventory.setHelmet(item);
    var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getInventory" -> inventory;
      case "isOnline" -> true;
      case "hasPermission" -> COMMAND_DIAGNOSTICS_CRYSTALITEMS.equals(args[0]);
      default -> null;
    });
    var effects = new ArrayList<Object>();
    User user = diagnosticUser(player, VER_1_9, effects);
    var executor = Synchronizer.class.getDeclaredField("synchronizationExecutor");
    executor.setAccessible(true);
    var previous = executor.get(null);
    UserRepository.manuallyRegisterUser(player, user);
    try {
      executor.set(null, (Executor) Runnable::run);
      diagnostics.execute(player, "crystalitems");
      assertEquals(List.of("crystalitems.space"), effects);
      for (int slot = 32; slot < 36; slot++) {
        assertNull(inventory.getItem(slot));
      }

      inventory.setItem(2, null);
      diagnostics.execute(player, "crystalitems");
      assertEquals(List.of("crystalitems.space", "crystalitems.given"), effects);
      assertEquals(Material.OBSIDIAN, inventory.getItem(2).getType());
      assertEquals(64, inventory.getItem(2).getAmount());
      for (int slot = 32; slot < 36; slot++) {
        assertEquals(Material.END_CRYSTAL, inventory.getItem(slot).getType());
        assertEquals(64, inventory.getItem(slot).getAmount());
      }
      assertSame(item, inventory.getItem(0));
      assertSame(item, inventory.getItemInOffHand());
      assertSame(item, inventory.getHelmet());
      assertEquals(4, inventory.getHeldItemSlot());
    } finally {
      executor.set(null, previous);
      UserRepository.unregisterUser(player);
    }
  }

  @Test
  void happyGhastRequiresAnAuthorizedPlayerWithASupportedClient() {
    Player player = sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY);
    assertTrue(diagnostics.tabComplete(player, "").contains("happyghast"));
    assertFalse(diagnostics.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_VIEW), "").contains("happyghast"));
    assertFalse(diagnostics.tabComplete(sender(ConsoleCommandSender.class, COMMAND_DIAGNOSTICS_MODIFY), "").contains("happyghast"));
    diagnostics.happyGhastCommand(UserRepository.fallback());

    var effects = new ArrayList<Object>();
    diagnostics.happyGhastCommand(diagnosticUser(player, VER_1_21_5, effects));
    assertEquals(List.of("happyghast.version"), effects);
  }

  @Test
  void happyGhastEquipsBeforeMountingAndRemovesTheGhastIfMountingFails() throws ReflectiveOperationException {
    var effects = new ArrayList<Object>();
    var allowMount = new AtomicBoolean(true);
    var loader = getClass().getClassLoader();
    var equipment = Proxy.newProxyInstance(loader, new Class<?>[]{EntityEquipment.class}, (proxy, method, args) -> {
      assertEquals("setItem", method.getName());
      effects.add(args[0]);
      effects.add(((ItemStack) args[1]).getType());
      return null;
    });
    var ghast = Proxy.newProxyInstance(loader, new Class<?>[]{HappyGhast.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "isValid" -> true;
        case "setAdult", "remove" -> effects.add(method.getName());
        case "getEquipment" -> equipment;
        case "setPassenger" -> {
          effects.add(args[0]);
          yield allowMount.get();
        }
        default -> throw new AssertionError(method);
      });
    var world = FakeWorldFactory.createWorld((method, args) -> {
      assertEquals("spawnEntity", method);
      effects.addAll(List.of(args));
      return ghast;
    });
    var location = new Location(world, 12, 72, -45);
    var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getLocation" -> location;
      case "getWorld" -> world;
      case "isOnline" -> true;
      default -> null;
    });
    User rider = diagnosticUser(player, VER_1_21_6, effects);
    var expected = new ArrayList<Object>(List.of(
      location, EntityType.HAPPY_GHAST, "setAdult", EquipmentSlot.BODY, Material.RED_HARNESS, player
    ));
    var executor = Synchronizer.class.getDeclaredField("synchronizationExecutor");
    executor.setAccessible(true);
    var previous = executor.get(null);
    try {
      executor.set(null, (Executor) Runnable::run);
      diagnostics.happyGhastCommand(rider);
      assertEquals(expected, effects);

      effects.clear();
      allowMount.set(false);
      diagnostics.happyGhastCommand(rider);
      expected.add("remove");
      expected.add("happyghast.failed");
      assertEquals(expected, effects);
    } finally {
      executor.set(null, previous);
    }
  }

  private static User diagnosticUser(Player player, int protocol, List<Object> effects) {
    return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "hasPlayer" -> true;
        case "player" -> player;
        case "protocolVersion" -> protocol;
        case "sendTranslatedMessage" -> effects.add(args[0]);
        case "unregister" -> null;
        default -> throw new AssertionError(method);
      });
  }

  @Test
  void boatLaunchRequiresAnAuthorizedPlayer() {
    assertTrue(diagnostics.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY), "").contains("boatlaunch"));
    assertFalse(diagnostics.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_VIEW), "").contains("boatlaunch"));
    assertFalse(diagnostics.tabComplete(sender(ConsoleCommandSender.class, COMMAND_DIAGNOSTICS_MODIFY), "").contains("boatlaunch"));
    diagnostics.launchBoat(UserRepository.fallback());
  }

  @Test
  void boatLaunchSendsOneUpwardVelocityOnlyToTheDriversBoat() throws ReflectiveOperationException {
    var vehicle = new AtomicReference<Entity>();
    var player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getVehicle" -> vehicle.get();
        default -> throw new AssertionError(method);
      });
    var metadata = new MetadataBundle(null, null);
    setField(metadata.protocol(), "protocolVersion", VER_1_9);
    var messages = new ArrayList<String>();
    var velocities = new ArrayList<List<Object>>();
    var user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "hasPlayer" -> true;
        case "player" -> player;
        case "meta" -> metadata;
        case "sendTranslatedMessage" -> messages.add((String) args[0]);
        case "sendVelocity" -> velocities.add(List.of(args));
        default -> throw new AssertionError(method);
      });

    diagnostics.launchBoat(user);
    vehicle.set(sender(Player.class, ""));
    diagnostics.launchBoat(user);
    vehicle.set(boatWithDriver(sender(Player.class, "")));
    diagnostics.launchBoat(user);
    assertEquals(Collections.nCopies(3, "boatlaunch.driver"), messages);
    assertTrue(velocities.isEmpty());

    vehicle.set(boatWithDriver(player));
    diagnostics.launchBoat(user);
    assertEquals(List.of(List.of(42, new Motion(0, 2, 0))), velocities);
    assertEquals(3, messages.size());

    setField(metadata.protocol(), "protocolVersion", VER_1_8);
    diagnostics.launchBoat(user);
    assertEquals(1, velocities.size());
    assertEquals(4, messages.size());
  }

  private static Boat boatWithDriver(Player driver) {
    return (Boat) Proxy.newProxyInstance(Boat.class.getClassLoader(), new Class<?>[]{Boat.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getPassenger" -> driver;
        case "getEntityId" -> 42;
        default -> throw new AssertionError(method);
      });
  }

  @Test
  void vehicleBoostSkipsUsersWithoutAPlayer() {
    diagnostics.boostVehicle(UserRepository.fallback());
  }

  @Test
  void vehicleBoostRejectsBoats() {
    var boat = (Boat) Proxy.newProxyInstance(Boat.class.getClassLoader(), new Class<?>[]{Boat.class},
      (proxy, method, args) -> {
        throw new AssertionError(method);
      });
    assertVehicleBoostRejected(boat);
  }

  @Test
  void vehicleBoostRejectsDismountedPlayers() {
    assertVehicleBoostRejected(null);
  }

  private void assertVehicleBoostRejected(Entity vehicle) {
    var messages = new ArrayList<String>();
    var player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getVehicle" -> vehicle;
        default -> throw new AssertionError(method);
      });
    User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "hasPlayer" -> true;
        case "player" -> player;
        case "sendMessage" -> {
          messages.add((String) args[0]);
          yield null;
        }
        default -> throw new AssertionError(method);
      });
    diagnostics.boostVehicle(user);
    assertEquals(1, messages.size());
    assertFalse(messages.getFirst().isBlank());
  }

  @Test
  void flagsRequiresAnAuthorizedPlayerAndLeavesVerboseAlone() {
    assertTrue(diagnostics.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_FLAGS), "").contains("flags"));
    assertFalse(diagnostics.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_VIEW), "").contains("flags"));
    assertFalse(diagnostics.tabComplete(sender(ConsoleCommandSender.class, COMMAND_DIAGNOSTICS_FLAGS), "").contains("flags"));

    var channels = EnumSet.of(MessageChannel.VIOLATION_FINE);
    var messages = new ArrayList<String>();
    User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "toggleReceive" -> {
          if (!channels.remove(args[0])) {
            channels.add((MessageChannel) args[0]);
          }
          yield null;
        }
        case "receives" -> channels.contains(args[0]);
        case "sendTranslatedMessage" -> messages.add((String) args[0]);
        default -> throw new AssertionError(method);
      });

    diagnostics.flagsCommand(user);
    assertEquals(Set.of(MessageChannel.VIOLATION_FINE, MessageChannel.DIAGNOSTIC_FLAGS), channels);
    diagnostics.flagsCommand(user);
    assertEquals(Set.of(MessageChannel.VIOLATION_FINE), channels);
    assertEquals(List.of("flags.on", "flags.off"), messages);
  }

  @Test
  void fireballSendsAnUpwardVelocityAfterTheDamageEffect() {
    var effects = new ArrayList<Object>();
    Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> {
        assertEquals("damage", method.getName());
        effects.add(args[0]);
        return null;
      });
    User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "player" -> player;
        case "sendVelocity" -> effects.add(args[0]);
        default -> throw new AssertionError(method);
      });

    diagnostics.fireballCommand(user);

    assertEquals(List.of(0.0, new Motion(0, 1.8, 0)), effects);
  }

  @Test
  void attackBotRequiresDiagnosticsModify() {
    assertTrue(diagnostics.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY), "").contains("attackbot"));
    assertFalse(diagnostics.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_VIEW), "").contains("attackbot"));
  }

  @Test
  void exceptionSimulationRequiresModifyPermissionForPlayers() {
    assertTrue(diagnostics.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY), "").contains("simexception"));
    assertFalse(diagnostics.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_VIEW), "").contains("simexception"));
  }

  @Test
  void consoleSendsTheTestReportImmediatelyAndLeavesOtherReportsForTheHeartbeat() throws ReflectiveOperationException {
    var plugin = (IntavePlugin) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(IntavePlugin.class, Object.class.getConstructor()).newInstance();
    var cloud = new Cloud();
    cloud.configInit(new ConfigSection());
    setField(plugin, "cloud", cloud);
    var stage = new DiagnosticsStage(null, plugin);
    var messages = new ArrayList<String>();
    var console = console(messages);

    stage.execute(console, "simexception");
    assertEquals(List.of(Language.ENGLISH.text("simexception.failed")), messages);
    setField(cloud.config(), "connectionSettings", CloudTokenFixture.token("localhost", 1234));
    var session = new Session(null, new ObjectStore(), Runnable::run);
    var channel = new EmbeddedChannel();
    try {
      setField(cloud, "session", session);
      setField(session, "channel", channel);
      session.protocol().overrideAvailablePackets(SERVERBOUND, Set.of("EXCEPTION_REPORT"));
      session.markStarted();
      assertTrue(cloud.collectException(new IllegalStateException("background")));
      stage.execute(console, "simexception");
      assertEquals(Language.ENGLISH.text("simexception.queued"), messages.get(1));
      var report = assertInstanceOf(ServerboundExceptionReport.class, channel.readOutbound());
      assertTrue(report.flushImmediately());
      assertEquals(DiagnosticsStage.class.getName() + "$SimulatedException", report.exceptionClass());
      assertTrue(report.message().contains("/intave diagnostics simexception"));
      assertTrue(report.stackTrace().contains("DiagnosticsStage.simulateException"));
      assertEquals(1, report.count());
      assertNull(channel.readOutbound());

      var heartbeat = Cloud.class.getDeclaredMethod("heartbeat");
      heartbeat.setAccessible(true);
      heartbeat.invoke(cloud);
      var background = assertInstanceOf(ServerboundExceptionReport.class, channel.readOutbound());
      assertEquals("background", background.message());
      assertFalse(background.flushImmediately());
      assertNull(channel.readOutbound());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  private static void setField(Object owner, String name, Object value) throws ReflectiveOperationException {
    var field = owner.getClass().getDeclaredField(name);
    field.setAccessible(true);
    field.set(owner, value);
  }

  @Test
  void blockCheckRequiresModifyPermissionAndValidClientStateIds() {
    assertTrue(diagnostics.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY), "").contains("blockcheck"));
    assertFalse(diagnostics.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_VIEW), "").contains("blockcheck"));
    assertFalse(diagnostics.tabComplete(sender(ConsoleCommandSender.class, COMMAND_DIAGNOSTICS_MODIFY), "").contains("blockcheck"));

    var messages = new ArrayList<String>();
    diagnostics.blockCheckCommand(blockCheckUser(5, messages), 1, null);
    User user = blockCheckUser(777, messages);
    diagnostics.blockCheckCommand(user, -1, null);
    diagnostics.blockCheckCommand(user, Integer.MAX_VALUE, null);
    diagnostics.blockCheckCommand(user, 0, 0);
    assertEquals(Collections.nCopies(4, "command.usage"), messages);
  }

  private static User blockCheckUser(int protocol, List<String> messages) {
    return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "protocolVersion" -> protocol;
        case "sendTranslatedMessage" -> messages.add((String) args[0]);
        default -> throw new AssertionError(method);
      });
  }

  @Test
  void fakeGhostBlockRequiresAnAuthorizedPlayer() {
    assertTrue(diagnostics.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY), "").contains("fakeghostblock"));
    assertFalse(diagnostics.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_VIEW), "").contains("fakeghostblock"));
    assertFalse(diagnostics.tabComplete(sender(ConsoleCommandSender.class, COMMAND_DIAGNOSTICS_MODIFY), "").contains("fakeghostblock"));
  }

  @Test
  void blockBreakToggleRequiresAnAuthorizedPlayer() {
    Player modifier = sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY);
    Player viewer = sender(Player.class, COMMAND_DIAGNOSTICS_VIEW);
    ConsoleCommandSender console = sender(ConsoleCommandSender.class, COMMAND_DIAGNOSTICS_MODIFY);
    assertTrue(diagnostics.tabComplete(modifier, "").contains("cancelblockbreak"));
    assertFalse(diagnostics.tabComplete(viewer, "").contains("cancelblockbreak"));
    assertFalse(diagnostics.tabComplete(console, "").contains("cancelblockbreak"));
  }

  @Test
  void onlyCancelsBlockBreaksForThePlayerWhoEnabledItUntilToggleOrLogout() {
    Player player = sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY);
    Player other = sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY);
    var metadata = new MetadataBundle(null, null);
    User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "id" -> player.getUniqueId();
        case "player" -> player;
        case "meta" -> metadata;
        case "sendTranslatedMessage", "translation", "language" -> InvocationHandler.invokeDefault(proxy, method, args);
        case "sendMessage" -> null;
        default -> throw new AssertionError(method);
      });

    assertFalse(breakBlock(player).isCancelled());
    diagnostics.cancelBlockBreakCommand(user);
    BlockBreakEvent cancelled = breakBlock(player);
    assertTrue(cancelled.isCancelled());
    assertFalse(breakBlock(other).isCancelled());

    diagnostics.cancelBlockBreakCommand(user);
    assertFalse(breakBlock(player).isCancelled());
    diagnostics.onBlockBreak(cancelled);
    assertTrue(cancelled.isCancelled(), "Disabling the mode must preserve existing cancellations");

    diagnostics.cancelBlockBreakCommand(user);
    assertTrue(breakBlock(player).isCancelled());
    GarbageCollector.clear(player.getUniqueId());
    assertFalse(breakBlock(player).isCancelled());
  }

  private BlockBreakEvent breakBlock(Player player) {
    BlockBreakEvent event = new BlockBreakEvent(null, player);
    diagnostics.onBlockBreak(event);
    return event;
  }

  private static ConsoleCommandSender console(List<String> messages) {
    return (ConsoleCommandSender) Proxy.newProxyInstance(ConsoleCommandSender.class.getClassLoader(),
      new Class<?>[]{ConsoleCommandSender.class}, (proxy, method, args) -> {
        if (!method.getName().equals("sendMessage")) {
          throw new AssertionError(method);
        }
        messages.add((String) args[0]);
        return null;
      });
  }

  private static <T extends CommandSender> T sender(Class<T> type, String permission) {
    UUID id = UUID.randomUUID();
    return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
      (proxy, method, args) -> switch (method.getName()) {
        case "getUniqueId" -> id;
        case "hasPermission" -> permission.equals(args[0]);
        default -> throw new AssertionError(method);
      }));
  }
}

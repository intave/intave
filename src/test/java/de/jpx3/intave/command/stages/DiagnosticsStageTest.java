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

package de.jpx3.intave.command.stages;

import ac.intave.cloud.protocol.packets.ServerboundExceptionReport;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.config.ConfigSection;
import de.jpx3.intave.gc.GarbageCollector;
import de.jpx3.intave.cloud.Cloud;
import de.jpx3.intave.cloud.ObjectStore;
import de.jpx3.intave.cloud.Session;
import de.jpx3.intave.cloud.protocol.CloudTokenFixture;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.share.ChunkColumnData;
import de.jpx3.intave.share.ChunkSectionData;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.PalettedContainer;
import de.jpx3.intave.share.PalettedContainerType;
import de.jpx3.intave.test.MockEmptyInventory;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.user.i18n.MessageRecipient;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.world.PalettedContainerPool;
import de.jpx3.intave.world.World;
import io.netty.channel.DefaultEventLoopGroup;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.management.BufferPoolMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import static ac.intave.cloud.protocol.Direction.SERVERBOUND;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_FLAGS;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_INVENTORY;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_MODIFY;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_VIEW;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;
import static org.junit.jupiter.api.Assertions.*;

final class DiagnosticsStageTest {
  private final DiagnosticsStage diagnostics = new DiagnosticsStage(null, null);

  @Test
  void memoryRequiresDiagnosticsViewForPlayers() {
    var root = BaseStage.singletonInstance();
    assertTrue(root.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_VIEW), "").contains("memory"));
    assertFalse(root.canSuggest(sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY), "memory"));
    assertTrue(diagnostics.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_VIEW), "").contains("memory"));
    assertFalse(diagnostics.canSuggest(sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY), "memory"));
  }

  @Test
  void memoryRanksIntaveStorageAndCountsSharedContainersOnce() throws InterruptedException {
    var registry = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
    var world = World.create();
    for (int x = 0; x < 128; x++) {
      int[] ids = new int[4096];
      ids[0] = x;
      var blocks = PalettedContainer.direct(PalettedContainerType.BLOCK_STATES, 16, ids);
      var data = new ChunkColumnData(List.of(new ChunkSectionData(1, blocks, null)));
      world.stageChunkUpdate(x, 0, registry, data, true).run();
      world.stageChunkUpdate(x, 1, registry, data, true).run();
    }
    var metadata = new MetadataBundle(null, null);
    for (int id = 0; id < 256; id++) {
      metadata.connection().enterClientEntity(new de.jpx3.intave.module.tracker.entity.Entity(id, null, false));
    }
    var messages = new LinkedBlockingQueue<String>();
    new MemoryReport(MessageRecipient.of(console(messages))).sendOverview(List.of(terrainUser(world, metadata)));
    assertEquals(Language.ENGLISH.text("memory.hotspots", 1), messages.poll(5, TimeUnit.SECONDS));
    var lines = readReportRows(messages);
    assertTrue(lines.get(0).startsWith("██████████"));
    assertTrue(lines.get(0).endsWith("Block states"));
    assertTrue(lines.stream().anyMatch(line -> line.endsWith("1.01 MiB  Packed chunk data")));
    assertTrue(lines.stream().anyMatch(line -> line.endsWith("290 KiB  Entity tracking")));
    assertTrue(lines.stream().anyMatch(line -> line.endsWith("Timing histograms")));
  }

  @Test
  void chunkMemoryRequiresDiagnosticsViewAndHandlesAnEmptyServer() throws InterruptedException {
    assertTrue(diagnostics.tabComplete(sender(Player.class, COMMAND_DIAGNOSTICS_VIEW), "").contains("chunkmemory"));
    assertFalse(diagnostics.canSuggest(sender(Player.class, COMMAND_DIAGNOSTICS_MODIFY), "chunkmemory"));
    var lines = chunkMemoryReport(List.of());
    assertEquals("Chunk arrays (estimate)  Players 0  Columns 0  Sections 0", lines.get(0));
    assertEquals("Unique containers 0  Saved 0 B (0%)", lines.get(2));
    assertEquals("Private layers 0 B  Total array data 0 B", lines.get(3));
  }

  @Test
  void chunkMemoryCountsSharedArraysByIdentityAndAddsPrivateLayersOnce() throws Exception {
    var loops = new DefaultEventLoopGroup(3);
    var players = new ArrayList<User>();
    var registry = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
    try {
      for (var world : List.of(World.create(), World.create(), World.create(PalettedContainerPool.UNSHARED))) {
        var blocks = PalettedContainer.direct(PalettedContainerType.BLOCK_STATES, 16, new int[4096]);
        var data = new ChunkColumnData(List.of(new ChunkSectionData(0, blocks, null)));
        world.stageChunkUpdate(0, 0, registry, data, true).run();
        if (players.isEmpty()) {
          world.stageBlockUpdates(List.of(new BlockUpdate(new BlockPosition(1, 2, 3), 1))).run();
        }
        world.bindToEventLoop(loops.next());
        players.add(terrainUser(world, null));
      }

      var lines = chunkMemoryReport(players);
      assertEquals("Chunk arrays (estimate)  Players 3  Columns 3  Sections 3", lines.get(0));
      assertEquals("Container data 16 KiB  Without sharing 24 KiB", lines.get(1));
      assertEquals("Unique containers 2  Saved 8 KiB (33.33%)", lines.get(2));
      double[] sizes = numbersIn(lines.get(3));
      assertEquals(2, sizes.length);
      assertEquals(1.0, sizes[0], 0.13);
      assertEquals(16 + sizes[0], sizes[1], 0.01);
    } finally {
      loops.shutdownGracefully(0, 5, TimeUnit.SECONDS).sync();
    }
  }

  private List<String> chunkMemoryReport(List<User> players) throws InterruptedException {
    var messages = new LinkedBlockingQueue<String>();
    new MemoryReport(MessageRecipient.of(console(messages))).sendChunkMemory(players);
    return readReportRows(messages);
  }

  private static List<String> readReportRows(LinkedBlockingQueue<String> messages) throws InterruptedException {
    var lines = new ArrayList<String>();
    for (int i = 0; i < 4; i++) {
      String line = messages.poll(5, TimeUnit.SECONDS);
      assertNotNull(line, lines.toString());
      lines.add(ChatColor.stripColor(line));
    }
    return lines;
  }

  private static User terrainUser(World.Client world, MetadataBundle metadata) {
    return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "world" -> world;
        case "meta" -> metadata;
        default -> throw new AssertionError(method);
      });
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

  private static ConsoleCommandSender console(Collection<String> messages) {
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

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

package de.jpx3.intave.check.interaction.scaffold.clicking;

import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.interaction.Scaffold;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.CarriedItem;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.contract.immutable.UseItemOnPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.meta.IgnoredMovement;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.EXPERIMENTAL;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

final class FastPlacePacketTest {
  private static final String MOVEMENT = "0301";
  private static final String WALL = "08000000010400000402000440000000080900";
  private static final String NEXT = "0800000001040000030200043f000000080900";
  private static final String OTHER_FACE = "08000000010400000401000440000000080900";
  private static final String AIR = "08ffffffffffffffffff00043d000000000000";
  private static final String SWING = "0a";
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private final List<Violation> reports = new ArrayList<>();
  private MinecraftVersion savedVersion;
  private Scaffold parent;
  private User user;
  private long packetNumber;
  private boolean loaded = true;
  private Material clicked = Material.STONE;

  @BeforeEach
  void setUp() throws Exception {
    savedVersion = (MinecraftVersion) field(MinecraftVersion.class, "currentVersion").get(null);
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    parent = (Scaffold) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(Scaffold.class, Object.class.getConstructor()).newInstance();
    field(Check.class, "enabled").set(parent, true);
  }

  @AfterEach
  void tearDown() throws Exception {
    linker.disable();
    field(MinecraftVersion.class, "currentVersion").set(null, savedVersion);
  }

  private void start(String name) {
    linker.disable();
    reports.clear();
    packetNumber = 0;
    clicked = name.startsWith("chest-") ? Material.CHEST : Material.STONE;
    var blocks = new BlockView() {
      @Override
      public Material typeAt(int x, int y, int z) {
        return clicked;
      }

      @Override
      public boolean isChunkLoaded(int x, int z) {
        return loaded;
      }
    };
    var world = FakeWorldFactory.createWorld((method, args) -> null);
    var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0.5, 64, 0.5);
      case "getGameMode" -> name.equals("wall-creative") ? org.bukkit.GameMode.CREATIVE : org.bukkit.GameMode.SURVIVAL;
      default -> null;
    });
    user = UserFactory.createTestUserFor(player, (owner, key) -> switch (key) {
      case "protocolVersion" -> VER_1_8;
      case "blocks" -> blocks;
      default -> null;
    });
    user.meta().movement().setPast(TELEPORT, 100);
    user.meta().movement().setPosition(0.5, 64, 0.5);
    linker.linkSubscriptionsIn(new FastPlace(user, parent, reports::add));
  }

  @Test
  void replaysOpenAugustusRecordings() throws Exception {
    var names = new HashSet<String>();
    var targets = new HashMap<String, Integer>();
    var clickPattern = new HashMap<String, Integer>();
    int frames = 0;
    var resource = Resources.resourceFromJarOrTestBuild("packets/fast-place-47.zip");
    try (var zip = new ZipInputStream(resource.read())) {
      ZipEntry entry;
      while ((entry = zip.getNextEntry()) != null) {
        String name = entry.getName().replace(".csv", "");
        assertTrue(names.add(name));
        start(name);
        var rows = new BufferedReader(new InputStreamReader(zip, UTF_8));
        assertEquals("tick,order,id,hex", rows.readLine());
        int tick = 0;
        String line;
        while ((line = rows.readLine()) != null) {
          String[] row = line.split(",");
          assertEquals(tick, Integer.parseInt(row[0]), name);
          Packet packet = decode(row[3]);
          dispatch(packet, false);
          frames++;
          if (packet instanceof PlayerMovement) {
            for (Violation report : reports) {
              assertTrue(report.flagSet(EXPERIMENTAL));
              assertEquals(0, report.addedViolationPoints());
              assertEquals(user.id(), report.playerId());
              switch (report.details()) {
                case "fast place target changed" -> targets.putIfAbsent(name, tick);
                case "fast place click pattern" -> clickPattern.putIfAbsent(name, tick);
                default -> fail(report.details());
              }
              System.out.println("FastPlace replay," + name + "," + tick + "," + report.details());
            }
            reports.clear();
            tick++;
          }
        }
        assertEquals(600, tick, name);
        assertTrue(reports.isEmpty(), name);
      }
    }
    assertEquals(78, names.size());
    assertEquals(85783, frames);
    assertEquals(Map.of("wall-no-delay", 137, "wall-one-no-delay", 16, "wall-always-no-delay", 16,
      "wall-delay-double", 16, "row-no-delay", 28, "row-one-no-delay", 9, "row-always-no-delay", 9), targets);
    assertEquals(Set.of("wall-fast", "wall-always", "wall-no-delay", "wall-auto", "wall-swap", "wall-creative",
      "wall-fast-repeat", "bridge-fast", "bridge-always", "bridge-no-delay", "bridge-always-no-delay", "bridge-fast-repeat",
      "tower-fast", "tower-always", "tower-no-delay", "tower-always-no-delay", "tower-air", "tower-fast-repeat",
      "row-fast", "row-no-delay", "row-fast-repeat"), clickPattern.keySet());
    assertEquals(112, clickPattern.get("wall-fast"));
    assertEquals(94, clickPattern.get("bridge-fast"));
  }

  @Test
  void replaysSurvivalBuildingAcrossHotbarChanges() {
    start("survival");
    // Each token is one movement interval from a protocol 47 packet log. Only the
    // request order is preserved. Use a fixed target and stone for the missing stack data.
    var session = Resources.resourceFromJarOrTestBuild("packets/fast-place-47-survival.txt");
    var flags = new ArrayList<Integer>();
    var activeTicks = new ArrayList<String>();
    int tick = 0;
    for (String line : session.readLines()) {
      for (String interval : line.split(" ")) {
        for (char action : interval.toCharArray()) {
          switch (action) {
            case 'B' -> send("08000000010400000402000140000000080900");
            case 'S' -> send(SWING);
            case 'A' -> send("08ffffffffffffffffff000140000000000000");
            case 'E' -> send("08000000010400000402ffff080900");
            case 'H' -> send("090001");
            case 'O', 'C' -> user.meta().inventory().updateInventoryOpenState(action == 'O');
            case '-' -> {}
            default -> fail("Unknown action " + action);
          }
        }
        send(MOVEMENT);
        for (var report : reports) {
          assertEquals("fast place click pattern", report.details());
          assertTrue(report.flagSet(EXPERIMENTAL));
          assertEquals(0, report.addedViolationPoints());
          flags.add(tick);
          activeTicks.add(report.granular().get("active ticks"));
        }
        reports.clear();
        tick++;
      }
    }
    assertEquals(1280, tick);
    assertEquals(List.of(265, 526, 831, 946, 1145), flags);
    assertEquals(List.of("64", "80", "80", "64", "64"), activeTicks);
  }

  @Test
  void requiresTwoBoundedChangesAndCountsEachTickOnce() {
    start("wall");
    send(WALL, SWING, NEXT, SWING, MOVEMENT);
    send(WALL, SWING, NEXT, SWING, WALL, SWING, MOVEMENT);
    send(WALL, SWING, WALL, SWING, MOVEMENT);
    send(WALL, SWING, MOVEMENT, NEXT, SWING, MOVEMENT);
    send(WALL, AIR, NEXT, SWING, MOVEMENT);
    send(WALL, SWING, NEXT, "0b010000", SWING, MOVEMENT);
    assertTrue(reports.isEmpty());
    send(WALL, SWING, OTHER_FACE, SWING, MOVEMENT);
    assertEquals(1, reports.size());
    assertEquals("fast place target changed", reports.get(0).details());
    send(WALL, SWING, NEXT, SWING, MOVEMENT);
    assertEquals(1, reports.size());
  }

  @Test
  void clickPatternRequiresUninterruptedBuildingThroughTheEarlyWindow() {
    start("wall");
    send(MOVEMENT);
    clickWindow(48, false);
    for (int i = 0; i < 10; i++) {
      send(MOVEMENT);
    }
    clickWindow(48, false);
    send("090001", MOVEMENT);
    clickWindow(63, false);
    assertTrue(reports.isEmpty());
    send(WALL, SWING, MOVEMENT);
    assertEquals(1, reports.size());
    assertEquals("fast place click pattern", reports.get(0).details());
    assertEquals("64", reports.get(0).granular().get("active ticks"));
    clickWindow(48, false);
    assertEquals(1, reports.size());
  }

  @Test
  void repeatedDoubleClicksWithoutFourConsecutiveActiveTicksDoNotFlag() {
    start("wall");
    send(MOVEMENT);
    for (int i = 0; i < 80; i++) {
      send(WALL, SWING);
      if (i % 8 == 0) {
        send(AIR);
      }
      send(MOVEMENT);
      if (i % 3 == 2 || i % 16 < 8) {
        send(MOVEMENT);
      }
    }
    assertTrue(reports.isEmpty());
  }

  @Test
  void failedBlockUseAndAirFallbackCountAsOnePress() {
    start("wall");
    send(MOVEMENT);
    clickWindow(160, true);
    assertTrue(reports.isEmpty());
  }

  private void clickWindow(int activeTicks, boolean fallback) {
    for (int i = 0; i < activeTicks; i++) {
      if (i % 8 == 0) {
        if (fallback) {
          send(WALL, AIR, MOVEMENT);
        } else {
          send(WALL, SWING, AIR, MOVEMENT);
        }
      } else {
        send(WALL, SWING, MOVEMENT);
      }
      if (i % 16 < 8) {
        send(MOVEMENT);
      }
    }
  }

  @Test
  void discardsUncertainBoundariesAndExpiredHistory() {
    start("wall");
    send(MOVEMENT, WALL, SWING, NEXT, SWING, MOVEMENT);
    for (int i = 0; i < 39; i++) {
      send(MOVEMENT);
    }
    send(WALL, SWING, NEXT, SWING, MOVEMENT);
    send(WALL, SWING, NEXT, SWING);
    dispatch(decode(MOVEMENT), true);
    send(MOVEMENT, WALL, SWING, NEXT, SWING, MOVEMENT);
    var ignored = decode(MOVEMENT);
    user.meta().movement().ignoreMovement((PlayerMovement) ignored, IgnoredMovement.FORWARD);
    dispatch(ignored, false);
    send(MOVEMENT, WALL, SWING, NEXT, SWING, MOVEMENT);
    send("090001", MOVEMENT, WALL, SWING, NEXT, SWING, MOVEMENT);
    user.meta().abilities().hasViewEntity = true;
    send(MOVEMENT);
    user.meta().abilities().hasViewEntity = false;
    send(MOVEMENT, WALL, SWING, NEXT, SWING, MOVEMENT);
    loaded = false;
    send(MOVEMENT);
    loaded = true;
    send(MOVEMENT, WALL, SWING, NEXT, SWING, MOVEMENT);
    user.meta().movement().setPast(TELEPORT, 0);
    send(MOVEMENT);
    user.meta().movement().setPast(TELEPORT, 100);
    send(MOVEMENT, WALL, SWING, NEXT, SWING, MOVEMENT);
    // Reported item is stone while the tracked item is cobblestone.
    send("08000000010400000402000140000000080900", SWING, MOVEMENT);
    send(WALL, SWING, NEXT, SWING, MOVEMENT);
    assertTrue(reports.isEmpty());
  }

  private void send(String... requests) {
    for (String request : requests) {
      dispatch(decode(request), false);
    }
  }

  private Packet decode(String hex) {
    var bytes = Unpooled.wrappedBuffer(ByteBufUtil.decodeHexDump(hex));
    try {
      return WirePackets.decodeServerboundPacket(PLAY, VER_1_8, bytes);
    } finally {
      bytes.release();
    }
  }

  private void dispatch(Packet packet, boolean cancelled) {
    // The clips only contain outbound packets. Seed the fixture's held type once.
    var inventory = user.meta().inventory();
    if (packet instanceof UseItemOnPacket && packet instanceof CarriedItem carried && inventory.heldItemType().isAir()) {
      ItemStack stack = carried.carriedItem();
      if (stack != null) {
        inventory.playerInventory().updateHandEquipment(PlayerHand.MAIN_HAND, stack).getAsBoolean();
      }
    }
    if (packet instanceof PlayerMovement movement && movement.hasPosition()) {
      var position = movement.position();
      user.meta().movement().setPosition(position.getX(), position.getY(), position.getZ());
    }
    var event = new PacketReceiveEvent(user, packet, cancelled, ++packetNumber);
    PacketEventBus.dispatch(event);
    assertEquals(cancelled, event.isCancelled());
    assertFalse(event.dirty());
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}

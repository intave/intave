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

package de.jpx3.intave.check.interaction;

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.cache.BlockCaches;
import de.jpx3.intave.block.mining.MiningSpeed;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.shape.ShapeResolverPipeline;
import de.jpx3.intave.check.interaction.interaction.BlockInteraction;
import de.jpx3.intave.check.interaction.interaction.InteractionEmulator;
import de.jpx3.intave.check.interaction.interaction.InteractionType;
import de.jpx3.intave.check.interaction.interaction.RestartCheck;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.feedback.PendingCountingFeedbackObserver;
import de.jpx3.intave.module.tracker.block.BlockUpdateTracker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableSingleBlockChangePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.block.BlockChangedAckWirePacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.world.permission.BlockBreakPermissionCheck;
import de.jpx3.intave.world.permission.WorldPermission;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.check.interaction.interaction.InteractionEmulator.EmulationResult.*;
import static de.jpx3.intave.check.interaction.interaction.InteractionType.BREAK;
import static de.jpx3.intave.check.interaction.interaction.InteractionType.START_BREAK;
import static de.jpx3.intave.packet.contract.PacketType.Client.BLOCK_DIG;
import static de.jpx3.intave.packet.contract.PacketType.Client.CLIENT_TICK_END;
import static de.jpx3.intave.packet.contract.PacketType.Server.BLOCK_CHANGE;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.share.PlayerDigAction.ABORT_DESTROY_BLOCK;
import static de.jpx3.intave.share.PlayerDigAction.START_DESTROY_BLOCK;
import static de.jpx3.intave.share.PlayerDigAction.STOP_DESTROY_BLOCK;
import static de.jpx3.intave.version.ProtocolVersions.*;
import static org.junit.jupiter.api.Assertions.*;

final class BlockBreakPredictionTest {
  private static final BlockPosition FLOOR = new BlockPosition(0, 63, 0);
  private static final int SEQUENCE = 19;
  private static final ShapeResolverPipeline CUBES = new ShapeResolverPipeline() {
    @Override
    public BlockShape collisionShapeOf(World world, User user, Material type, int variant, int x, int y, int z) {
      return BlockShapes.originCube().contextualized(x, y, z);
    }

    @Override
    public BlockShape outlineShapeOf(World world, User user, Material type, int variant, int x, int y, int z) {
      return collisionShapeOf(world, user, type, variant, x, y, z);
    }
  };

  private NativeFeedbackTestSupport feedback;
  private InteractionEmulator emulator;
  private Field permissionCheck;
  private Object previousPermission;
  private boolean allowed = true;
  private User user;
  private BlockCache cache;

  @BeforeEach
  void setUp() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    MinecraftVersion.setCurrent(new MinecraftVersion("1.21.11"));
    feedback.linker.linkSubscriptionsIn(new BlockUpdateTracker());
    var checks = new InteractionTestSupport();
    emulator = checks.interaction.emulator();
    feedback.linker.linkSubscriptionsIn(checks.completion);
    feedback.linker.linkSubscriptionsIn(new RestartCheck(checks.interaction, checks.completion));
    feedback.linker.linkSubscriptionsIn(checks.interaction);
    permissionCheck = WorldPermission.class.getDeclaredField("blockBreakPermissionCheck");
    permissionCheck.setAccessible(true);
    previousPermission = permissionCheck.get(null);
    permissionCheck.set(null, (BlockBreakPermissionCheck) (player, block) -> allowed);
  }

  @AfterEach
  void tearDown() throws Exception {
    if (user != null) {
      UserRepository.unregisterUser(user.player());
    }
    permissionCheck.set(null, previousPermission);
    feedback.close();
  }

  @Test
  void unstartedEarlyAndAbortedStopsLeaveTheFloorSolid() {
    for (int protocol : new int[]{VER_1_8, VER_1_21_11, VER_26_3}) {
      standOnFloor(protocol, Material.STONE, 0);
      dig(STOP_DESTROY_BLOCK);
      assertEquals(Material.STONE, cache.typeAt(FLOOR));
      dig(START_DESTROY_BLOCK);
      dig(STOP_DESTROY_BLOCK);
      assertEquals(Material.STONE, cache.typeAt(FLOOR));
      dig(START_DESTROY_BLOCK);
      dig(ABORT_DESTROY_BLOCK);
      dig(STOP_DESTROY_BLOCK);
      assertEquals(Material.STONE, cache.typeAt(FLOOR));
      assertFalse(cache.isClientSpeculatingAt(0, 63, 0));
    }
  }

  @Test
  void onlyACompletedSurvivalDigPredictsRemoval() {
    for (GameMode mode : List.of(GameMode.SURVIVAL, GameMode.ADVENTURE, GameMode.SPECTATOR)) {
      standOnFloor(VER_26_3, Material.STONE, 0);
      user.meta().abilities().setGameMode(mode);
      setHotbarItem(user, 0, "diamond_pickaxe");
      float damage = MiningSpeed.damage(user, FLOOR);
      assertTrue(damage > 0 && damage < 1);
      dig(START_DESTROY_BLOCK);
      for (float progress = damage; progress < 1f; progress += damage) {
        Packet tick = WirePackets.createPlayPacket(CLIENT_TICK_END, user.protocolVersion());
        PacketEventBus.dispatch(new PacketReceiveEvent(user, tick));
      }
      assertEquals(Material.STONE, cache.typeAt(FLOOR));
      dig(STOP_DESTROY_BLOCK);
      assertEquals(mode == GameMode.SURVIVAL ? Material.AIR : Material.STONE, cache.typeAt(FLOOR));
    }
  }

  @Test
  void creativeBreaksOnlyPredictOnStart() {
    standOnFloor(VER_26_3, Material.STONE, 0);
    user.meta().abilities().setGameMode(GameMode.CREATIVE);
    dig(ABORT_DESTROY_BLOCK);
    dig(STOP_DESTROY_BLOCK);
    assertEquals(Material.STONE, cache.typeAt(FLOOR));
    dig(START_DESTROY_BLOCK);
    assertEquals(Material.AIR, cache.typeAt(FLOOR));
  }

  @Test
  void acknowledgementWithoutAnUpdateRestoresTheFloorAndItsCollision() {
    for (int protocol : new int[]{VER_1_21, VER_1_21_11}) {
      standOnFloor(protocol, Material.DEEPSLATE, 2);
      assertEquals(SUCCEEDED, mine(BREAK, STOP_DESTROY_BLOCK, SEQUENCE));
      deliver(new BlockChangedAckWirePacket(SEQUENCE - 1));
      assertEquals(Material.AIR, cache.typeAt(FLOOR));
      assertTrue(cache.collisionShapeAt(FLOOR).isEmpty());

      deliver(new BlockChangedAckWirePacket(SEQUENCE));
      assertEquals(Material.DEEPSLATE, cache.typeAt(FLOOR));
      assertEquals(2, cache.variantIndexAt(FLOOR));
      assertFalse(cache.collisionShapeAt(FLOOR).isEmpty());
      assertFalse(cache.isClientSpeculatingAt(0, 63, 0));

      deliverBlockUpdate(de.jpx3.intave.block.type.Material.AIR);
      assertNull(cache.peekStateAt(0, 63, 0));
    }
  }

  @Test
  void laterAcknowledgementIncludesAnInstantBreak() {
    standOnFloor(VER_1_21, Material.DIRT, 0);
    assertEquals(SUCCEEDED, mine(BREAK, START_DESTROY_BLOCK, SEQUENCE));
    assertEquals(Material.AIR, cache.typeAt(FLOOR));
    deliver(new BlockChangedAckWirePacket(SEQUENCE + 1));
    assertEquals(Material.DIRT, cache.typeAt(FLOOR));
  }

  @Test
  void blockUpdatesSupersedeTheRetainedFloorOnlyAtAcknowledgement() {
    for (int protocol : new int[]{VER_1_21, VER_1_21_11}) {
      for (var material : List.of(de.jpx3.intave.block.type.Material.STONE, de.jpx3.intave.block.type.Material.AIR)) {
        standOnFloor(protocol, Material.STONE, 0);
        assertEquals(SUCCEEDED, mine(BREAK, STOP_DESTROY_BLOCK, SEQUENCE));
        deliverBlockUpdate(material);
        assertTrue(cache.isClientSpeculatingAt(0, 63, 0));
        assertEquals(Material.AIR, cache.typeAt(FLOOR));

        deliver(new BlockChangedAckWirePacket(SEQUENCE));
        assertFalse(cache.isClientSpeculatingAt(0, 63, 0));
        assertFalse(cache.currentlyInOverride(0, 63, 0));
        assertNull(cache.peekStateAt(0, 63, 0));
      }
    }
  }

  @Test
  void unfinishedAndDeniedBreaksKeepTheFloor() {
    standOnFloor(VER_1_21, Material.STONE, 0);
    assertEquals(SUCCEEDED, mine(START_BREAK, START_DESTROY_BLOCK, SEQUENCE));
    assertEquals(Material.STONE, cache.typeAt(FLOOR));
    assertFalse(cache.isClientSpeculatingAt(0, 63, 0));

    allowed = false;
    assertEquals(FAILED_CRITICAL, mine(BREAK, STOP_DESTROY_BLOCK, SEQUENCE + 1));
    assertEquals(Material.STONE, cache.typeAt(FLOOR));
    assertFalse(cache.isClientSpeculatingAt(0, 63, 0));
  }

  @Test
  void unsequencedAndLegacyBreaksDoNotWaitForAcknowledgement() {
    for (int protocol : new int[]{VER_1_18_2, VER_1_19, VER_1_21}) {
      standOnFloor(protocol, Material.STONE, 0);
      assertEquals(SUCCEEDED, mine(BREAK, STOP_DESTROY_BLOCK, protocol == VER_1_19 ? SEQUENCE : -1));
      assertFalse(cache.isClientSpeculatingAt(0, 63, 0));
      assertEquals(Material.AIR, cache.typeAt(FLOOR));
    }
  }

  private void standOnFloor(int protocol, Material floor, int variant) {
    if (user != null) {
      UserRepository.unregisterUser(user.player());
    }
    World world = FakeWorldFactory.createWorld(-64, 320);
    UUID id = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getGameMode" -> org.bukkit.GameMode.SURVIVAL;
      case "getLocation" -> new Location(world, 0.5, 64, 0.5);
      case "getUniqueId" -> id;
      default -> null;
    });
    cache = BlockCaches.cacheForPlayerWithResolver(player, CUBES);
    user = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
      case "protocolVersion" -> protocol;
      case "latency" -> 0;
      case "blockCache" -> cache;
      default -> null;
    });
    UserRepository.manuallyRegisterUser(player, user);
    user.meta().connection().pendingBlockUpdates = new PendingCountingFeedbackObserver();
    var movement = user.meta().movement();
    var start = new Position(0.5, 64, 0.5);
    movement.setPosition(start);
    movement.setLastPosition(0.5, 64, 0.5);
    movement.setVerifiedLastPosition(start, "standing");
    movement.setVerifiedPosition(start);
    movement.setOnGround(true);
    movement.setRotation(0, 90);
    setHotbarItem(user, 0, null);
    cache.override(world, 0, 63, 0, floor, variant, "floor");
  }

  private void dig(PlayerDigAction action) {
    MutableBlockDigPacket packet = WirePackets.createPlayPacket(BLOCK_DIG, user.protocolVersion());
    packet.setAction(action);
    packet.setBlockPosition(FLOOR);
    packet.setDirection(Direction.UP);
    var event = new PacketReceiveEvent(user, packet);
    PacketEventBus.dispatch(event);
    assertFalse(event.isCancelled());
  }

  private InteractionEmulator.EmulationResult mine(InteractionType type, PlayerDigAction action, int sequence) {
    Material tool = cache.typeAt(FLOOR) == Material.DIRT ? Material.NETHERITE_SHOVEL : Material.IRON_PICKAXE;
    var interaction = new BlockInteraction(1, null, user.player().getWorld(), user.player(), FLOOR,
      Direction.UP.getIndex(), type, tool, null, PlayerHand.MAIN_HAND, action, Float.NaN, Float.NaN, Float.NaN, sequence);
    if (type == BREAK) {
      interaction.allowBreakPrediction();
    }
    return emulator.emulate(interaction);
  }

  private void deliverBlockUpdate(de.jpx3.intave.block.type.Material material) {
    int protocol = user.protocolVersion();
    MutableSingleBlockChangePacket update = WirePackets.createPlayPacket(BLOCK_CHANGE, protocol);
    update.setBlockUpdate(new BlockUpdate(FLOOR, Blocks.forProtocol(protocol).defaultStateId(material)));
    deliver(update);
  }

  private void deliver(Packet packet) {
    var outgoing = PacketEventBus.dispatch(new PacketSendEvent(user, packet));
    assertEquals(2, outgoing.size());
    var reply = NativeFeedbackTestSupport.acknowledgement(user, outgoing.get(1));
    PacketEventBus.dispatch(reply);
    assertTrue(reply.isCancelled());
  }
}

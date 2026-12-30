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
import de.jpx3.intave.block.state.property.BlockStateProperties;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.check.interaction.interaction.BlockInteraction;
import de.jpx3.intave.check.interaction.interaction.EmulationResult;
import de.jpx3.intave.check.interaction.interaction.InteractionEmulator;
import de.jpx3.intave.check.interaction.interaction.InteractionType;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.feedback.PendingCountingFeedbackObserver;
import de.jpx3.intave.module.tracker.block.BlockUpdateTracker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.mutable.MutableSingleBlockChangePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.block.BlockChangedAckWirePacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.world.PacketTerrain;
import de.jpx3.intave.world.permission.BlockBreakPermissionCheck;
import de.jpx3.intave.world.permission.BucketActionPermissionCheck;
import de.jpx3.intave.world.permission.WorldPermission;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.check.interaction.interaction.EmulationResult.*;
import static de.jpx3.intave.check.interaction.interaction.InteractionType.BREAK;
import static de.jpx3.intave.check.interaction.interaction.InteractionType.START_BREAK;
import static de.jpx3.intave.packet.contract.PacketType.Server.BLOCK_CHANGE;
import static de.jpx3.intave.share.PlayerDigAction.START_DESTROY_BLOCK;
import static de.jpx3.intave.share.PlayerDigAction.STOP_DESTROY_BLOCK;
import static de.jpx3.intave.version.ProtocolVersions.*;
import static org.junit.jupiter.api.Assertions.*;

final class BlockBreakPredictionTest {
  private static final BlockPosition FLOOR = new BlockPosition(0, 63, 0);
  private static final int SEQUENCE = 19;

  private NativeFeedbackTestSupport feedback;
  private InteractionEmulator emulator;
  private Field permissionCheck;
  private Object previousPermission;
  private Field bucketCheck;
  private Object previousBucketCheck;
  private boolean allowed = true;
  private User user;
  private BlockView cache;

  @BeforeEach
  void setUp() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    MinecraftVersion.setCurrent(new MinecraftVersion("1.21.11"));
    feedback.linker.linkSubscriptionsIn(new BlockUpdateTracker());
    emulator = new InteractionTestSupport().interaction.emulator();
    permissionCheck = WorldPermission.class.getDeclaredField("blockBreakPermissionCheck");
    permissionCheck.setAccessible(true);
    previousPermission = permissionCheck.get(null);
    permissionCheck.set(null, (BlockBreakPermissionCheck) (user, block) -> allowed);
    bucketCheck = WorldPermission.class.getDeclaredField("bucketActionPermissionCheck");
    bucketCheck.setAccessible(true);
    previousBucketCheck = bucketCheck.get(null);
    bucketCheck.set(null, (BucketActionPermissionCheck) (user, action, block, bucket) -> allowed);
  }

  @AfterEach
  void tearDown() throws Exception {
    if (user != null) {
      UserRepository.unregisterUser(user.player());
    }
    permissionCheck.set(null, previousPermission);
    bucketCheck.set(null, previousBucketCheck);
    feedback.close();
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
      assertEquals(2, cache.stateAt(FLOOR).indexInBlock());
      assertFalse(cache.collisionShapeAt(FLOOR).isEmpty());
      assertFalse(cache.hasSequencedPrediction(0, 63, 0));

      deliverBlockUpdate(Material.AIR);
      assertEquals(Material.AIR, cache.typeAt(FLOOR));
    }
  }

  @Test
  void queuedDigCannotPredictIntoANewWorldAtTheSameCoordinates() {
    standOnFloor(VER_1_21, Material.STONE, 0);
    var queued = new BlockInteraction(1, null, user, FLOOR, Direction.UP.getIndex(), BREAK, Material.IRON_PICKAXE,
      null, PlayerHand.MAIN_HAND, STOP_DESTROY_BLOCK, Float.NaN, Float.NaN, Float.NaN, SEQUENCE);
    user.world().resetWorldState();
    PacketTerrain.put(user, FLOOR, Material.DIRT);
    assertFalse(emulator.emulate(queued).isSuccessful());
    assertEquals(Material.DIRT, cache.typeAt(FLOOR));
    assertEquals(0, user.world().pendingPredictionCount());
  }

  @Test
  void breakingWaterloggedSlabsAndAquaticPlantsLeavesSourceWater() {
    for (var material : List.of(Material.OAK_SLAB, Material.KELP, Material.SEAGRASS)) {
      standOnFloor(VER_1_21, material, 0);
      var state = Blocks.forProtocol(user.protocolVersion()).get(material).defaultBlockState();
      if (material == Material.OAK_SLAB) {
        state = state.withProperty(BlockStateProperties.WATERLOGGED, true);
      }
      PacketTerrain.put(user, FLOOR, state);
      assertEquals(SUCCEEDED, mine(BREAK, STOP_DESTROY_BLOCK, SEQUENCE));
      assertEquals(Material.WATER, cache.typeAt(FLOOR));
      assertTrue(cache.fluidAt(FLOOR).isSource());
      deliver(new BlockChangedAckWirePacket(SEQUENCE));
      assertSame(state, cache.stateAt(FLOOR));
    }
  }

  @Test
  void bucketsChangeOnlyTheWaterloggedPropertyAndRespectInteractionPriority() {
    standOnFloor(VER_1_21, Material.OAK_TRAPDOOR, 0);
    var trapdoor = Blocks.forProtocol(user.protocolVersion()).get(Material.OAK_TRAPDOOR).defaultBlockState();
    PacketTerrain.put(user, FLOOR, trapdoor);
    use(Material.WATER_BUCKET);
    assertTrue(cache.stateAt(FLOOR).property(BlockStateProperties.OPEN));
    assertTrue(cache.fluidAt(FLOOR).isDry());
    deliver(new BlockChangedAckWirePacket(SEQUENCE));
    user.meta().movement().setSneaking(true);
    use(Material.WATER_BUCKET);
    var filled = trapdoor.withProperty(BlockStateProperties.WATERLOGGED, true);
    assertSame(filled, cache.stateAt(FLOOR));
    assertEquals(Material.AIR, cache.typeAt(FLOOR.up()));
    allowed = false;
    use(Material.BUCKET);
    assertSame(filled, cache.stateAt(FLOOR));
    allowed = true;
    use(Material.BUCKET);
    assertSame(trapdoor, cache.stateAt(FLOOR));
    deliver(new BlockChangedAckWirePacket(SEQUENCE));
    assertEquals(0, user.world().pendingPredictionCount());
  }

  @Test
  void aBucketOnlyPicksUpSourceWater() {
    standOnFloor(VER_1_21, Material.STONE, 0);
    var water = Blocks.forProtocol(user.protocolVersion()).get(Material.WATER).defaultBlockState();
    PacketTerrain.put(user, FLOOR.up(), water.withProperty(BlockStateProperties.LEVEL, 3));
    use(Material.BUCKET);
    assertEquals(0, user.world().pendingPredictionCount());
    PacketTerrain.put(user, FLOOR.up(), water);
    use(Material.BUCKET);
    assertEquals(Material.AIR, cache.typeAt(FLOOR.up()));
    deliver(new BlockChangedAckWirePacket(SEQUENCE));
    assertSame(water, cache.stateAt(FLOOR.up()));
  }

  private void use(Material item) {
    var click = new BlockInteraction(1, null, user, FLOOR, Direction.UP.getIndex(), InteractionType.INTERACT,
      item, null, PlayerHand.MAIN_HAND, null, 0.5F, 1, 0.5F, SEQUENCE);
    assertEquals(SUCCEEDED, emulator.emulate(click));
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
      for (var material : List.of(Material.STONE, Material.AIR)) {
        standOnFloor(protocol, Material.STONE, 0);
        assertEquals(SUCCEEDED, mine(BREAK, STOP_DESTROY_BLOCK, SEQUENCE));
        deliverBlockUpdate(material);
        assertTrue(cache.hasSequencedPrediction(0, 63, 0));
        assertEquals(Material.AIR, cache.typeAt(FLOOR));

        deliver(new BlockChangedAckWirePacket(SEQUENCE));
        assertFalse(cache.hasSequencedPrediction(0, 63, 0));
        assertFalse(cache.hasPrediction(0, 63, 0));
        assertEquals(material, cache.typeAt(FLOOR));
      }
    }
  }

  @Test
  void unfinishedAndDeniedBreaksKeepTheFloor() {
    standOnFloor(VER_1_21, Material.STONE, 0);
    assertEquals(SUCCEEDED, mine(START_BREAK, START_DESTROY_BLOCK, SEQUENCE));
    assertEquals(Material.STONE, cache.typeAt(FLOOR));
    assertFalse(cache.hasSequencedPrediction(0, 63, 0));

    allowed = false;
    assertEquals(FAILED_CRITICAL, mine(BREAK, STOP_DESTROY_BLOCK, SEQUENCE + 1));
    assertEquals(Material.STONE, cache.typeAt(FLOOR));
    assertFalse(cache.hasSequencedPrediction(0, 63, 0));
  }

  @Test
  void unsequencedAndLegacyBreaksDoNotWaitForAcknowledgement() {
    for (int protocol : new int[]{VER_1_18_2, VER_1_19, VER_1_21}) {
      standOnFloor(protocol, Material.STONE, 0);
      assertEquals(SUCCEEDED, mine(BREAK, STOP_DESTROY_BLOCK, protocol == VER_1_19 ? SEQUENCE : -1));
      assertFalse(cache.hasSequencedPrediction(0, 63, 0));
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
      case "getGameMode" -> GameMode.SURVIVAL;
      case "getLocation" -> new Location(world, 0.5, 64, 0.5);
      case "getUniqueId" -> id;
      default -> null;
    });
    user = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
      case "protocolVersion" -> protocol;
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
    cache = user.blocks();
    PacketTerrain.put(user, FLOOR, Blocks.forProtocol(protocol).get(floor).states().get(variant));
  }

  private EmulationResult mine(InteractionType type, PlayerDigAction action, int sequence) {
    Material tool = cache.typeAt(FLOOR) == Material.DIRT ? Material.NETHERITE_SHOVEL : Material.IRON_PICKAXE;
    return emulator.emulate(new BlockInteraction(1, null, user, FLOOR,
      Direction.UP.getIndex(), type, tool, null, PlayerHand.MAIN_HAND, action, Float.NaN, Float.NaN, Float.NaN, sequence));
  }

  private void deliverBlockUpdate(Material material) {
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

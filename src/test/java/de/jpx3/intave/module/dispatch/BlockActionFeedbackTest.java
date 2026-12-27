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

package de.jpx3.intave.module.dispatch;

import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.block.tick.piston.PistonTick;
import de.jpx3.intave.block.variant.BlockVariant;
import de.jpx3.intave.block.variant.BlockVariantRegister;
import de.jpx3.intave.check.movement.update.PistonActionUpdate;
import de.jpx3.intave.check.movement.update.ShulkerBoxActionUpdate;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.mutable.MutableBlockActionPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BlockCacheEntry;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.PistonMoveReaction;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static de.jpx3.intave.block.type.Material.NOTE_BLOCK;
import static de.jpx3.intave.block.type.Material.PISTON;
import static de.jpx3.intave.block.type.Material.PURPLE_SHULKER_BOX;
import static de.jpx3.intave.block.type.Material.STICKY_PISTON;
import static de.jpx3.intave.packet.contract.PacketType.Client.CLIENT_TICK_END;
import static de.jpx3.intave.packet.contract.PacketType.Server.BLOCK_ACTION;
import static org.junit.jupiter.api.Assertions.*;

final class BlockActionFeedbackTest {
  private static final BlockPosition POSITION = new BlockPosition(0, 64, 0);

  @Test
  void onlyStickyRetractionPullsSlimeInTheMatchingWorld() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      var dispatcher = new MovementDispatcher();
      feedback.linker.linkSubscriptionsIn(dispatcher);
      User user = client(767, null), other = client(767, null);
      user.meta().movement().setPosition(1.5, 64, 0.5);
      other.meta().movement().setPosition(1.5, 64, 0.5);
      World world = user.player().getWorld();
      dispatcher.capturePistonRetraction(new BlockPistonRetractEvent(block(world, POSITION, Material.STICKY_PISTON),
        List.of(block(world, POSITION.east(2), Material.SLIME_BLOCK),
          block(world, POSITION.east(2).up(), Material.SLIME_BLOCK)), BlockFace.WEST));
      assertTrue(user.meta().movement().tickAmbiguousUpdates.isEmpty());
      assertEquals(0, user.meta().connection().feedbackQueue().size());
      assertEquals(2, PacketEventBus.dispatch(action(other, STICKY_PISTON, 1, 5)).size());
      var normal = PacketEventBus.dispatch(action(user, PISTON, 1, 5));
      assertEquals(2, normal.size());
      acknowledge(user, normal.get(1));
      var sent = PacketEventBus.dispatch(action(user, STICKY_PISTON, 1, 5));
      assertEquals(4, sent.size());
      acknowledge(user, sent.get(0));
      var movement = user.meta().movement();
      movement.tickAmbiguousUpdates.get(0).applyTo(movement);
      var piston = movement.pistonSlimeMovements().get(0);
      assertEquals(Direction.WEST, piston.direction());
      assertEquals(List.of(POSITION.east(2), POSITION.east(2).up()), piston.slimeSources());
    }
  }

  @Test
  void slimeNearThePlayerStillSynchronizesWhenTheBaseIsDistant() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      var dispatcher = new MovementDispatcher();
      feedback.linker.linkSubscriptionsIn(dispatcher);
      User user = client(107, null);
      var movement = user.meta().movement();
      movement.setPosition(12.5, 64, 0.5);
      World world = user.player().getWorld();
      dispatcher.capturePistonExtension(new BlockPistonExtendEvent(block(world, POSITION, Material.PISTON),
        List.of(block(world, POSITION.east(12), Material.SLIME_BLOCK)), BlockFace.EAST));
      var event = action(user, PISTON, 0, 5);
      var sent = PacketEventBus.dispatch(event);
      assertEquals(3, sent.size());
      assertSame(event.packet(), sent.get(1));
      acknowledge(user, sent.get(0));
      var update = assertInstanceOf(PistonActionUpdate.class, movement.tickAmbiguousUpdates.get(0));
      update.applyTo(movement);
      assertEquals(List.of(POSITION.east(12)), movement.pistonSlimeMovements().get(0).slimeSources());
      acknowledge(user, sent.get(2));
      assertEquals(0, movement.pistonMotionToleranceRemaining);
    }
  }

  @Test
  void snapshotsPreserveMovedShapesAndClearOnlyTheMatchingAction() {
    UUID worldId = UUID.randomUUID();
    World world = FakeWorldFactory.createWorld((name, args) -> name.equals("getUID") ? worldId : null);
    Block piston = block(world, POSITION, Material.STICKY_PISTON);
    var cache = new PistonSnapshotCache((block, type) -> new BoundingBox(1, 64, 0, 2, 64.5, 1));
    var slime = block(world, POSITION.east(2), Material.SLIME_BLOCK);
    var honey = block(world, POSITION.east(3), Material.HONEY_BLOCK);
    cache.capture(piston, List.of(slime), false);
    cache.capture(piston, List.of(block(world, POSITION.east(), Material.OAK_SLAB), slime, honey,
      block(world, POSITION.east(4), Material.TORCH)), true);

    var snapshot = cache.lookup(worldId, POSITION, true);
    assertEquals(3, snapshot.blocks.size());
    assertEquals(List.of(new BoundingBox(0, 0, 0, 1, 0.5, 1)), snapshot.blocks.get(0).boxes());
    assertEquals(List.of(POSITION.east(2)), snapshot.slimeSources);
    assertTrue(snapshot.blocks.get(1).slime());
    assertTrue(snapshot.blocks.get(2).honey());
    assertSame(snapshot, cache.lookup(worldId, POSITION, true));
    assertTrue(cache.lookup(UUID.randomUUID(), POSITION, true).blocks.isEmpty());
    assertTrue(cache.lookup(worldId, POSITION.up(), true).blocks.isEmpty());

    cache.capture(piston, List.of(honey), true);
    assertTrue(cache.lookup(worldId, POSITION, true).slimeSources.isEmpty());
    cache.capture(piston, List.of(), true);
    assertTrue(cache.lookup(worldId, POSITION, true).blocks.isEmpty());
    assertEquals(List.of(POSITION.east(2)), cache.lookup(worldId, POSITION, false).slimeSources);
    assertEquals(3, snapshot.blocks.size());
  }

  @Test
  void oneEventIsSharedByRecipientsButOnlyAcknowledgedPacketsAffectMovement() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      var dispatcher = new MovementDispatcher();
      feedback.linker.linkSubscriptionsIn(dispatcher);
      User first = client(777, null);
      World world = first.player().getWorld();
      User second = client(777, null, world);
      first.meta().movement().setPosition(1.5, 64, 0.5);
      second.meta().movement().setPosition(1.5, 64, 0.5);
      dispatcher.capturePistonExtension(new BlockPistonExtendEvent(block(world, POSITION, Material.PISTON),
        List.of(block(world, POSITION.east(), Material.HONEY_BLOCK)), BlockFace.EAST));
      var cancelled = new PacketSendEvent(second, action(second, PISTON, 0, 5).packet(), true);
      assertTrue(PacketEventBus.dispatch(cancelled).isEmpty());
      var sent = PacketEventBus.dispatch(action(first, PISTON, 0, 5));
      acknowledge(first, sent.get(1));
      assertTrue(first.meta().movement().pistonTick().replaces(2, 64, 0));
      assertFalse(second.meta().movement().pistonTick().replaces(2, 64, 0));
      assertEquals(0, second.meta().connection().feedbackQueue().size());
      var other = PacketEventBus.dispatch(action(second, PISTON, 0, 5));
      acknowledge(second, other.get(1));
      assertTrue(second.meta().movement().pistonTick().replaces(2, 64, 0));
    }
  }

  @Test
  void onlyAcceptedTickEndsAfterTheBlockEventAdvanceAnIdleClient() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      var dispatcher = new MovementDispatcher();
      feedback.linker.linkSubscriptionsIn(dispatcher);
      User user = client(768, new MockFullBlockStaticPlane());
      var movement = user.meta().movement();
      double start = 2.0 + 0.6F / 2.0;
      movement.setPosition(start, 64, 0.5);
      movement.onGround = movement.lastOnGround = true;
      World world = user.player().getWorld();
      dispatcher.capturePistonExtension(new BlockPistonExtendEvent(block(world, POSITION, Material.PISTON),
        List.of(block(world, POSITION.east(), Material.SLIME_BLOCK)), BlockFace.EAST));
      var sent = PacketEventBus.dispatch(action(user, PISTON, 0, 5));
      PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 768)));
      assertEquals(start, movement.positionX());
      acknowledge(user, sent.get(1));
      PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 768), true));
      assertEquals(start, movement.positionX());
      PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 768)));
      assertEquals(start + 0.51, movement.positionX(), 1.0E-12);
      assertEquals(1, movement.baseMotionX);
      assertFalse(movement.lastOnGround);
      assertNotSame(PistonTick.EMPTY, movement.pistonTick());
      PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 768)));
      assertEquals(start + 1.01, movement.positionX(), 1.0E-12);
      assertSame(PistonTick.EMPTY, movement.pistonTick());
    }
  }

  @Test
  void acknowledgedPistonUsesEitherExplicitTicksOrLegacyTolerance() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      var dispatcher = new MovementDispatcher();
      feedback.linker.linkSubscriptionsIn(dispatcher);
      for (int protocol : new int[]{47, 107, 767, 768, 777}) {
        User user = client(protocol, null);
        var movement = user.meta().movement();
        movement.setPosition(1.5, 64, 0.5);
        var event = action(user, PISTON, 0, 5);
        World world = user.player().getWorld();
        Block base = block(world, POSITION, Material.PISTON);
        dispatcher.capturePistonExtension(new BlockPistonExtendEvent(base,
          List.of(block(world, POSITION.east(), Material.SLIME_BLOCK)), BlockFace.EAST));
        var sent = PacketEventBus.dispatch(event);
        dispatcher.capturePistonExtension(new BlockPistonExtendEvent(base, List.of(), BlockFace.EAST));
        assertTrue(movement.tickAmbiguousUpdates.isEmpty());
        assertFalse(movement.pistonTick().replaces(2, 64, 0));
        assertEquals(0, movement.pistonMotionToleranceRemaining);
        if (protocol >= 107 && protocol < 768) {
          assertEquals(4, sent.size());
          assertSame(event.packet(), sent.get(1));
          acknowledge(user, sent.get(0));
          var update = assertInstanceOf(PistonActionUpdate.class, movement.tickAmbiguousUpdates.get(0));
          assertTrue(update.constraint().isOpenBounded());
          update.applyTo(movement);
          var piston = movement.pistonSlimeMovements().get(0);
          assertEquals(Direction.EAST, piston.direction());
          assertEquals(List.of(new BlockPosition(1, 64, 0)), piston.slimeSources());
          acknowledge(user, sent.get(2));
          assertEquals(movement.currentTick(), update.constraint().notAfter());
          assertEquals(0, movement.pistonMotionToleranceRemaining);
        } else {
          assertEquals(2, sent.size());
          assertSame(event.packet(), sent.get(0));
        }
        acknowledge(user, sent.get(sent.size() - 1));
        assertEquals(protocol >= 768 ? 0 : 10, movement.pistonMotionToleranceRemaining);
        if (protocol >= 768) {
          assertTrue(movement.tickAmbiguousUpdates.isEmpty());
          assertTrue(movement.pistonTick().replaces(2, 64, 0));
        } else {
          assertFalse(movement.pistonTick().replaces(2, 64, 0));
        }
      }
    }
  }

  @Test
  @SuppressWarnings("unchecked")
  void coloredShulkerOpensAndClosesOnItsCachedFacingAxis() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
      var field = BlockVariantRegister.class.getDeclaredField("blockVariants");
      field.setAccessible(true);
      var variants = (Map<Material, Map<Integer, BlockVariant>>) field.get(null);
      var type = Material.PURPLE_SHULKER_BOX;
      var facingEast = (BlockVariant) Proxy.newProxyInstance(BlockVariant.class.getClassLoader(),
        new Class<?>[]{BlockVariant.class}, (p, method, args) ->
          method.getName().equals("enumProperty") && args[1].equals("facing") ? Direction.EAST : null);
      var previous = variants.put(type, Map.of(0, facingEast));
      try {
        var entry = new BlockCacheEntry(null, null, type, 0);
        var cache = (BlockCache) Proxy.newProxyInstance(BlockCache.class.getClassLoader(), new Class<?>[]{BlockCache.class},
          (p, method, args) -> method.getName().equals("peekStateAt") ? entry : null);
        for (int protocol : new int[]{315, 777}) {
          for (int openCount : new int[]{1, 0}) {
            User user = client(protocol, cache);
            var movement = user.meta().movement();
            movement.setPosition(0, 64, 0);
            var event = action(user, PURPLE_SHULKER_BOX, 1, openCount);
            var sent = PacketEventBus.dispatch(event);
            assertEquals(3, sent.size());
            assertSame(event.packet(), sent.get(1));
            assertTrue(movement.tickAmbiguousUpdates.isEmpty());
            acknowledge(user, sent.get(0));
            var update = assertInstanceOf(ShulkerBoxActionUpdate.class, movement.tickAmbiguousUpdates.get(0));
            assertTrue(update.constraint().isOpenBounded());
            update.applyTo(movement);
            var box = movement.shulkerBoxes().get(POSITION);
            assertEquals(openCount == 1, box.opening());
            assertEquals(Direction.EAST, box.direction());
            assertEquals(20, movement.shulkerXToleranceRemaining);
            acknowledge(user, sent.get(2));
            assertEquals(movement.currentTick(), update.constraint().notAfter());
          }
        }
      } finally {
        if (previous == null) variants.remove(type);
        else variants.put(type, previous);
      }
    }
  }

  @Test
  void cancelledEventsLeaveOnlyThePacketDrivenHead() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      var dispatcher = new MovementDispatcher();
      feedback.linker.linkSubscriptionsIn(dispatcher);
      User user = client(777, null);
      var movement = user.meta().movement();
      movement.setPosition(1.5, 64, 0.5);
      World world = user.player().getWorld();
      Block base = block(world, POSITION, Material.STICKY_PISTON);
      var extend = new BlockPistonExtendEvent(base,
        List.of(block(world, POSITION.east(), Material.SLIME_BLOCK)), BlockFace.EAST);
      var retract = new BlockPistonRetractEvent(base,
        List.of(block(world, POSITION.east(2), Material.SLIME_BLOCK)), BlockFace.WEST);
      extend.setCancelled(true);
      retract.setCancelled(true);
      dispatcher.capturePistonExtension(extend);
      dispatcher.capturePistonRetraction(retract);
      for (int action : new int[]{0, 1}) {
        var sent = PacketEventBus.dispatch(action(user, STICKY_PISTON, action, 5));
        acknowledge(user, sent.get(1));
        assertTrue(movement.pistonTick().replaces(1, 64, 0));
        assertFalse(movement.pistonTick().replaces(2, 64, 0));
      }
    }
  }

  @Test
  void shortPulseRetractsTheHeadWithoutPullingTheSlime() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      var dispatcher = new MovementDispatcher();
      feedback.linker.linkSubscriptionsIn(dispatcher);
      User user = client(777, null);
      var movement = user.meta().movement();
      movement.setPosition(1.5, 64, 0.5);
      World world = user.player().getWorld();
      dispatcher.capturePistonRetraction(new BlockPistonRetractEvent(block(world, POSITION, Material.STICKY_PISTON),
        List.of(block(world, POSITION.east(2), Material.SLIME_BLOCK)), BlockFace.WEST));
      var sent = PacketEventBus.dispatch(action(user, STICKY_PISTON, 2, 5));
      assertEquals(2, sent.size());
      acknowledge(user, sent.get(1));
      assertTrue(movement.pistonTick().replaces(1, 64, 0));
      assertFalse(movement.pistonTick().replaces(2, 64, 0));
    }
  }

  @Test
  void cancelledAndIrrelevantActionsQueueNoFeedback() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
      User user = client(777, null);
      var cancelled = new PacketSendEvent(user, action(user, PISTON, 0, 5).packet(), true);
      assertTrue(PacketEventBus.dispatch(cancelled).isEmpty());
      for (var event : List.of(action(client(107, null), PISTON, 2, 5),
        action(user, PISTON, 3, 5), action(user, PISTON, 0, 7),
        action(user, PURPLE_SHULKER_BOX, 1, 2), action(user, NOTE_BLOCK, 0, 0))) {
        var sent = PacketEventBus.dispatch(event);
        assertEquals(1, sent.size());
        assertSame(event.packet(), sent.get(0));
        assertEquals(0, event.user().meta().connection().feedbackQueue().size());
      }
    }
  }

  private static PacketSendEvent action(User user, de.jpx3.intave.block.type.Material material, int action, int data) {
    MutableBlockActionPacket packet = WirePackets.createPlayPacket(BLOCK_ACTION, user.protocolVersion());
    packet.setBlockType(material);
    packet.setBlockPosition(POSITION);
    packet.setAction(action);
    packet.setData(data);
    return new PacketSendEvent(user, packet);
  }

  private static void acknowledge(User user, Packet marker) {
    var response = NativeFeedbackTestSupport.acknowledgement(user, marker);
    PacketEventBus.dispatch(response);
    assertTrue(response.isCancelled());
  }

  private static Block block(World world, BlockPosition position, Material type) {
    return (Block) Proxy.newProxyInstance(Block.class.getClassLoader(), new Class<?>[]{Block.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getType" -> type;
        case "getPistonMoveReaction" -> type == Material.TORCH ? PistonMoveReaction.BREAK : PistonMoveReaction.MOVE;
        case "getWorld" -> world;
        case "getX" -> position.getX();
        case "getY" -> position.getY();
        case "getZ" -> position.getZ();
        default -> throw new UnsupportedOperationException(method.getName());
      });
  }

  private static User client(int protocol, BlockCache cache) {
    UUID worldId = UUID.randomUUID();
    return client(protocol, cache, FakeWorldFactory.createWorld((name, args) -> name.equals("getUID") ? worldId : null));
  }

  private static User client(int protocol, BlockCache cache, World world) {
    UUID playerId = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getUniqueId" -> playerId;
      case "isDead" -> false;
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    User result = UserFactory.createTestUserFor(player, (user, method) -> switch (method) {
      case "protocolVersion" -> protocol;
      case "blockCache" -> cache;
      default -> null;
    });
    result.meta().connection().playerWorldId = world.getUID();
    return result;
  }
}

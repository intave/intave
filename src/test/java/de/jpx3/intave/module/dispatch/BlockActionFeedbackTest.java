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
import de.jpx3.intave.block.variant.BlockVariant;
import de.jpx3.intave.block.variant.BlockVariantRegister;
import de.jpx3.intave.check.movement.update.PistonActionUpdate;
import de.jpx3.intave.check.movement.update.ShulkerBoxActionUpdate;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.mutable.MutableBlockActionPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BlockCacheEntry;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static de.jpx3.intave.packet.contract.PacketType.Server.BLOCK_ACTION;
import static org.junit.jupiter.api.Assertions.*;

final class BlockActionFeedbackTest {
  private static final BlockPosition POSITION = new BlockPosition(0, 64, 0);

  @Test
  void pistonCaptureWithoutSlimeClearsOnlyTheMatchingDirection() {
    UUID worldId = UUID.randomUUID();
    World world = FakeWorldFactory.createWorld((name, args) -> name.equals("getUID") ? worldId : null);
    Block piston = block(world, 0, Material.PISTON);
    List<Block> slime = List.of(block(world, 1, Material.SLIME_BLOCK));
    var cache = new PistonSnapshotCache();
    cache.capture(piston, slime, true);
    cache.capture(piston, slime, false);

    cache.capture(piston, List.of(block(world, 1, Material.STONE)), true);
    assertTrue(cache.slimeSources(worldId, POSITION, true).isEmpty());
    assertEquals(List.of(new BlockPosition(1, 64, 0)), cache.slimeSources(worldId, POSITION, false));

    cache.capture(piston, List.of(), false);
    assertTrue(cache.slimeSources(worldId, POSITION, false).isEmpty());
  }

  @Test
  void pistonSlimeAndCollisionToleranceFollowTheirAcknowledgements() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      var dispatcher = new MovementDispatcher();
      feedback.linker.linkSubscriptionsIn(dispatcher);
      for (int protocol : new int[]{47, 107, 777}) {
        User user = client(protocol, null);
        var movement = user.meta().movement();
        movement.setPosition(1.5, 64, 0.5);
        var event = action(user, "piston", 0, 5);
        World world = user.player().getWorld();
        dispatcher.capturePistonExtension(new BlockPistonExtendEvent(block(world, 0, Material.PISTON),
          List.of(block(world, 1, Material.SLIME_BLOCK)), BlockFace.EAST));
        var sent = PacketEventBus.dispatch(event);
        assertTrue(movement.tickAmbiguousUpdates.isEmpty());
        assertEquals(0, movement.pistonMotionToleranceRemaining);
        if (protocol >= 107) {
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
        assertEquals(10, movement.pistonMotionToleranceRemaining);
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
            var event = action(user, "purple_shulker_box", 1, openCount);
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
  void cancelledAndIrrelevantActionsQueueNoFeedback() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
      User user = client(777, null);
      var cancelled = new PacketSendEvent(user, action(user, "piston", 0, 5).packet(), true);
      assertTrue(PacketEventBus.dispatch(cancelled).isEmpty());
      for (var event : List.of(action(user, "piston", 2, 5), action(user, "piston", 0, 7),
        action(user, "purple_shulker_box", 1, 2), action(user, "note_block", 0, 0))) {
        var sent = PacketEventBus.dispatch(event);
        assertEquals(1, sent.size());
        assertSame(event.packet(), sent.get(0));
        assertEquals(0, event.user().meta().connection().feedbackQueue().size());
      }
    }
  }

  private static PacketSendEvent action(User user, String name, int action, int data) {
    MutableBlockActionPacket packet = WirePackets.createPlayPacket(BLOCK_ACTION, user.protocolVersion());
    packet.setBlockType(MinecraftKey.withDefaultNamespace(name));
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

  private static Block block(World world, int x, Material type) {
    return (Block) Proxy.newProxyInstance(Block.class.getClassLoader(), new Class<?>[]{Block.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getType" -> type;
        case "getWorld" -> world;
        case "getX" -> x;
        case "getY" -> 64;
        case "getZ" -> 0;
        default -> throw new UnsupportedOperationException(method.getName());
      });
  }

  private static User client(int protocol, BlockCache cache) {
    UUID worldId = UUID.randomUUID(), playerId = UUID.randomUUID();
    var world = FakeWorldFactory.createWorld((name, args) -> name.equals("getUID") ? worldId : null);
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getUniqueId" -> playerId;
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    return UserFactory.createTestUserFor(player, (user, method) -> switch (method) {
      case "protocolVersion" -> protocol;
      case "blockCache" -> cache;
      default -> null;
    });
  }
}

package de.jpx3.intave.world.permission;

import ac.intave.access.event.Cancellable;
import ac.intave.access.event.EventHandler;
import ac.intave.access.event.IntaveBlockBreakPermissionEvent;
import ac.intave.access.event.IntaveBlockPlacePermissionEvent;
import ac.intave.access.event.IntaveBucketActionPermissionEvent;
import ac.intave.access.event.IntaveBucketActionPermissionEvent.BucketAction;
import ac.intave.access.event.IntaveEvent;
import ac.intave.access.event.IntaveInteractionPermissionEvent;
import ac.intave.access.event.IntaveViolationEvent;
import de.jpx3.intave.accessbackend.AccessEventDispatcher;
import de.jpx3.intave.block.access.FakeFallbackBlock;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class EventPermissionResolverTest {
  private final AccessEventDispatcher events = new AccessEventDispatcher();
  private final EventPermissionResolver resolver = new EventPermissionResolver(events);
  private final Player player = FakePlayerFactory.createPlayer();

  @Test
  void unrelatedListenersDoNotTriggerBlockLookups() {
    events.register(new Object() {
      @EventHandler
      void onViolation(IntaveViolationEvent event) {
      }
    });
    var block = new FakeFallbackBlock(null) {
      @Override
      public Material getType() {
        throw new AssertionError("Unexpected block lookup");
      }
    };
    assertTrue(resolver.hasPermission(player, block));
  }

  @Test
  void accessVetoesEachActionWithThePlayerAndBlockOrItemSnapshot() {
    var received = new ArrayList<IntaveEvent>();
    var listener = new Object() {
      @EventHandler
      void onEvent(IntaveEvent event) {
        assertEquals(player.getUniqueId(), event.playerId());
        received.add(event);
        assertInstanceOf(Cancellable.class, event).setCancelled(true);
      }
    };
    events.register(listener);
    var id = UUID.randomUUID();
    var world = FakeWorldFactory.createWorld((method, args) -> method.equals("getUID") ? id : null);
    var block = new FakeFallbackBlock(world) {
      @Override public int getX() { return -1; }
      @Override public int getY() { return 64; }
      @Override public int getZ() { return 3; }
      @Override public Material getType() { return Material.STONE; }
    };
    var item = new ItemStack(Material.STONE, 2) {
      @Override public short getDurability() { return 1; }
    };
    assertFalse(resolver.hasPermission(player, block));
    assertFalse(resolver.hasPermission(player, world, false, 1, 2, 3, 5, Material.DIRT, 7));
    assertFalse(resolver.hasPermission(player, BucketAction.FILL_BUCKET, block, BlockFace.SELF, Material.BUCKET, null));
    assertFalse(resolver.hasPermission(player, Action.RIGHT_CLICK_AIR, item, null, null));
    events.unregister(listener);
    assertTrue(resolver.hasPermission(player, block));

    assertEquals(4, received.size());
    var broken = assertInstanceOf(IntaveBlockBreakPermissionEvent.class, received.get(0));
    assertEquals(id, broken.block().worldId());
    assertEquals(-1, broken.block().x());
    assertEquals("STONE", broken.block().type());
    var placed = assertInstanceOf(IntaveBlockPlacePermissionEvent.class, received.get(1));
    assertEquals("DIRT", placed.block().type());
    assertEquals(2, placed.block().y());
    assertFalse(placed.isMainHand());
    assertEquals(5, placed.enumDirection());
    assertEquals(7, placed.variant());
    var bucket = assertInstanceOf(IntaveBucketActionPermissionEvent.class, received.get(2));
    assertEquals(BucketAction.FILL_BUCKET, bucket.bucketAction());
    assertEquals("SELF", bucket.blockFace());
    assertTrue(bucket.itemInHand().isEmpty());
    var interact = assertInstanceOf(IntaveInteractionPermissionEvent.class, received.get(3));
    assertTrue(interact.block().isEmpty());
    assertTrue(interact.blockFace().isEmpty());
    assertEquals(2, interact.itemStack().orElseThrow().amount());
  }
}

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

package de.jpx3.intave.world.permission;

import ac.intave.access.event.Cancellable;
import ac.intave.access.event.EventHandler;
import ac.intave.access.event.IntaveBlockBreakPermissionEvent;
import ac.intave.access.event.IntaveBlockPlacePermissionEvent;
import ac.intave.access.event.IntaveBucketActionPermissionEvent.BucketAction;
import ac.intave.access.event.IntaveBucketActionPermissionEvent;
import ac.intave.access.event.IntaveEvent;
import ac.intave.access.event.IntaveInteractionPermissionEvent.Action;
import ac.intave.access.event.IntaveInteractionPermissionEvent;
import ac.intave.access.event.IntaveViolationEvent;
import de.jpx3.intave.accessbackend.AccessEventDispatcher;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.world.PacketTerrain;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class EventPermissionResolverTest {
  private final AccessEventDispatcher events = new AccessEventDispatcher();
  private final EventPermissionResolver resolver = new EventPermissionResolver(events);

  @Test
  void unrelatedListenersDoNotTriggerBlockLookups() {
    events.register(new Object() {
      @EventHandler
      void onViolation(IntaveViolationEvent event) {
      }
    });
    assertTrue(resolver.hasPermission(null, BlockPosition.ORIGIN));
  }

  @Test
  void accessVetoesEachActionWithThePlayerAndBlockOrItemSnapshot() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    var id = UUID.randomUUID();
    var world = FakeWorldFactory.createWorld((method, args) -> method.equals("getUID") ? id : null);
    var playerId = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getWorld" -> world;
      case "getLocation" -> new org.bukkit.Location(world, 0, 64, 0);
      case "getUniqueId" -> playerId;
      default -> null;
    });
    var user = UserFactory.createTestUserFor(player, Blocks.LATEST_PROTOCOL);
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
    var block = new BlockPosition(-1, 64, 3);
    PacketTerrain.put(user, block, Material.STONE);
    assertFalse(resolver.hasPermission(user, block));
    var stairs = Blocks.get(Material.OAK_STAIRS).states().get(7);
    assertFalse(resolver.hasPermission(user, false, new BlockPosition(1, 2, 3), Direction.EAST, stairs));
    assertFalse(resolver.hasPermission(user, BucketAction.FILL_BUCKET, block, Material.BUCKET));
    var item = new ItemStack(MinecraftKey.withDefaultNamespace("stone"), 2, user.protocolVersion());
    assertFalse(resolver.hasPermission(user, Action.RIGHT_CLICK_AIR, item, null, null));
    assertFalse(resolver.hasPermission(user, Action.RIGHT_CLICK_BLOCK, null, block, Direction.WEST));
    events.unregister(listener);
    assertTrue(resolver.hasPermission(user, block));

    assertEquals(5, received.size());
    var broken = assertInstanceOf(IntaveBlockBreakPermissionEvent.class, received.get(0));
    assertEquals(id, broken.block().worldId());
    assertEquals(-1, broken.block().x());
    assertEquals("STONE", broken.block().type());
    var placed = assertInstanceOf(IntaveBlockPlacePermissionEvent.class, received.get(1));
    assertEquals("OAK_STAIRS", placed.block().type());
    assertEquals(2, placed.block().y());
    assertFalse(placed.isMainHand());
    assertEquals(5, placed.enumDirection());
    assertEquals(7, placed.variant());
    var bucket = assertInstanceOf(IntaveBucketActionPermissionEvent.class, received.get(2));
    assertEquals(BucketAction.FILL_BUCKET, bucket.bucketAction());
    assertEquals("SELF", bucket.blockFace());
    assertTrue(bucket.itemInHand().isEmpty());
    var air = assertInstanceOf(IntaveInteractionPermissionEvent.class, received.get(3));
    assertTrue(air.block().isEmpty());
    assertTrue(air.blockFace().isEmpty());
    assertEquals(2, air.itemStack().orElseThrow().amount());
    var clicked = assertInstanceOf(IntaveInteractionPermissionEvent.class, received.get(4));
    assertEquals("STONE", clicked.block().orElseThrow().type());
    assertEquals("WEST", clicked.blockFace().orElseThrow());
    assertTrue(clicked.itemStack().isEmpty());
  }
}

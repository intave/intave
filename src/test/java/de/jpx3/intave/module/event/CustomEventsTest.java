package de.jpx3.intave.module.event;

import ac.intave.access.event.Cancellable;
import ac.intave.access.event.EventHandler;
import ac.intave.access.event.IntaveBlockBreakPermissionEvent;
import ac.intave.access.event.IntaveBlockPlacePermissionEvent;
import ac.intave.access.event.IntaveBucketActionPermissionEvent;
import ac.intave.access.event.IntaveInteractionPermissionEvent;
import de.jpx3.intave.block.access.FakeFallbackBlock;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscriptionLinker;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredListener;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class CustomEventsTest {
  private final CustomEvents events = new CustomEvents();
  private final Player player = FakePlayerFactory.createPlayer();

  @BeforeEach
  void enable() {
    events.enable();
  }

  @Test
  void accessSeesLegacyDecisionsAndCanUpdateTheResult() throws Exception {
    var calls = new ArrayList<String>();
    var plugin = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(), new Class<?>[]{Plugin.class},
      (proxy, method, args) -> method.getName().equals("isEnabled"));
    var legacy = new RegisteredListener(new Listener() {}, (listener, event) -> {
      if (event instanceof IntaveViolationEvent violation) {
        calls.add(violation.message());
        violation.suggestReaction(IntaveViolationEvent.Reaction.INTERRUPT);
      } else if (event instanceof IntaveCommandExecutionEvent command) {
        calls.add(command.command());
        command.setCommand("warn Alice");
        command.setCancelled(true);
      }
    }, EventPriority.HIGHEST, plugin, false);
    var snapshots = new ArrayList<ac.intave.access.event.IntaveViolationEvent>();
    events.events().register(new Object() {
      @EventHandler
      void onViolation(ac.intave.access.event.IntaveViolationEvent event) {
        calls.add(event.reaction().name());
        snapshots.add(event);
        event.setCancelled(true);
      }

      @EventHandler
      void onCommand(ac.intave.access.event.IntaveCommandExecutionEvent event) {
        calls.add(event.command() + " cancelled=" + event.isCancelled());
        event.setCommand("notify Alice");
        event.setCancelled(false);
      }
    });
    try (var modules = new NativeFeedbackTestSupport()) {
      modules.register(new BukkitEventSubscriptionLinker(null));
      IntaveEvent.getHandlerList().register(legacy);
      var violation = events.invokeEvent(IntaveViolationEvent.class, event ->
        event.copy(player, "timer", "accelerated", "test", 0.1, 0.3));
      assertEquals(IntaveViolationEvent.Reaction.IGNORE, violation.reaction());
      assertNull(violation.player());
      var snapshot = snapshots.getFirst();
      assertEquals(player.getUniqueId(), snapshot.playerId());
      assertEquals("accelerated (test)", snapshot.message());
      assertEquals(0.2, snapshot.addedViolationPoints());
      var command = events.invokeEvent(IntaveCommandExecutionEvent.class, event ->
        event.copy(player, "kick Alice", "timer", "accelerated", "test", 0.3, false));
      assertFalse(command.isCancelled());
      assertEquals("notify Alice", command.command());
      assertEquals(List.of("accelerated (test)", "INTERRUPT", "kick Alice", "warn Alice cancelled=true"), calls);
    } finally {
      IntaveEvent.getHandlerList().unregister(legacy);
    }
  }

  @Test
  void nestedCommandDoesNotOverwriteTheOuterEvent() {
    var nested = new ArrayList<IntaveCommandExecutionEvent>();
    events.events().register(new Object() {
      @EventHandler
      void onCommand(ac.intave.access.event.IntaveCommandExecutionEvent event) {
        if (event.command().equals("outer")) {
          nested.add(events.invokeEvent(IntaveCommandExecutionEvent.class, inner ->
            inner.copy(player, "inner", "timer", "", "", 3, true)));
        } else {
          event.setCancelled(true);
        }
      }
    });
    var outer = events.invokeEvent(IntaveCommandExecutionEvent.class, event ->
      event.copy(player, "outer", "movement", "", "", 1, false));
    assertEquals("movement", outer.violationCheck());
    assertFalse(outer.isCancelled());
    assertNotSame(outer, nested.getFirst());
    assertTrue(nested.getFirst().isCancelled());
    assertEquals("inner", nested.getFirst().command());
  }

  @Test
  void everyCorrectionTypeHasAnAccessEquivalent() {
    var types = new ArrayList<String>();
    events.events().register(new Object() {
      @EventHandler
      void onCorrection(ac.intave.access.event.IntaveCorrectionEvent event) {
        types.add(event.type().name());
      }
    });
    for (CorrectionType type : CorrectionType.values()) {
      var correction = Correction.forUnattributedMitigation().withType(type).withReason("test").build();
      events.invokeEvent(new IntaveCorrectionEvent(player, correction));
      assertEquals(type.name(), types.getLast());
    }
    assertEquals(CorrectionType.values().length, types.size());
  }

  @Test
  void unrelatedListenersDoNotTriggerBlockLookups() {
    events.events().register(new Object() {
      @EventHandler
      void onViolation(ac.intave.access.event.IntaveViolationEvent event) {
      }
    });
    var block = new FakeFallbackBlock(null) {
      @Override
      public Material getType() {
        throw new AssertionError("Unexpected block lookup");
      }
    };
    assertFalse(events.invokeEvent(AsyncIntaveBlockBreakPermissionEvent.class, event ->
      event.copy(player, block)).isCancelled());
  }

  @Test
  void permissionAndEntityDataSurviveLegacyInvalidation() {
    var received = new ArrayList<ac.intave.access.event.IntaveEvent>();
    events.events().register(new Object() {
      @EventHandler
      void onEvent(ac.intave.access.event.IntaveEvent event) {
        received.add(event);
        if (event instanceof Cancellable cancellable) {
          cancellable.setCancelled(true);
        }
      }
    });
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
    assertTrue(events.invokeEvent(AsyncIntaveBlockBreakPermissionEvent.class, event ->
      event.copy(player, block)).isCancelled());
    assertTrue(events.invokeEvent(AsyncIntaveBlockPlacePermissionEvent.class, event ->
      event.copy(player, world, false, 1, 2, 3, 5, Material.DIRT, 7)).isCancelled());
    assertTrue(events.invokeEvent(AsyncIntaveBukkitActionPermissionEvent.class, event ->
      event.copy(player, BucketAction.FILL_BUCKET, block, BlockFace.SELF, Material.BUCKET, null)).isCancelled());
    assertTrue(events.invokeEvent(AsyncIntaveInteractionPermissionEvent.class, event ->
      event.copy(player, Action.RIGHT_CLICK_AIR, item, null, null)).isCancelled());
    events.invokeEvent(IntaveCreateEmulatedEntityEvent.construct(player, 123));

    assertEquals(5, received.size());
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
    assertEquals(IntaveBucketActionPermissionEvent.BucketAction.FILL_BUCKET, bucket.bucketAction());
    assertEquals("SELF", bucket.blockFace());
    assertTrue(bucket.itemInHand().isEmpty());
    var interact = assertInstanceOf(IntaveInteractionPermissionEvent.class, received.get(3));
    assertTrue(interact.block().isEmpty());
    assertTrue(interact.blockFace().isEmpty());
    assertEquals(2, interact.itemStack().orElseThrow().amount());
    var entity = assertInstanceOf(ac.intave.access.event.IntaveCreateEmulatedEntityEvent.class, received.get(4));
    assertEquals(player.getUniqueId(), entity.observerId());
    assertEquals(123, entity.reservedEntityId());
    assertFalse(Cancellable.class.isInstance(entity));
  }
}

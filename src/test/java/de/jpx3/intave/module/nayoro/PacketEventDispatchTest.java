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

package de.jpx3.intave.module.nayoro;

import ac.intave.samples.event.*;
import ac.intave.samples.share.Direction;
import ac.intave.samples.share.Hand;
import ac.intave.samples.share.ItemCategory;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.item.HashedItemStack;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.dispatch.AttackDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.mutable.*;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.event.PacketSubscription;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BlockCacheEntry;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.ClientCommand;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class PacketEventDispatchTest {
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private final List<Event> received = new ArrayList<>();
  private final PacketEventDispatch recorder = new PacketEventDispatch((user, event) -> received.add(event));

  @AfterEach
  void unlink() {
    linker.disable();
  }

  private User recordingUser(int protocol) {
    return recordingUser(protocol, null);
  }

  private User recordingUser(int protocol, BlockCache cache) {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    linker.linkSubscriptionsIn(recorder);
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    Player player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      case "isDead" -> false;
      default -> null;
    });
    return UserFactory.createTestUserFor(player, (user, method) -> switch (method) {
      case "protocolVersion" -> protocol;
      case "blockCache" -> cache;
      default -> null;
    });
  }

  @Test
  void capturesEachAnchorUseBeforeEmulationEvenWithoutAMovement() throws Exception {
    var target = new BlockPosition(2, 64, -1);
    var shape = BlockShapes.originCube();
    var anchor = new BlockCacheEntry(shape, shape, Material.RESPAWN_ANCHOR, 0);
    var properties = BlockCacheEntry.class.getDeclaredField("properties");
    properties.setAccessible(true);
    properties.set(anchor, Map.of("charges", 0));
    BlockCache cache = (BlockCache) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{BlockCache.class},
      (proxy, method, args) -> {
        assertEquals("stateAt", method.getName());
        assertArrayEquals(new Object[]{2, 64, -1}, args);
        return anchor;
      });
    User user = recordingUser(776, cache);
    user.meta().movement().setPosition(0, 64, 0);
    user.meta().movement().noteItemUseFacing(new Rotation(90, 15));
    user.meta().inventory().playerInventory().update(776, 0, false, Map.of(
      36, new ItemStack(MinecraftKey.withDefaultNamespace("totem_of_undying"), 1, 776),
      45, new ItemStack(MinecraftKey.withDefaultNamespace("glowstone"), 3, 776)
    ), false, null).run();
    MutableUseItemOnPacket use = roundTrip(SERVERBOUND, USE_ITEM_ON, 776, out -> {
      out.writeByte(1);
      BlockPosition.WIRE_STREAM_CODEC.encode(out, target);
      out.writeByte(1).writeFloat(0.5F).writeFloat(1).writeFloat(0.25F);
      out.writeBoolean(true).writeBoolean(false).writeByte(0);
    });
    PacketSubscription hold = PacketSubscription.mutable((event, cancellation) -> cancellation.setCancelled(true));
    PacketEventBus.addListener(hold, USE_ITEM_ON);
    try {
      receive(user, USE_ITEM_ON, use, true);
      receive(user, USE_ITEM_ON, use, false);
      properties.set(anchor, Map.of("charges", 1));
      use.setHand(PlayerHand.MAIN_HAND);
      use.setSequenceNumber(1);
      receive(user, USE_ITEM_ON, use, false);
    } finally {
      PacketEventBus.removeListener(hold);
    }

    assertEquals(2, received.size());
    var first = assertInstanceOf(BlockInteractEvent.class, received.getFirst());
    assertEquals("RESPAWN_ANCHOR", first.blockType());
    assertEquals("0", first.blockProperties().get("charges"));
    assertEquals(Hand.OFF_HAND, first.hand());
    assertEquals("GLOWSTONE", first.itemInHand());
    assertEquals(3, first.amountInHand());
    assertEquals("TOTEM_OF_UNDYING", first.itemInOtherHand());
    assertEquals(0, first.sequenceNumber());
    assertEquals(Boolean.TRUE, first.inside());
    assertEquals(Direction.UP, first.face());
    assertEquals(0.25, first.hitPosition().z());
    assertEquals(90, first.rotation().yaw());
    assertEquals(65.62, first.eyePosition().y(), 0.0001);
    var second = assertInstanceOf(BlockInteractEvent.class, received.getLast());
    assertEquals("1", second.blockProperties().get("charges"));
    assertEquals(Hand.MAIN_HAND, second.hand());
    assertEquals("TOTEM_OF_UNDYING", second.itemInHand());
    assertEquals(1, second.sequenceNumber());
  }

  @Test
  void inactiveBlockUseDoesNotWaitForOtherRecordings() throws Exception {
    User user = recordingUser(47);
    Nayoro nayoro = new Nayoro();
    linker.removeSubscriptionsOf(recorder);
    linker.linkSubscriptionsIn(new PacketEventDispatch((u, event) -> received.add(event), nayoro::recordingActiveFor));
    MutableUseItemOnPacket use = WirePackets.createPlayPacket(USE_ITEM_ON, 47);
    use.setBlockPosition(new BlockPosition(2, 64, -1));
    FutureTask<Void> dispatch = new FutureTask<>(() -> receive(user, USE_ITEM_ON, use, false), null);
    Thread packetThread = new Thread(dispatch);
    try {
      synchronized (nayoro) {
        packetThread.start();
        dispatch.get(3, TimeUnit.SECONDS);
      }
    } finally {
      packetThread.join();
    }
    assertTrue(received.isEmpty());
  }

  @Test
  void blockUseDistinguishesUnknownAndEmptyHands() {
    User user = recordingUser(47);
    MutableUseItemOnPacket use = WirePackets.createPlayPacket(USE_ITEM_ON, 47);
    use.setBlockPosition(new BlockPosition(30000, 64, 0));
    receive(user, USE_ITEM_ON, use, false);
    user.meta().inventory().playerInventory().update(47, 0, false, java.util.Collections.singletonMap(36, null), false, null).run();
    receive(user, USE_ITEM_ON, use, false);

    var unknown = assertInstanceOf(BlockInteractEvent.class, received.getFirst());
    assertNull(unknown.itemInHand());
    assertEquals(0, unknown.amountInHand());
    var empty = assertInstanceOf(BlockInteractEvent.class, received.getLast());
    assertEquals("AIR", empty.itemInHand());
    assertEquals(0, empty.amountInHand());
    assertNull(empty.itemInOtherHand());
  }

  @Test
  void distinguishesLegacyAirUseAndAvoidsLookingUpDistantTargets() {
    User user = recordingUser(47);
    MutableUseItemOnPacket use = WirePackets.createPlayPacket(USE_ITEM_ON, 47);
    use.setBlockPosition(new BlockPosition(30000, 64, 0));
    receive(user, USE_ITEM_ON, use, false);
    use.clearDirection();
    receive(user, USE_ITEM_ON, use, false);

    assertEquals(2, received.size());
    var block = assertInstanceOf(BlockInteractEvent.class, received.getFirst());
    assertEquals(30000, block.blockPosition().x());
    assertNull(block.blockType());
    assertNull(block.inside());
    assertNull(block.sequenceNumber());
    assertNull(block.itemInOtherHand());
    assertEquals(Hand.MAIN_HAND, block.hand());
    assertInstanceOf(ItemActionEvent.class, received.getLast());
  }

  @Test
  void recordsTheLegacyImplicitHandAndTheModernSwingHand() {
    User legacy = recordingUser(47);
    receive(legacy, ARM_ANIMATION, WirePackets.createPlayPacket(ARM_ANIMATION, 47), false);
    assertEquals(Hand.MAIN_HAND, assertInstanceOf(ClickEvent.class, received.get(0)).hand());
    User modern = recordingUser(776);
    MutableArmAnimationPacket swing = WirePackets.createPlayPacket(ARM_ANIMATION, 776);
    swing.setHand(PlayerHand.OFF_HAND);
    receive(modern, ARM_ANIMATION, swing, true);
    receive(modern, ARM_ANIMATION, swing, false);
    assertEquals(2, received.size());
    assertEquals(Hand.OFF_HAND, assertInstanceOf(ClickEvent.class, received.get(1)).hand());
  }

  @Test
  void recordsClientInventoryEventsOnceAndInPacketOrder() {
    User user = recordingUser(47);
    MutableClientCommandPacket open = WirePackets.createPlayPacket(CLIENT_COMMAND, 47);
    open.setCommand(ClientCommand.OPEN_INVENTORY);
    receive(user, CLIENT_COMMAND, open, false);
    receive(user, CLIENT_COMMAND, open, false);
    MutableHeldItemSlotInPacket slot = WirePackets.createPlayPacket(HELD_ITEM_SLOT_IN, 47);
    slot.setSlot(4);
    receive(user, HELD_ITEM_SLOT_IN, slot, false);
    MutableBlockDigPacket drop = WirePackets.createPlayPacket(BLOCK_DIG, 47);
    drop.setAction(PlayerDigAction.DROP_ITEM);
    receive(user, BLOCK_DIG, drop, false);
    receive(user, CLOSE_WINDOW, WirePackets.createPlayPacket(CLOSE_WINDOW, 47), false);
    assertEquals(5, received.size());
    assertInstanceOf(InventoryOpenEvent.class, received.get(0));
    assertEquals(4, assertInstanceOf(SlotSwitchEvent.class, received.get(1)).slot());
    assertEquals(InventoryActionEvent.Action.SELECT_HOTBAR, assertInstanceOf(InventoryActionEvent.class, received.get(2)).action());
    assertEquals(InventoryActionEvent.Action.DROP_HELD_ONE, assertInstanceOf(InventoryActionEvent.class, received.get(3)).action());
    assertEquals(InventoryCloseEvent.Source.CLIENT, assertInstanceOf(InventoryCloseEvent.class, received.get(4)).source());
    assertFalse(user.meta().connection().assumeWindowOpen);
  }

  private static void receive(User user, Client type, Packet packet, boolean cancelled) {
    assertSame(type, packet.type());
    PacketEventBus.dispatch(new PacketReceiveEvent(user, packet, cancelled));
  }

  @Test
  void hotbarSamplesFollowAcknowledgementsAndDistinguishEmptyFromUnknown() {
    User user = recordingUser(776);
    var inventory = user.meta().inventory().playerInventory();
    MutableHeldItemSlotInPacket slot = WirePackets.createPlayPacket(HELD_ITEM_SLOT_IN, 776);
    slot.setSlot(3);
    var stack = new ItemStack(MinecraftKey.withDefaultNamespace("stone"), 4, 776);
    Runnable ack = inventory.update(776, 0, false, Map.of(39, stack), false, null);
    receive(user, HELD_ITEM_SLOT_IN, slot, false);
    assertNull(assertInstanceOf(SlotSwitchEvent.class, received.get(0)).material());
    ack.run();
    receive(user, HELD_ITEM_SLOT_IN, slot, false);
    var occupied = assertInstanceOf(SlotSwitchEvent.class, received.get(2));
    assertEquals("STONE", occupied.material());
    assertEquals(4, occupied.amount());
    inventory.update(776, 0, false, java.util.Collections.singletonMap(39, null), false, null).run();
    receive(user, HELD_ITEM_SLOT_IN, slot, false);
    assertEquals("AIR", assertInstanceOf(SlotSwitchEvent.class, received.get(4)).material());
  }

  @Test
  void tickOffsetsBelongToEachEmission() {
    User user = recordingUser(776);
    Packet tick = WirePackets.createPlayPacket(CLIENT_TICK_END, 776);
    receive(user, CLIENT_TICK_END, tick, true);
    receive(user, CLIENT_TICK_END, tick, false);
    received.get(0).withOffset(12);
    receive(user, CLIENT_TICK_END, tick, false);
    received.get(1).withOffset(37);

    assertEquals(2, received.size());
    assertNotSame(received.get(0), received.get(1));
    assertEquals(12, received.get(0).offset());
    assertEquals(37, received.get(1).offset());
  }

  @Test
  void recordsTargetAndHitPositionFromAnUnmodifiedInteraction() {
    User legacy = recordingUser(47);
    Packet use = roundTrip(SERVERBOUND, USE_ENTITY, 47,
      out -> out.writeByte(19).writeByte(2).writeFloat(.5F).writeFloat(1).writeFloat(-.25F));
    receive(legacy, USE_ENTITY, use, true);
    receive(legacy, USE_ENTITY, use, false);
    var interaction = assertInstanceOf(EntityInteractEvent.class, received.getFirst());
    assertEquals(19, interaction.target());
    assertEquals(Hand.MAIN_HAND, interaction.hand());
    assertEquals(EntityInteractEvent.Action.INTERACT_AT, interaction.action());
    assertEquals(-.25, interaction.hitPosition().z());

    User modern = recordingUser(777);
    receive(modern, USE_ENTITY, WirePackets.createPlayPacket(USE_ENTITY, 777), false);
    receive(modern, ATTACK_ENTITY, WirePackets.createPlayPacket(ATTACK_ENTITY, 777), false);
    assertEquals(3, received.size());
    assertInstanceOf(EntityInteractEvent.class, received.get(1));
    assertInstanceOf(AttackEvent.class, received.get(2));
  }

  @Test
  void samplesClientCooldownBeforeEachAttackResetsIt() {
    User user = recordingUser(777);
    linker.linkSubscriptionsIn(new AttackDispatcher());
    var tracker = user.meta().attack().attackCooldown();
    tracker.tick();
    tracker.tick();
    tracker.possibleReset();
    tracker.tick();
    Packet attack = WirePackets.createPlayPacket(ATTACK_ENTITY, 777);
    receive(user, ATTACK_ENTITY, attack, true);
    receive(user, ATTACK_ENTITY, attack, false);
    receive(user, ATTACK_ENTITY, attack, false);

    assertEquals(2, received.size());
    var first = assertInstanceOf(AttackEvent.class, received.getFirst()).cooldown();
    assertEquals(4.0, first.attackSpeed());
    assertEquals(1, first.minTicks());
    assertEquals(3, first.maxTicks());
    assertEquals(0.3F, first.minStrength());
    assertEquals(0.7F, first.maxStrength());
    var second = assertInstanceOf(AttackEvent.class, received.getLast()).cooldown();
    assertEquals(0, second.minTicks());
    assertEquals(0, second.maxTicks());
    assertEquals(0.1F, second.minStrength());
    assertEquals(0.1F, second.maxStrength());
  }

  @Test
  void samplesLegacyAttacksWithAndWithoutAClientCooldown() {
    for (int protocol : new int[]{47, 340}) {
      User user = recordingUser(protocol);
      MutableEntityUsePacket attack = WirePackets.createPlayPacket(USE_ENTITY, protocol);
      attack.setAction(EntityUseAction.ATTACK);
      receive(user, USE_ENTITY, attack, false);
    }
    assertNull(assertInstanceOf(AttackEvent.class, received.getFirst()).cooldown());
    var cooldown = assertInstanceOf(AttackEvent.class, received.getLast()).cooldown();
    assertEquals(0, cooldown.minTicks());
    assertNull(cooldown.maxTicks());
    assertEquals(0.1F, cooldown.minStrength());
    assertEquals(1.0F, cooldown.maxStrength());
  }

  @Test
  void recordsTotemPopOnlyWhenTheDeliveredStatusIsAcknowledged() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      for (int protocol : new int[]{340, 777}) {
        User user = recordingUser(protocol);
        MutableEntityStatusPacket status = WirePackets.createPlayPacket(Server.ENTITY_STATUS, protocol);
        status.setEntityId(17);
        status.setStatus((byte) 9);
        assertEquals(1, PacketEventBus.dispatch(new PacketSendEvent(user, status)).size());
        status.setStatus((byte) 35);
        assertTrue(PacketEventBus.dispatch(new PacketSendEvent(user, status, true)).isEmpty());
        var sent = PacketEventBus.dispatch(new PacketSendEvent(user, status));
        assertEquals(2, sent.size());
        assertTrue(received.isEmpty());
        PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, sent.get(1)));
        assertEquals(17, assertInstanceOf(TotemPopEvent.class, received.removeFirst()).entityId());
      }
    }
  }

  @Test
  void recordsRemainingDurabilityForSlotsCursorAndHeldItems() {
    User user = recordingUser(777);
    var bow = new ItemStack(MinecraftKey.withDefaultNamespace("bow"), 1, 777);
    bow.setComponents(bow.components()
      .with(MinecraftKey.withDefaultNamespace("max_damage"), ItemComponentValue.of(100))
      .with(MinecraftKey.withDefaultNamespace("damage"), ItemComponentValue.of(99)));
    var codec = ItemStack.codecFor(777);
    Packet packet = roundTrip(CLIENTBOUND, Server.WINDOW_ITEMS, 777, out -> {
      out.writeByte(0).writeByte(6).writeByte(1);
      codec.encode(out, bow);
      codec.encode(out, new ItemStack(bow.type(), 1, 777));
    });
    PacketEventBus.dispatch(new PacketSendEvent(user, packet));
    var update = assertInstanceOf(InventoryUpdateEvent.class, received.getFirst());
    assertEquals(0.01F, update.slots().getFirst().item().durabilityFraction());
    assertEquals(1.0F, update.carriedItem().durabilityFraction());

    user.meta().inventory().playerInventory().update(777, 0, false, Map.of(36, bow), false, null).run();
    MutableUseItemPacket use = WirePackets.createPlayPacket(USE_ITEM, 777);
    use.setHand(PlayerHand.MAIN_HAND);
    receive(user, USE_ITEM, use, false);
    assertEquals(0.01F, assertInstanceOf(ItemActionEvent.class, received.getLast()).item().durabilityFraction());
  }

  @Test
  void recordsPredictionsForEachClickFormatAndInfersTheOpenOnce() {
    var stone = MinecraftKey.withDefaultNamespace("stone");
    for (int protocol : new int[]{47, 755, 769, 770, 777}) {
      User user = recordingUser(protocol);
      Packet click = roundTrip(SERVERBOUND, WINDOW_CLICK, protocol, out -> {
        out.writeByte(3);
        if (protocol >= 756) out.writeByte(11);
        out.writeShort(12).writeByte(protocol == 47 ? 2 : 40);
        if (protocol < 755) out.writeShort(11);
        out.writeByte(2); // swap
        if (protocol < 755) {
          out.writeShort(-1);
        } else {
          out.writeByte(2).writeShort(19);
          if (protocol >= 770) {
            HashedItemStack.codecFor(protocol).encode(out, new HashedItemStack(stone, 5, Map.of(), Set.of()));
          } else {
            ItemStack.codecFor(protocol).encode(out, new ItemStack(stone, 5, protocol));
          }
          out.writeShort(4).writeByte(0);
          if (protocol >= 770) {
            HashedItemStack.codecFor(protocol).encode(out, new HashedItemStack(
              MinecraftKey.withDefaultNamespace("bow"), 1, Map.of(MinecraftKey.withDefaultNamespace("damage"), 123), Set.of()
            ));
          } else {
            out.writeByte(0);
          }
        }
      });
      receive(user, WINDOW_CLICK, click, true);
      receive(user, WINDOW_CLICK, click, false);
      receive(user, WINDOW_CLICK, click, false);
      assertEquals(3, received.size());
      assertTrue(assertInstanceOf(InventoryOpenEvent.class, received.get(0)).inferred());
      var action = assertInstanceOf(InventoryActionEvent.class, received.get(1));
      assertEquals(protocol == 47 ? InventoryActionEvent.Action.SWAP_HOTBAR : InventoryActionEvent.Action.SWAP_OFFHAND,
        action.action());
      assertEquals(3, action.containerId());
      assertEquals(protocol == 755 ? null : Integer.valueOf(11), action.revision());
      assertEquals(protocol >= 755, action.carriedKnown());
      if (protocol >= 770) {
        assertEquals("BOW", action.carriedItem().type());
        assertEquals(1, action.carriedItem().amount());
        assertNull(action.carriedItem().durabilityFraction());
      } else {
        assertNull(action.carriedItem());
      }
      if (protocol >= 755) {
        assertEquals(4, action.predictedSlots().get(0).slot());
        assertNull(action.predictedSlots().get(0).item());
        assertEquals("STONE", action.predictedSlots().get(1).item().type());
        assertEquals(5, action.predictedSlots().get(1).item().amount());
        assertNull(action.predictedSlots().get(1).item().durabilityFraction());
      } else {
        assertTrue(action.predictedSlots().isEmpty());
      }
      received.clear();
    }
  }

  @Test
  void recordsScreenChangesAndRoutesSlotAndCursorUpdates() {
    User user = recordingUser(768);
    Packet screen = WirePackets.createPlayPacket(Server.OPEN_WINDOW, 768);
    PacketEventBus.dispatch(new PacketSendEvent(user, screen));
    Packet horse = roundTrip(CLIENTBOUND, Server.OPEN_WINDOW_HORSE, 768,
      out -> out.writeByte(3).writeByte(5).writeInt(42));
    PacketEventBus.dispatch(new PacketSendEvent(user, horse));
    assertEquals("minecraft:generic_9x1", assertInstanceOf(InventoryOpenEvent.class, received.get(0)).menuType());
    assertEquals(InventoryCloseEvent.Source.INFERRED, assertInstanceOf(InventoryCloseEvent.class, received.get(1)).source());
    assertEquals("minecraft:horse", assertInstanceOf(InventoryOpenEvent.class, received.get(2)).menuType());
    for (Server type : List.of(Server.SET_SLOT, Server.SET_CURSOR_ITEM, Server.SET_PLAYER_INVENTORY, Server.WINDOW_ITEMS)) {
      Packet packet = roundTrip(CLIENTBOUND, type, 768, out -> {
        if (type == Server.SET_SLOT) {
          VARINT.encode(out, -1);
          out.writeByte(6).writeShort(-1);
        } else if (type == Server.SET_PLAYER_INVENTORY) {
          out.writeByte(7);
        } else if (type == Server.WINDOW_ITEMS) {
          out.writeByte(3).writeByte(6).writeByte(1).writeByte(0);
        }
        out.writeByte(0);
      });
      PacketEventBus.dispatch(new PacketSendEvent(user, packet));
      var update = assertInstanceOf(InventoryUpdateEvent.class, received.getLast());
      assertEquals(type == Server.SET_PLAYER_INVENTORY ? 0 : 3, update.containerId());
      assertEquals(type != Server.SET_PLAYER_INVENTORY, update.carriedKnown());
      assertNull(update.carriedItem());
      assertEquals(type == Server.WINDOW_ITEMS, update.full());
      if (type == Server.SET_PLAYER_INVENTORY || type == Server.WINDOW_ITEMS) {
        assertEquals(type == Server.WINDOW_ITEMS ? 0 : 7, update.slots().getFirst().slot());
      } else {
        assertTrue(update.slots().isEmpty());
      }
    }
  }

  @Test
  void creativeSlotDistinguishesSetClearAndDrop() {
    User user = recordingUser(770);
    MutableCreativeSlotPacket packet = WirePackets.createPlayPacket(SET_CREATIVE_SLOT, 770);
    packet.setSlot(8);
    packet.setItem(new ItemStack(MinecraftKey.withDefaultNamespace("stone"), 3, 770));
    receive(user, SET_CREATIVE_SLOT, packet, false);
    packet.clearItem();
    receive(user, SET_CREATIVE_SLOT, packet, false);
    packet.setSlot(-1);
    receive(user, SET_CREATIVE_SLOT, packet, false);
    var set = assertInstanceOf(InventoryActionEvent.class, received.get(0));
    assertEquals(InventoryActionEvent.Action.CREATIVE_SET_SLOT, set.action());
    assertEquals(3, set.predictedSlots().getFirst().item().amount());
    assertEquals(ItemCategory.BLOCK, set.predictedSlots().getFirst().item().category());
    var clear = assertInstanceOf(InventoryActionEvent.class, received.get(1)).predictedSlots().getFirst();
    assertEquals(8, clear.slot());
    assertNull(clear.item());
    assertEquals(InventoryActionEvent.Action.CREATIVE_DROP,
      assertInstanceOf(InventoryActionEvent.class, received.get(2)).action());
  }

  @Test
  void recordsMenuActionsAndClearsTheWindowOnDeliveredServerClose() {
    User user = recordingUser(768);
    MutableMenuButtonPacket menu = WirePackets.createPlayPacket(ENCHANT_ITEM, 768);
    menu.setContainerId(7);
    menu.setButton(2);
    receive(user, ENCHANT_ITEM, menu, false);
    MutablePlaceRecipePacket recipe = WirePackets.createPlayPacket(AUTO_RECIPE, 768);
    recipe.setContainerId(7);
    recipe.setPlaceAll(true);
    receive(user, AUTO_RECIPE, recipe, false);
    MutablePickItemPacket pick = WirePackets.createPlayPacket(PICK_ITEM, 768);
    pick.setSlot(12);
    receive(user, PICK_ITEM, pick, false);
    var button = assertInstanceOf(InventoryActionEvent.class, received.get(0));
    assertEquals(InventoryActionEvent.Action.MENU_BUTTON, button.action());
    assertEquals(7, button.containerId());
    assertEquals(2, button.button());
    var place = assertInstanceOf(InventoryActionEvent.class, received.get(1));
    assertEquals(InventoryActionEvent.Action.PLACE_RECIPE, place.action());
    assertEquals(7, place.containerId());
    assertEquals(1, place.button());
    var slot = assertInstanceOf(InventoryActionEvent.class, received.get(2));
    assertEquals(InventoryActionEvent.Action.PICK_ITEM, slot.action());
    assertEquals(12, slot.slot());

    var connection = user.meta().connection();
    connection.assumeWindowOpen = true;
    connection.assumedWindowId = 7;
    MutableWindowCloseOutPacket close = WirePackets.createPlayPacket(Server.CLOSE_WINDOW, 768);
    close.setContainerId(7);
    PacketEventBus.dispatch(new PacketSendEvent(user, close, true));
    assertEquals(3, received.size());
    assertEquals(7, connection.assumedWindowId);
    assertTrue(connection.assumeWindowOpen);
    PacketEventBus.dispatch(new PacketSendEvent(user, close));
    var closed = assertInstanceOf(InventoryCloseEvent.class, received.get(3));
    assertEquals(InventoryCloseEvent.Source.SERVER, closed.source());
    assertEquals(7, closed.containerId());
    assertFalse(connection.assumeWindowOpen);
    assertEquals(0, connection.assumedWindowId);
  }

  @Test
  void unsupportedAttackStrengthIsUnknownInsteadOfNegative() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    assertNull(attackStrength(0.5F));
  }

  @Test
  void availableAttackStrengthIsClampedAndRejectsNonfiniteValues() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
    boolean available;
    try { Player.class.getMethod("getAttackCooldown"); available = true; }
    catch (NoSuchMethodException exception) { available = false; }
    if (!available) {
      assertNull(attackStrength(0.5F));
      return;
    }
    assertEquals(0.5F, attackStrength(0.5F));
    assertEquals(0.0F, attackStrength(-0.5F));
    assertEquals(1.0F, attackStrength(1.5F));
    assertNull(attackStrength(Float.NaN));
    assertNull(attackStrength(Float.POSITIVE_INFINITY));
  }

  private static Float attackStrength(float strength) throws Exception {
    Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> {
        if (method.getName().equals("getAttackCooldown")) return strength;
        throw new AssertionError("Unexpected player call: " + method.getName());
      });
    Method method = PacketEventDispatch.class.getDeclaredMethod("attackStrength", Player.class);
    method.setAccessible(true);
    return (Float) method.invoke(null, player);
  }
}

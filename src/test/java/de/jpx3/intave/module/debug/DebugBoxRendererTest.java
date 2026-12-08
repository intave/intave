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

package de.jpx3.intave.module.debug;

import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.fluid.FluidResolver;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.command.TypeTranslators;
import de.jpx3.intave.command.stages.BaseStage;
import de.jpx3.intave.entity.size.HitboxSize;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.item.ItemComponentPatch;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.EntityTracker;
import de.jpx3.intave.packet.contract.immutable.EntityDestroyPacket;
import de.jpx3.intave.packet.contract.immutable.EntityMetadataPacket;
import de.jpx3.intave.packet.contract.immutable.EntityPositionPacket;
import de.jpx3.intave.packet.contract.immutable.EntitySpawnPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityMetadataPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerActionPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInputPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityMetadataEntries;
import de.jpx3.intave.share.*;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.world.raytrace.Raytracing;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.chat.ComponentSerializer;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.stream.Collectors;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_METADATA;
import static de.jpx3.intave.packet.contract.PacketType.Server.RESPAWN;
import static de.jpx3.intave.user.MessageChannel.DEBUG_HITBOXES;
import static de.jpx3.intave.user.MessageChannel.DEBUG_WATER;
import static org.junit.jupiter.api.Assertions.*;

class DebugBoxRendererTest {
  @Test
  void hitRayCommandDrawsTheLatestInteractionRayAndRetiresIt() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var player = FakePlayerFactory.createPlayer((name, args) -> null);
      var user = debugUser(viewer, player, MockFullBlockStaticPlane.createWithHorizontalPlaneAt(63));
      var previous = new Location(null, 2, 64, 0.5, 0, 90);
      var current = new Location(null, 3, 64, 0.5, 0, 90);
      var command = BaseStage.singletonInstance();
      Runnable trace = () -> assertEquals(new BlockPosition(2, 63, 0),
        Raytracing.blockRayTrace(player, current, previous, 4.5, 1.5, 0.5f).getBlockPos());
      Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777));
      UserRepository.manuallyRegisterUser(player, user);
      try {
        trace.run();
        tick.run();
        assertNull(viewer.wire.readOutbound());
        command.debug(user, BaseStage.DebugType.HITRAY);
        Raytracing.blockRayTrace(player, previous, previous, 3.0, 1.5, 1.0f);
        trace.run();
        tick.run();
        var ray = assertInstanceOf(EntitySpawnPacket.class, read(viewer.wire));
        assertEquals("block_display", ray.entityType().path());
        assertEquals(Position.of(2.5, 65.5, 0.5), ray.position());
        assertDownwardRay(viewer.wire, ray.entityId(), 4.5);
        assertNull(viewer.wire.readOutbound());

        trace.run();
        tick.run();
        assertNull(viewer.wire.readOutbound());
        Raytracing.blockRayTrace(player, current, current, 3.0, 1.5, 1.0f);
        tick.run();
        var move = assertInstanceOf(EntityPositionPacket.class, read(viewer.wire));
        assertEquals(ray.entityId(), move.entityId());
        assertEquals(Position.of(3, 65.5, 0.5), move.position());
        assertDownwardRay(viewer.wire, ray.entityId(), 3);
        for (int i = 0; i < 20; i++) tick.run();
        assertRemoved(viewer.wire, Set.of(ray.entityId()));

        trace.run();
        tick.run();
        var next = assertInstanceOf(EntitySpawnPacket.class, read(viewer.wire));
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));
        command.debug(user, BaseStage.DebugType.HITRAY);
        assertRemoved(viewer.wire, Set.of(next.entityId()));
      } finally {
        UserRepository.unregisterUser(player);
        renderer.disable();
      }
    }
  }

  private static void assertDownwardRay(EmbeddedChannel wire, int entityId, double reach) {
    ByteBuf packet = wire.readOutbound();
    assertNotNull(packet);
    try {
      VARINT.decode(packet);
      assertEquals(entityId, VARINT.decode(packet));
      float width = 1f / 64;
      var fields = new HashSet<Integer>();
      int index;
      while ((index = packet.readUnsignedByte()) != 255) {
        fields.add(index);
        VARINT.decode(packet);
        switch (index) {
          case 11 -> assertArrayEquals(new double[]{-width / 2, -reach, -width / 2},
            new double[]{packet.readFloat(), packet.readFloat(), packet.readFloat()}, 1e-5);
          case 12 -> assertArrayEquals(new double[]{width, reach, width},
            new double[]{packet.readFloat(), packet.readFloat(), packet.readFloat()}, 1e-5);
          case 13 -> assertArrayEquals(new double[]{0, 0, 0, 1},
            new double[]{packet.readFloat(), packet.readFloat(), packet.readFloat(), packet.readFloat()}, 1e-5);
          case 16, 23 -> VARINT.decode(packet); // Brightness and block state
          default -> fail("Unexpected ray metadata " + index);
        }
      }
      assertEquals(Set.of(11, 12, 13, 16, 23), fields);
    } finally {
      packet.release();
    }
  }

  @Test
  void hitRayKeepsTheTenParticleSamplesBeforeDisplayEntities() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer(761)) {
      var samples = new ArrayList<Location>();
      var world = FakeWorldFactory.createWorld((name, args) -> null);
      var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
        case "getWorld" -> world;
        case "spawnParticle" -> samples.add((Location) args[1]);
        case "playEffect" -> samples.add((Location) args[0]);
        default -> null;
      });
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var user = debugUser(viewer, player, null);
      try {
        BaseStage.singletonInstance().debug(user, BaseStage.DebugType.HITRAY);
        renderer.showHitRay(user, new RawVector3d(1, 2, 3), new RawVector3d(1, 2, 8));
        assertEquals(10, samples.size());
        for (int i = 0; i < 10; i++) assertEquals(new Location(world, 1, 2, 3 + i * 0.5), samples.get(i));
        assertNull(viewer.wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  @Test
  void entityCommandFollowsTheNearestVisibleTrackedHitbox() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      modules.linker.linkSubscriptionsIn(renderer);
      renderer.enable();
      var unloaded = new HashSet<Integer>();
      var world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
        case "getMinHeight" -> -64;
        case "getMaxHeight" -> 320;
        case "isChunkLoaded" -> !unloaded.contains(args[1]);
        default -> null;
      });
      var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
        case "getWorld" -> world;
        case "getEntityId" -> 99;
        default -> null;
      });
      var walls = new HashSet<BlockPosition>();
      var cache = (BlockCache) Proxy.newProxyInstance(BlockCache.class.getClassLoader(), new Class<?>[]{BlockCache.class},
        (proxy, method, args) -> {
          assertEquals("outlineShapeAt", method.getName());
          int x = (int) args[0], y = (int) args[1], z = (int) args[2];
          assertFalse(unloaded.contains(z >> 4));
          return walls.contains(new BlockPosition(x, y, z)) ? BlockShapes.cubeAt(x, y, z) : BlockShapes.emptyShape();
        });
      var user = debugUser(viewer, player, cache);
      viewer.meta.protocol().setProtocolVersion(777);
      viewer.meta.movement().setPosition(0.5, 64, 14.5);
      viewer.meta.movement().setRotation(0, 0);
      trackedEntity(viewer, 99, 14.5); // The viewer's own hitbox encloses the eye.
      var far = trackedEntity(viewer, 1, 17);
      setDebugFlags(user, far, (byte) 32);
      trackedEntity(viewer, 2, 15.5);
      Runnable tick = () -> PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777)));
      Runnable sample = () -> { tick.run(); tick.run(); };
      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "entity", "");
      var command = BaseStage.singletonInstance();
      try {
        command.debug(user, type);
        sample.run();
        Set<Integer> ids = readDisplayIds(viewer.wire);
        var label = assertInstanceOf(EntitySpawnPacket.class, read(viewer.wire));
        assertEquals("text_display", label.entityType().path());
        assertEquals(15.5, label.position().getZ());
        ids.add(label.entityId());
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));
        sample.run();
        assertNull(viewer.wire.readOutbound());

        viewer.meta.connection().markForDeletion(2, new Entity.Destroyed());
        sample.run();
        var moved = new HashSet<Integer>();
        for (int i = 0; i < ids.size(); i++) moved.add(assertInstanceOf(EntityPositionPacket.class, read(viewer.wire)).entityId());
        assertEquals(ids, moved);
        ByteBuf update = viewer.wire.readOutbound();
        try {
          VARINT.decode(update);
          assertEquals(label.entityId(), VARINT.decode(update));
          assertEquals(23, update.readUnsignedByte());
          assertEquals(5, VARINT.decode(update));
          var component = ComponentSerializer.parse(ChatComponent.NBT_CODEC.decode(update).json())[0];
          var title = component.getExtra().get(0);
          assertEquals("Zombie", title.toPlainText());
          assertEquals(ChatColor.AQUA, title.getColor());
          assertTrue(title.isBold());
          String text = component.toPlainText();
          for (String value : List.of("Zombie #1", "2.20 blocks", "Position 0.50, 64.00, 17.00", "Hitbox 0.60 × 1.95 × 0.60", "Metadata (1)\n#0 flags (byte) = 32 [invisible]")) {
            assertTrue(text.contains(value), text);
          }
        } finally {
          update.release();
        }

        walls.add(new BlockPosition(0, 65, 15));
        sample.run();
        assertRemoved(viewer.wire, ids);
        walls.clear();
        unloaded.add(1);
        sample.run();
        assertNull(viewer.wire.readOutbound());
        unloaded.clear();
        far.setPosition(0.5, 64, 18);
        sample.run();
        assertNull(viewer.wire.readOutbound());
        far.setPosition(0.5, 64, 14.5);
        sample.run();
        ids = readDisplayIds(viewer.wire);
        ids.add(assertInstanceOf(EntitySpawnPacket.class, read(viewer.wire)).entityId());
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));
        command.debug(user, type);
        assertRemoved(viewer.wire, ids);
      } finally {
        renderer.disable();
      }
    }
  }

  private static Entity trackedEntity(Viewer viewer, int id, double z) {
    var type = new EntityTypeData("Zombie", HitboxSize.of(0.6f, 1.95f), 154, true, 11);
    var entity = new Entity(id, type, false);
    entity.setPosition(0.5, 64, z);
    viewer.meta.connection().enterEntity(entity);
    return entity;
  }

  private static void setDebugFlags(User user, Entity entity, byte flags) {
    MutableEntityMetadataPacket packet = WirePackets.createPlayPacket(ENTITY_METADATA, user.protocolVersion());
    packet.setEntityId(entity.entityId());
    packet.setEntityFlags(flags);
    new EntityTracker().collectEntityMetadata(user, (EntityMetadataEntries) packet);
  }

  @Test
  void olderClientShowsEntityCornersAndReportsEachAcquisitionOnce() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
        case "getMinHeight" -> 0;
        case "getMaxHeight" -> 256;
        case "isChunkLoaded" -> true;
        default -> null;
      });
      var corners = new HashSet<Object>();
      var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
        case "getWorld" -> world;
        case "getEntityId" -> 99;
        case "spawnParticle" -> corners.add(args[1]);
        case "playEffect" -> corners.add(args[0]);
        default -> null;
      });
      var cache = (BlockCache) Proxy.newProxyInstance(BlockCache.class.getClassLoader(), new Class<?>[]{BlockCache.class},
        (proxy, method, args) -> BlockShapes.emptyShape());
      var messages = new ArrayList<String>();
      var user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
        (proxy, method, args) -> switch (method.getName()) {
          case "player" -> player;
          case "blockCache" -> cache;
          case "protocolVersion" -> 761;
          case "sendMessage" -> messages.add((String) args[0]);
          default -> method.invoke(viewer.user, args);
        });
      viewer.meta.protocol().setProtocolVersion(761);
      viewer.meta.movement().setPosition(0.5, 64, 0.5);
      viewer.meta.movement().setRotation(0, 0);
      var target = trackedEntity(viewer, 7, 2);
      var overlay = new EntityInspectionOverlay();
      Runnable sample = () -> {
        for (int i = 0; i < 4; i++) overlay.update(user, count -> fail("Legacy client allocated a display"), ids -> fail());
      };
      sample.run();
      assertEquals(8, corners.size());
      target.setPosition(0.5, 64, 2.5);
      sample.run();
      assertEquals(16, corners.size());
      assertEquals(1, messages.size());
      assertTrue(messages.get(0).contains("Zombie #7"));
      setDebugFlags(user, target, (byte) 1);
      sample.run();
      assertEquals(2, messages.size());
      assertTrue(messages.get(1).contains("#0 flags (byte) = 1 [on fire]"));
      setDebugFlags(user, target, (byte) 1);
      sample.run();
      assertEquals(2, messages.size());
      viewer.meta.movement().setRotation(180, 0);
      sample.run();
      viewer.meta.movement().setRotation(0, 0);
      sample.run();
      assertEquals(3, messages.size());
      assertNull(viewer.wire.readOutbound());
    }
  }

  @Test
  void inventorySlotsUsePersonalMenuIndicesAtTheClientGuiCoordinates() {
    var positions = InventoryLayout.CELLS.stream().collect(Collectors.toMap(cell -> cell.slot, cell -> List.of(cell.x, cell.y)));
    assertEquals(47, positions.size());
    for (int slot = -1; slot <= 45; slot++) assertTrue(positions.containsKey(slot), "Missing slot " + slot);
    assertEquals(List.of(154, 28), positions.get(0)); // Crafting result
    assertEquals(List.of(98, 18), positions.get(1));
    assertEquals(List.of(116, 36), positions.get(4));
    assertEquals(List.of(8, 8), positions.get(5)); // Helmet
    assertEquals(List.of(8, 62), positions.get(8)); // Boots
    assertEquals(List.of(77, 62), positions.get(45)); // Offhand
    assertEquals(List.of(8, 84), positions.get(9));
    assertEquals(List.of(152, 120), positions.get(35));
    assertEquals(List.of(8, 142), positions.get(36));
    assertEquals(List.of(152, 142), positions.get(44));
    assertEquals(List.of(154, 62), positions.get(-1)); // Carried stack
  }

  @Test
  void inventoryCommandTogglesAcknowledgedSlotPreviewOnEachSneakPress() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      modules.linker.linkSubscriptionsIn(renderer);
      modules.linker.linkSubscriptionsIn(new MovementDispatcher());
      renderer.enable();
      var player = FakePlayerFactory.createPlayer();
      var user = debugUser(viewer, player, null);
      viewer.meta.protocol().setProtocolVersion(777);
      var inventory = viewer.meta.inventory().playerInventory();
      var stack = new ItemStack(MinecraftKey.withDefaultNamespace("diamond"), 1, 777);
      var ack = inventory.update(777, 0, false, Map.of(36, stack), true, null);
      var command = BaseStage.singletonInstance();
      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "inventory", "");
      Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777));
      try {
        sneakInput(user, true);
        command.debug(user, type);
        sneakInput(user, true);
        tick.run();
        assertNull(viewer.wire.readOutbound());
        sneakInput(user, false);
        sneakInput(user, true);
        tick.run();
        var live = readInventoryDisplays(viewer.wire);
        assertTrue(Collections.frequency(live.values(), "text_display") >= 48); // Panel, menu slots and cursor
        assertFalse(live.containsValue("item_display")); // Only tracked stacks spawn item displays.

        sneakInput(user, true);
        sneakInput(user, false);
        assertNull(viewer.wire.readOutbound());
        ack.run();
        tick.run();
        tick.run();
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)); // known empty cursor
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)); // known hotbar slot
        var single = readInventoryDisplays(viewer.wire);
        assertEquals(List.of("item_display"), new ArrayList<>(single.values()));
        live.putAll(single);
        tick.run();
        tick.run();
        assertNull(viewer.wire.readOutbound());
        inventory.selectHotbarSlot(1);
        tick.run();
        tick.run();
        assertTrue(live.containsKey(assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId()));
        assertNull(viewer.wire.readOutbound());

        stack.setAmount(2);
        inventory.update(777, 0, false, Map.of(36, stack), false, null).run();
        tick.run();
        tick.run();
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));
        var count = readInventoryDisplays(viewer.wire);
        assertEquals(List.of("text_display"), new ArrayList<>(count.values()));

        var bow = new ItemStack(MinecraftKey.withDefaultNamespace("bow"), 1, 777);
        var damage = MinecraftKey.withDefaultNamespace("damage");
        bow.setComponents(ItemComponentPatch.EMPTY.with(damage, ItemComponentValue.of(192)));
        inventory.update(777, 0, false, Map.of(36, bow), false, null).run();
        tick.run();
        tick.run();
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)); // bow replaces the diamond stack
        var track = assertInstanceOf(EntitySpawnPacket.class, read(viewer.wire));
        float trackWidth = readDurabilityWidth(viewer.wire, track.entityId(), 0xff000000);
        var fill = assertInstanceOf(EntitySpawnPacket.class, read(viewer.wire));
        float halfWidth = readDurabilityWidth(viewer.wire, fill.entityId(), 0xffebff00);
        assertEquals(7f / 13, halfWidth / trackWidth, 0.0001);
        assertRemoved(viewer.wire, count.keySet());

        bow.setComponents(ItemComponentPatch.EMPTY.with(damage, ItemComponentValue.of(320)));
        inventory.update(777, 0, false, Map.of(36, bow), false, null).run();
        tick.run();
        tick.run();
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));
        assertEquals(2f / 13, readDurabilityWidth(viewer.wire, fill.entityId(), 0xffff4e00) / trackWidth, 0.0001);
        assertNull(viewer.wire.readOutbound());
        bow.setComponents(ItemComponentPatch.EMPTY);
        inventory.update(777, 0, false, Map.of(36, bow), false, null).run();
        tick.run();
        tick.run();
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));
        assertRemoved(viewer.wire, Set.of(track.entityId(), fill.entityId()));

        inventory.update(777, 0, false, Collections.singletonMap(36, null), false, null).run();
        tick.run();
        tick.run();
        assertRemoved(viewer.wire, single.keySet());
        live.keySet().removeAll(single.keySet());
        sneakInput(user, true);
        assertRemoved(viewer.wire, live.keySet());
        sneakInput(user, true);
        sneakInput(user, false);
        tick.run();
        assertNull(viewer.wire.readOutbound());
        sneakInput(user, true);
        tick.run();
        live = readInventoryDisplays(viewer.wire);
        assertFalse(live.isEmpty());
        command.debug(user, type);
        assertRemoved(viewer.wire, live.keySet());
        tick.run();
        assertNull(viewer.wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  private static void sneakInput(User user, boolean pressed) {
    MutablePlayerInputPacket packet = WirePackets.createPlayPacket(PLAYER_INPUT, user.protocolVersion());
    packet.setInput(new Input(false, false, false, false, false, pressed, false));
    PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
  }

  @Test
  void legacySneakCommandsToggleInventoryBetweenMovementPackets() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer(762)) {
      viewer.meta.protocol().setProtocolVersion(762);
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      modules.linker.linkSubscriptionsIn(new MovementDispatcher());
      renderer.enable();
      var user = debugUser(viewer, FakePlayerFactory.createPlayer(), null);
      try {
        BaseStage.singletonInstance().debug(user, BaseStage.DebugType.INVENTORY);
        MutablePlayerActionPacket action = WirePackets.createPlayPacket(ENTITY_ACTION_IN, 762);
        Runnable send = () -> PacketEventBus.dispatch(new PacketReceiveEvent(user, action));
        action.setPlayerAction(PlayerAction.PRESS_SHIFT_KEY);
        send.run();
        int spawned = viewer.wire.outboundMessages().size() / 2; // Spawn and metadata for each display
        assertTrue(spawned >= InventoryLayout.CELLS.size());
        viewer.wire.releaseOutbound();
        send.run();
        action.setPlayerAction(PlayerAction.RELEASE_SHIFT_KEY);
        send.run();
        assertNull(viewer.wire.readOutbound());
        action.setPlayerAction(PlayerAction.PRESS_SHIFT_KEY);
        send.run();
        ByteBuf packet = viewer.wire.readOutbound();
        try {
          var destroy = assertInstanceOf(EntityDestroyPacket.class, WirePackets.decodePacket(CLIENTBOUND, PLAY, 762, packet));
          assertEquals(spawned, destroy.entityCount());
        } finally {
          packet.release();
        }
        assertNull(viewer.wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  private static float readDurabilityWidth(EmbeddedChannel wire, int id, int color) {
    ByteBuf packet = wire.readOutbound();
    try {
      VARINT.decode(packet);
      assertEquals(id, VARINT.decode(packet));
      float width = 0, depth = 0;
      int index;
      while ((index = packet.readUnsignedByte()) != 255) {
        VARINT.decode(packet);
        switch (index) {
          case 11 -> depth = -(float) RawVector3d.FLOAT_STREAM_CODEC.decode(packet).z();
          case 12 -> width = (float) RawVector3d.FLOAT_STREAM_CODEC.decode(packet).x();
          case 15 -> packet.readByte();
          case 16 -> VARINT.decode(packet);
          case 23 -> assertEquals("\" \"", ChatComponent.NBT_CODEC.decode(packet).json());
          case 25 -> assertEquals(color, VARINT.decode(packet));
          default -> fail("Unexpected bar metadata " + index);
        }
      }
      assertTrue(width > 0 && depth > 0);
      return width / depth; // Compare screen widths across the two billboard layers.
    } finally {
      packet.release();
    }
  }

  private static Map<Integer, String> readInventoryDisplays(EmbeddedChannel wire) {
    Map<Integer, String> displays = new HashMap<>();
    while (!wire.outboundMessages().isEmpty()) {
      var spawn = assertInstanceOf(EntitySpawnPacket.class, read(wire));
      assertNull(displays.put(spawn.entityId(), spawn.entityType().path()));
      assertEquals(spawn.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(wire)).entityId());
    }
    return displays;
  }

  @Test
  void olderClientShowsCornersAndReportsTheCachedStateOnce() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
        case "getMinHeight" -> 0;
        case "getMaxHeight" -> 256;
        case "isChunkLoaded" -> (int) args[1] == 0;
        default -> null;
      });
      var corners = new HashSet<Object>();
      var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
        case "getWorld" -> world;
        case "spawnParticle" -> corners.add(args[1]);
        case "playEffect" -> corners.add(args[0]);
        default -> null;
      });
      var box = BlockShapes.cubeAt(1, 65, 15);
      var ice = new BlockCacheEntry(box, box, Material.ICE, 0);
      var cells = new HashMap<BlockPosition, BlockCacheEntry>();
      cells.put(new BlockPosition(1, 65, 15), ice);
      var cache = (BlockCache) Proxy.newProxyInstance(BlockCache.class.getClassLoader(), new Class<?>[]{BlockCache.class},
        (proxy, method, args) -> {
          int z = (int) args[2];
          assertTrue(z < 16, "Inspector crossed into an unloaded chunk");
          var entry = cells.getOrDefault(new BlockPosition((int) args[0], (int) args[1], z), BlockCacheEntry.empty());
          return switch (method.getName()) {
            case "stateAt" -> entry;
            case "outlineShapeAt" -> entry.outlineShape();
            case "isClientSpeculatingAt", "currentlyInOverride" -> true;
            default -> throw new AssertionError(method);
          };
        });
      var messages = new ArrayList<String>();
      var user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
        (proxy, method, args) -> switch (method.getName()) {
          case "player" -> player;
          case "blockCache" -> cache;
          case "protocolVersion" -> 761;
          case "sendMessage" -> messages.add((String) args[0]);
          default -> method.invoke(viewer.user, args);
        });
      viewer.meta.protocol().setProtocolVersion(761);
      viewer.meta.movement().setPosition(1.5, 64, 13.5);
      viewer.meta.movement().setRotation(0, 0);
      var overlay = new BlockInspectionOverlay();
      Runnable sample = () -> overlay.update(user, count -> fail("Legacy client allocated a display"), ids -> assertEquals(0, ids.length));
      for (int i = 0; i < 5; i++) sample.run();
      assertEquals(8, corners.size());
      assertEquals(1, messages.size());
      String info = messages.get(0);
      assertFalse(info.contains("·"), info);
      for (String value : List.of("Ice", "variant 0", "1, 65, 15", "north face", "Collision + selection   1 box",
        "Dry", "Slip 0.98", "client prediction + override")) assertTrue(info.contains(value), info);
      cells.clear();
      for (int i = 0; i < 4; i++) sample.run();
      assertEquals(1, messages.size());
      assertNull(viewer.wire.readOutbound());
    }
  }

  @Test
  void blockLegendUsesTheViewersSpriteAtlasAndIdentifiesSharedBoxes() {
    var hit = new MovingObjectPosition(new RawVector3d(0.5, 1, 0.5), Direction.UP, BlockPosition.ORIGIN);
    FluidResolver resolver = Fluids::fluidStateOf;
    var water = resolver.select(true, false, false, true, false, 8f / 9, 0);
    for (int protocol : List.of(762, 772, 773, 774)) {
      var text = new BlockInspectionText(protocol, BlockCacheEntry.stone(), hit, Position.of(0.5, 2, 0.5));
      text.shapes(2, 3, 1);
      text.fluid(water, true);
      text.details(BlockCacheEntry.stone(), hit);
      String json = text.component().json();
      assertFalse(json.contains("·"), json);
      assertTrue(json.contains("Selection   3 boxes (2 shared)"));
      assertTrue(json.contains("Water source"));
      assertEquals(protocol >= 773, json.contains("block/cyan_concrete"));
      assertEquals(protocol >= 773, json.contains("item/water_bucket"));
      assertEquals(protocol >= 774, json.contains("minecraft:items"));
    }
  }

  @Test
  void blockCommandPicksTheVisibleShapeAndRefreshesAndClearsOnIdleTicks() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      modules.linker.linkSubscriptionsIn(renderer);
      renderer.enable();
      var world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
        case "getMinHeight" -> -64;
        case "getMaxHeight" -> 320;
        case "isChunkLoaded" -> true;
        default -> null;
      });
      var player = FakePlayerFactory.createPlayer((name, args) -> name.equals("getWorld") ? world : null);
      var slab = new BoundingBox(0, 65, 1, 1, 65.5, 2);
      var cube = BlockShapes.cubeAt(0, 65, 2);
      var cells = new HashMap<BlockPosition, BlockCacheEntry>();
      cells.put(new BlockPosition(0, 65, 1), new BlockCacheEntry(slab, slab, Material.STONE, 0));
      var pos = new BlockPosition(0, 65, 2);
      cells.put(pos, new BlockCacheEntry(cube, cube, Material.STONE, 0));
      var cache = (BlockCache) Proxy.newProxyInstance(BlockCache.class.getClassLoader(), new Class<?>[]{BlockCache.class},
        (proxy, method, args) -> {
          var entry = cells.getOrDefault(new BlockPosition((int) args[0], (int) args[1], (int) args[2]), BlockCacheEntry.empty());
          return switch (method.getName()) {
            case "stateAt" -> entry;
            case "outlineShapeAt" -> entry.outlineShape();
            case "isClientSpeculatingAt", "currentlyInOverride" -> false;
            default -> throw new AssertionError(method);
          };
        });
      var user = debugUser(viewer, player, cache);
      viewer.meta.protocol().setProtocolVersion(777);
      viewer.meta.movement().setPosition(0.5, 64, 0.5);
      viewer.meta.movement().setRotation(0, 0);
      Runnable tick = () -> PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777)));
      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "block", "");
      var command = BaseStage.singletonInstance();
      try {
        command.debug(user, type);
        tick.run();
        var frames = readDisplayIds(viewer.wire);
        var label = assertInstanceOf(EntitySpawnPacket.class, read(viewer.wire));
        assertEquals("text_display", label.entityType().path());
        assertEquals(Position.of(0.5, 66.08, 2.5), label.position());
        assertEquals(label.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
        var marker = assertInstanceOf(EntitySpawnPacket.class, read(viewer.wire));
        assertEquals("block_display", marker.entityType().path());
        assertEquals(2 - 1.0 / 16, marker.position().getZ(), 1e-8);
        assertEquals(marker.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
        tick.run();
        tick.run();
        assertNull(viewer.wire.readOutbound());

        // The target stays selectable after losing its collision geometry.
        cells.put(pos, new BlockCacheEntry(cube, BlockShapes.emptyShape(), Material.VINE, 0));
        tick.run();
        tick.run();
        var selection = readDisplayIds(viewer.wire);
        var removed = assertInstanceOf(EntityDestroyPacket.class, read(viewer.wire));
        assertEquals(frames, Arrays.stream(removed.entityIds()).boxed().collect(Collectors.toSet()));
        String compact = readInspectionTextUpdate(viewer.wire, label.entityId());
        for (String value : List.of("Vine", "No collision", "Selection   1 box", "block/cyan_concrete", "1.50 blocks")) {
          assertTrue(compact.contains(value), compact);
        }
        assertFalse(compact.contains("Local hit"));
        assertFalse(compact.contains("Slip"));

        viewer.meta.movement().setSneaking(true);
        tick.run();
        tick.run();
        String expanded = readInspectionTextUpdate(viewer.wire, label.entityId());
        for (String value : List.of("Local hit   0.50, 0.62, 0.00", "Climbable", "minecraft:items", "item/iron_boots")) {
          assertTrue(expanded.contains(value), expanded);
        }
        viewer.meta.movement().setSneaking(false);
        viewer.meta.movement().setPosition(0.75, 64, 0.5);
        tick.run();
        tick.run();
        assertEquals(compact, readInspectionTextUpdate(viewer.wire, label.entityId()));
        var moved = assertInstanceOf(EntityPositionPacket.class, read(viewer.wire));
        assertEquals(marker.entityId(), moved.entityId());
        assertEquals(0.75 - 1.0 / 32, moved.position().getX(), 1e-6);
        selection.add(label.entityId());
        selection.add(marker.entityId());
        viewer.meta.movement().setRotation(180, 0);
        tick.run();
        tick.run();
        assertRemoved(viewer.wire, selection);

        viewer.meta.movement().setRotation(0, 0);
        tick.run();
        tick.run();
        selection = readDisplayIds(viewer.wire);
        for (String expected : List.of("text_display", "block_display")) {
          var spawn = assertInstanceOf(EntitySpawnPacket.class, read(viewer.wire));
          assertEquals(expected, spawn.entityType().path());
          assertTrue(selection.add(spawn.entityId()));
          assertEquals(spawn.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
        }
        command.debug(user, type);
        assertRemoved(viewer.wire, selection);
      } finally {
        renderer.disable();
      }
    }
  }

  private static String readInspectionTextUpdate(EmbeddedChannel wire, int labelId) {
    ByteBuf update = wire.readOutbound();
    assertNotNull(update);
    try {
      VARINT.decode(update);
      assertEquals(labelId, VARINT.decode(update));
      assertEquals(23, update.readUnsignedByte());
      assertEquals(5, VARINT.decode(update));
      String json = ChatComponent.NBT_CODEC.decode(update).json();
      assertEquals(255, update.readUnsignedByte());
      return json;
    } finally {
      update.release();
    }
  }

  private static User debugUser(Viewer viewer, Player player, BlockCache cache) {
    var enabled = EnumSet.noneOf(MessageChannel.class);
    return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class}, (proxy, method, args) -> switch (method.getName()) {
      case "player" -> player;
      case "blockCache" -> cache;
      case "receives" -> enabled.contains(args[0]);
      case "toggleReceive" -> {
        if (!enabled.remove(args[0])) enabled.add((MessageChannel) args[0]);
        yield null;
      }
      case "removeChannelConstraint", "sendMessage", "unregister" -> null;
      default -> method.invoke(viewer.user, args);
    });
  }

  @Test
  @SuppressWarnings("unchecked")
  void waterCommandShowsTheCachedWaterCellOnAnIdleTickAndClearsItImmediately() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      modules.linker.linkSubscriptionsIn(renderer);
      renderer.enable();
      var world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
        case "getMinHeight" -> -64;
        case "getMaxHeight" -> 320;
        case "isChunkLoaded" -> true;
        default -> null;
      });
      var player = FakePlayerFactory.createPlayer((name, args) -> name.equals("getWorld") ? world : null);
      var source = new BlockCacheEntry(null, null, Material.WATER, 0);
      var cache = (BlockCache) Proxy.newProxyInstance(BlockCache.class.getClassLoader(), new Class<?>[]{BlockCache.class},
        (proxy, method, args) -> Arrays.equals(args, new Object[]{0, 0, 0}) ? source : BlockCacheEntry.empty());
      var user = debugUser(viewer, player, cache);
      viewer.meta.protocol().setProtocolVersion(777);
      var paletteField = Fluids.class.getDeclaredField("liquidData");
      paletteField.setAccessible(true);
      var palette = (Map<Material, Map<Integer, Fluid>>) paletteField.get(null);
      FluidResolver resolver = Fluids::fluidStateOf;
      var priorWater = palette.put(Material.WATER, Map.of(0, resolver.select(true, false, false, true, false, 8f / 9, 0)));
      try {
        var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "water", "");
        var command = BaseStage.singletonInstance();
        command.debug(user, type);
        assertTrue(user.receives(DEBUG_WATER));
        PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777)));
        var dot = assertInstanceOf(EntitySpawnPacket.class, read(viewer.wire));
        assertEquals(Position.of(0.5, 0, 0.5), dot.position());
        assertEquals(dot.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
        assertNull(viewer.wire.readOutbound());
        command.debug(user, type);
        assertFalse(user.receives(DEBUG_WATER));
        assertRemoved(viewer.wire, Set.of(dot.entityId()));
      } finally {
        if (priorWater == null) palette.remove(Material.WATER);
        else palette.put(Material.WATER, priorWater);
        renderer.disable();
      }
    }
  }

  @Test
  void waterMarkerChangesBetweenStillHorizontalAndFallingWithoutLeakingDisplays() throws Exception {
    try (var viewer = new Viewer()) {
      var marker = new WaterFlowMarker(new BlockPosition(20_000_000, 63, -32), -90);
      var retired = new ArrayList<Integer>();
      marker.update(viewer.user, 1, 0.5f, new Motion(), retired::add);
      var dot = assertInstanceOf(EntitySpawnPacket.class, read(viewer.wire));
      assertEquals(Position.of(20_000_000.5, 63, -31.5), dot.position());
      assertEquals(-90, dot.entityId());
      assertEquals(-90, assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
      assertArrayEquals(new int[]{-90}, marker.entityIds().toArray());

      marker.update(viewer.user, 1, 0.5f, new Motion(1, 0, 0), retired::add);
      assertStroke(viewer.wire, -90, new RawVector3d(-0.3, 0.535, 0), new RawVector3d(0.3, 0.535, 0));
      for (int id : new int[]{-89, -88}) {
        assertEquals(id, assertInstanceOf(EntitySpawnPacket.class, read(viewer.wire)).entityId());
        assertEquals(id, assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
      }
      marker.update(viewer.user, 1, 0.5f, new Motion(1, 0, 0), retired::add);
      assertNull(viewer.wire.readOutbound());

      marker.update(viewer.user, 1, 0.75f, new Motion(0, -1, 0), retired::add);
      var tip = new RawVector3d(0, 0.185, 0);
      assertStroke(viewer.wire, -90, tip, new RawVector3d(0, 0.785, 0));
      assertStroke(viewer.wire, -89, tip, new RawVector3d(0.12, 0.365, 0));
      assertStroke(viewer.wire, -88, tip, new RawVector3d(-0.12, 0.365, 0));
      assertTrue(retired.isEmpty());
      marker.update(viewer.user, 1, 0.75f, new Motion(), retired::add);
      assertEquals(-90, assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
      assertEquals(List.of(-89, -88), retired);
      assertArrayEquals(new int[]{-90}, marker.entityIds().toArray());
      assertNull(viewer.wire.readOutbound());
    }
  }

  // Apply the client's T * R * S transform to the centers of the bottom and top faces of a unit cube.
  private static void assertStroke(EmbeddedChannel wire, int entityId, RawVector3d from, RawVector3d to) {
    ByteBuf packet = wire.readOutbound();
    assertNotNull(packet);
    try {
      VARINT.decode(packet);
      assertEquals(entityId, VARINT.decode(packet));
      RawVector3d scale = null, translation = null, q = null;
      float qw = 0;
      int index;
      while ((index = packet.readUnsignedByte()) != 255) {
        VARINT.decode(packet);
        switch (index) {
          case 11 -> translation = RawVector3d.FLOAT_STREAM_CODEC.decode(packet);
          case 12 -> scale = RawVector3d.FLOAT_STREAM_CODEC.decode(packet);
          case 13 -> {
            q = RawVector3d.FLOAT_STREAM_CODEC.decode(packet);
            qw = packet.readFloat();
          }
          case 16, 23 -> VARINT.decode(packet);
          default -> fail("Unexpected display metadata " + index);
        }
      }
      assertNotNull(scale);
      assertNotNull(translation);
      assertNotNull(q);
      for (int end = 0; end <= 1; end++) {
        var face = new RawVector3d(scale.x() / 2, end * scale.y(), scale.z() / 2);
        var rotated = q.scale(2 * q.dotProduct(face)).add(face.scale(qw * qw - q.lengthSqr())).add(q.crossProduct(face).scale(2 * qw));
        assertEquals(0, translation.add(rotated).subtract(end == 0 ? from : to).length(), 1E-6);
      }
    } finally {
      packet.release();
    }
  }

  @Test
  void keepsCollisionEdgesAliveWhenNeighboringFloorBlocksMergeAndSplit() throws Exception {
    var renderer = new DebugBoxRenderer();
    renderer.enable();
    try (var viewer = new Viewer()) {
      var left = BlockShapes.cubeAt(20_000_000, 63, -32);
      var right = BlockShapes.cubeAt(20_000_001, 63, -32);
      var floor = BlockShapes.merge(left, right);
      renderer.renderCollisions(viewer.user, left);
      Set<Integer> ids = readDisplayIds(viewer.wire);

      renderer.renderCollisions(viewer.user, floor);
      assertEdgeUpdates(viewer.wire, ids, 8);
      renderer.renderCollisions(viewer.user, right);
      assertEdgeUpdates(viewer.wire, ids, 8);
      renderer.renderCollisions(viewer.user, right);
      assertNull(viewer.wire.readOutbound());

      renderer.renderCollisions(viewer.user, BlockShapes.emptyShape());
      assertRemoved(viewer.wire, ids);
    } finally {
      renderer.disable();
    }
  }

  @Test
  void keepsAnUnchangedCollisionBoxAndReanchorsAfterALongMove() throws Exception {
    var renderer = new DebugBoxRenderer();
    renderer.enable();
    try (var viewer = new Viewer()) {
      var fixed = BlockShapes.cubeAt(0, 0, 0);
      var other = BlockShapes.cubeAt(3, 0, 0);
      renderer.renderCollisions(viewer.user, fixed);
      Set<Integer> fixedIds = readDisplayIds(viewer.wire);
      renderer.renderCollisions(viewer.user, BlockShapes.merge(fixed, other));
      Set<Integer> otherIds = readDisplayIds(viewer.wire);
      assertTrue(Collections.disjoint(fixedIds, otherIds));
      renderer.renderCollisions(viewer.user, BlockShapes.merge(BlockShapes.cubeAt(4, 0, 0), fixed));
      assertEdgeUpdates(viewer.wire, otherIds, 12);

      renderer.renderCollisions(viewer.user, BlockShapes.cubeAt(-100, 0, 0));
      Set<Integer> retired = new HashSet<>(fixedIds);
      retired.addAll(otherIds);
      var destroy = assertInstanceOf(EntityDestroyPacket.class, read(viewer.wire));
      assertEquals(retired, Arrays.stream(destroy.entityIds()).boxed().collect(Collectors.toSet()));
      Set<Integer> replacements = readDisplayIds(viewer.wire);
      assertTrue(Collections.disjoint(retired, replacements));
      renderer.renderCollisions(viewer.user, BlockShapes.emptyShape());
      assertRemoved(viewer.wire, replacements);
    } finally {
      renderer.disable();
    }
  }

  private static void assertEdgeUpdates(EmbeddedChannel wire, Set<Integer> existing, int count) {
    Set<Integer> updated = new HashSet<>();
    for (int i = 0; i < count; i++) {
      int id = assertInstanceOf(EntityMetadataPacket.class, read(wire)).entityId();
      assertTrue(existing.contains(id));
      assertTrue(updated.add(id));
    }
    assertNull(wire.readOutbound());
  }

  @Test
  void removesExactlyTheViewerDisplaysWhenTheTargetDisappearsOrTheDebugEnds() throws Exception {
    var linker = new PacketPerfectSubscriptionLinker();
    var renderer = new DebugBoxRenderer();
    renderer.enable();
    linker.linkSubscriptionsIn(renderer);
    try (var first = new Viewer(); var second = new Viewer()) {
      EntityTypeData type = new EntityTypeData("Zombie", HitboxSize.of(0.6f, 1.95f), 154, true, 11);
      Entity target = new Entity(123, type, false);
      first.meta.connection().enterEntity(target);
      second.meta.connection().enterEntity(new Entity(123, type, false));
      first.tick();
      Set<Integer> ids = readDisplayIds(first.wire);
      assertNull(second.wire.readOutbound());
      second.tick();
      Set<Integer> otherIds = readDisplayIds(second.wire);
      first.tick();
      assertNull(first.wire.readOutbound());
      first.meta.connection().markForDeletion(123, new Entity.Destroyed());
      first.tick();
      assertRemoved(first.wire, ids);
      first.meta.connection().enterEntity(target);
      first.tick();
      ids = readDisplayIds(first.wire);
      renderer.channelDisabled(first.user, DEBUG_HITBOXES);
      assertRemoved(first.wire, ids);
      first.tick();
      ids = readDisplayIds(first.wire);
      PacketEventBus.dispatch(new PacketSendEvent(first.user, WirePackets.createPlayPacket(RESPAWN, 777)));
      assertRemoved(first.wire, ids);
      first.tick();
      readDisplayIds(first.wire);
      PacketEventBus.dispatch(new PacketReceiveEvent(first.user, WirePackets.createPlayPacket(CONFIGURATION_ACK, 777)));
      assertNull(first.wire.readOutbound());
      first.tick();
      ids = readDisplayIds(first.wire);
      assertNull(second.wire.readOutbound());
      renderer.disable();
      assertRemoved(first.wire, ids);
      assertRemoved(second.wire, otherIds);
      first.tick();
      assertNull(first.wire.readOutbound());
    } finally {
      linker.disable();
    }
  }

  private static final class Viewer implements AutoCloseable {
    final EmbeddedChannel wire = new EmbeddedChannel();
    final Binding binding;
    final User user;
    final MetadataBundle meta;

    Viewer() throws ReflectiveOperationException {
      this(777);
    }

    Viewer(int protocolVersion) throws ReflectiveOperationException {
      wire.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
      wire.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
      binding = Binding.bind(wire);
      var state = Binding.class.getDeclaredField("connectionState");
      state.setAccessible(true);
      state.set(binding, PLAY);
      var protocol = Binding.class.getDeclaredField("protocolVersion");
      protocol.setAccessible(true);
      protocol.setInt(binding, protocolVersion);
      user = createUser();
      meta = new MetadataBundle(null, user);
    }

    private User createUser() {
      return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
        (proxy, method, args) -> switch (method.getName()) {
          case "binding" -> binding;
          case "protocolVersion" -> binding.protocolVersion();
          case "hasPlayer" -> true;
          case "meta" -> meta;
          case "receives" -> args[0] == DEBUG_HITBOXES;
          default -> throw new AssertionError(method);
        });
    }

    void tick() {
      PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777)));
    }

    public void close() {
      binding.close();
      wire.finishAndReleaseAll();
    }
  }

  private static Set<Integer> readDisplayIds(EmbeddedChannel wire) {
    Set<Integer> ids = new HashSet<>();
    for (int i = 0; i < 12; i++) {
      EntitySpawnPacket spawn = assertInstanceOf(EntitySpawnPacket.class, read(wire));
      assertEquals("block_display", spawn.entityType().path());
      assertTrue(spawn.entityId() < 0);
      assertTrue(ids.add(spawn.entityId()));
      assertEquals(spawn.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(wire)).entityId());
    }
    return ids;
  }

  private static void assertRemoved(EmbeddedChannel wire, Set<Integer> ids) {
    EntityDestroyPacket destroy = assertInstanceOf(EntityDestroyPacket.class, read(wire));
    assertEquals(ids.size(), destroy.entityCount());
    assertEquals(ids, Arrays.stream(destroy.entityIds()).boxed().collect(Collectors.toSet()));
    assertNull(wire.readOutbound());
  }

  private static Object read(EmbeddedChannel wire) {
    ByteBuf packet = wire.readOutbound();
    assertNotNull(packet);
    try {
      return WirePackets.decodePacket(CLIENTBOUND, PLAY, 777, packet);
    } finally {
      packet.release();
    }
  }
}

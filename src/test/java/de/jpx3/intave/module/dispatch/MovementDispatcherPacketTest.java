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

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.variant.BlockVariant;
import de.jpx3.intave.block.variant.BlockVariantRegister;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.contract.PacketContract;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.TypedPacketContract;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BlockCacheEntry;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Input;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import io.netty.buffer.ByteBuf;
import org.bukkit.Location;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.ENTITY_ACTION_IN;
import static de.jpx3.intave.packet.contract.PacketType.Client.PLAYER_INPUT;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class MovementDispatcherPacketTest {
  private static final int SELF = 12;
  private NativeFeedbackTestSupport feedback;

  @BeforeEach
  void link() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
  }

  @AfterEach
  void unlink() throws Exception {
    feedback.close();
  }

  @Test
  void analogSteeringKeepsAxesAndJumpOnANewerServer() {
    for (int protocol : new int[]{47, 767}) {
      User user = client(protocol);
      var movement = user.meta().movement();
      receive(user, PLAYER_INPUT, b -> b.writeFloat(-0.98F).writeFloat(0.98F).writeByte(3));
      assertTrue(movement.legacyVehicleKeyInput);
      assertEquals(-1, movement.legacyVehicleStrafeKey);
      assertEquals(1, movement.legacyVehicleForwardKey);
      assertTrue(movement.clientPressedJump);
      assertFalse(movement.sneaking);
      assertEquals(Input.none(), movement.input);
      command(user, 0);
      assertTrue(movement.sneaking);
      command(user, 1);
      assertFalse(movement.sneaking);
    }
  }

  @Test
  void sneakUsesTheClientCommandUntil1216EvenOnALegacyServer() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    for (int protocol : new int[]{768, 770, 771, 776, 777}) {
      User user = client(protocol);
      var movement = user.meta().movement();
      boolean usesCommand = protocol < 771;
      if (usesCommand) {
        receive(user, PLAYER_INPUT, b -> b.writeByte(32));
        assertFalse(movement.sneaking);
        command(user, 0);
      }
      receive(user, PLAYER_INPUT, b -> b.writeByte(33));
      assertTrue(movement.sneaking);
      assertTrue(movement.input.forwardKey());
      assertTrue(movement.input.sneakKey());
      assertFalse(movement.legacyVehicleKeyInput);
      receive(user, PLAYER_INPUT, b -> b.writeByte(1));
      assertTrue(movement.lastInput.sneakKey());
      assertEquals(usesCommand, movement.sneaking);
      if (usesCommand) command(user, 1);
      assertFalse(movement.sneaking);

      command(user, usesCommand ? 3 : 1);
      assertTrue(movement.sprinting);
      command(user, usesCommand ? 4 : 2);
      assertFalse(movement.sprinting);
    }
  }

  @Test
  void cancelledSneakDoesNotCommitThePackedKeys() {
    User user = client(776);
    user.meta().punishment().timeLastSneakToggleCancel = System.currentTimeMillis();
    assertTrue(receive(user, PLAYER_INPUT, b -> b.writeByte(33)).isCancelled());
    assertEquals(Input.none(), user.meta().movement().input);
    User legacy = client(47);
    legacy.meta().punishment().timeLastSneakToggleCancel = System.currentTimeMillis();
    assertTrue(command(legacy, 0).isCancelled());
  }

  @Test
  @SuppressWarnings("unchecked")
  void sleepAndWakeBeforeTheFirstAcknowledgementApplyInOrder() throws Exception {
    var field = BlockVariantRegister.class.getDeclaredField("blockVariants");
    field.setAccessible(true);
    var variants = (Map<Material, Map<Integer, BlockVariant>>) field.get(null);
    var missingBed = (BlockVariant) Proxy.newProxyInstance(BlockVariant.class.getClassLoader(),
      new Class<?>[]{BlockVariant.class}, (proxy, method, args) -> null);
    var previous = variants.put(Material.AIR, Map.of(0, missingBed));
    try {
      User user = client(47);
      var bed = new BlockPosition(-3, 64, 5);
      var entered = send(user, BED, b -> {
        VARINT.encode(b, SELF);
        BlockPosition.LEGACY_STREAM_CODEC.encode(b, bed);
      });
      var left = send(user, ANIMATION, b -> b.writeByte(SELF).writeByte(2));
      var movement = user.meta().movement();
      assertNull(movement.sleepingBedPosition);
      acknowledge(user, entered.get(1));
      assertEquals(bed, movement.sleepingBedPosition);
      acknowledge(user, left.get(1));
      assertNull(movement.sleepingBedPosition);
    } finally {
      if (previous == null) variants.remove(Material.AIR);
      else variants.put(Material.AIR, previous);
    }
  }

  @Test
  void onlyThePlayersWakeAnimationQueuesFeedbackOnEachProtocol() {
    for (int protocol : new int[]{47, 776, 777}) {
      User user = client(protocol);
      int wake = protocol == 777 ? 0 : 2;
      for (int id : new int[]{0, 1, 2, 3, 5, 255}) {
        var sent = send(user, ANIMATION, b -> b.writeByte(SELF).writeByte(id));
        assertEquals(id == wake ? 2 : 1, sent.size(), "protocol " + protocol + ", animation " + id);
        if (id == wake) acknowledge(user, sent.get(1));
      }
      assertEquals(1, send(user, ANIMATION, b -> b.writeByte(SELF + 1).writeByte(wake)).size());
    }
  }

  @Test
  void respawnResetsViolationsOnSendAndMovementOnAcknowledgement() throws Exception {
    var executor = Synchronizer.class.getDeclaredField("synchronizationExecutor");
    executor.setAccessible(true);
    var previous = executor.get(null);
    var scheduled = new ArrayDeque<Runnable>();
    executor.set(null, (Executor) scheduled::add);
    try {
      for (int protocol : new int[]{47, 776}) {
        User user = client(protocol);
        var meta = user.meta();
        meta.violationLevel().physicsVelocityVL = 5;
        meta.violationLevel().physicsVL = 19;
        meta.movement().sneaking = true;
        meta.movement().baseMotionY = 3;
        var packet = WirePackets.<PacketContract>createPlayPacket(RESPAWN, protocol);
        assertTrue(PacketEventBus.dispatch(new PacketSendEvent(user, RESPAWN, packet, true)).isEmpty());
        assertEquals(19, meta.violationLevel().physicsVL);
        var sent = PacketEventBus.dispatch(new PacketSendEvent(user, RESPAWN, packet));
        assertEquals(RESPAWN, sent.get(0).type());
        assertEquals(9, meta.violationLevel().physicsVL);
        assertEquals(0, meta.violationLevel().physicsVelocityVL);
        assertTrue(meta.movement().sneaking);
        assertEquals(3, meta.movement().baseMotionY);
        acknowledge(user, sent.get(1));
        assertFalse(meta.movement().sneaking);
        assertEquals(0, meta.movement().baseMotionY);
        assertEquals(1, scheduled.size());
        scheduled.remove().run();
        assertTrue(meta.inventory().releaseItemNextTick);
      }
    } finally {
      executor.set(null, previous);
    }
  }

  private static User client(int protocol) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    UUID id = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getUniqueId" -> id;
      case "getEntityId" -> SELF;
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    BlockCacheEntry air = new BlockCacheEntry(null, null, Material.AIR, 0);
    var cache = (BlockCache) Proxy.newProxyInstance(BlockCache.class.getClassLoader(), new Class<?>[]{BlockCache.class},
      (proxy, method, args) -> method.getName().equals("peekStateAt") ? air : null);
    return UserFactory.createTestUserFor(player, (user, method) -> switch (method) {
      case "protocolVersion" -> protocol;
      case "blockCache" -> cache;
      default -> null;
    });
  }

  private static PacketReceiveEvent command(User user, int actionId) {
    return receive(user, ENTITY_ACTION_IN, b -> b.writeByte(SELF).writeByte(actionId).writeByte(0));
  }

  private static PacketReceiveEvent receive(User user, Client type, Consumer<ByteBuf> payload) {
    var event = new PacketReceiveEvent(user, type, roundTrip(SERVERBOUND, type, user.protocolVersion(), payload));
    PacketEventBus.dispatch(event);
    return event;
  }

  private static List<TypedPacketContract> send(User user, Server type, Consumer<ByteBuf> payload) {
    return PacketEventBus.dispatch(new PacketSendEvent(user, type, roundTrip(CLIENTBOUND, type, user.protocolVersion(), payload)));
  }

  private static void acknowledge(User user, TypedPacketContract marker) {
    PacketReceiveEvent reply = NativeFeedbackTestSupport.acknowledgement(user, marker);
    PacketEventBus.dispatch(reply);
    assertTrue(reply.isCancelled());
  }
}

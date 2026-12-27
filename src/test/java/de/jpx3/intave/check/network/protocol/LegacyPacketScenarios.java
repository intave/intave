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

package de.jpx3.intave.check.network.protocol;

import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.cache.BlockCaches;
import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.check.combat.killaura.NoSwingHeuristic;
import de.jpx3.intave.check.combat.killaura.PacketOrderSwingHeuristic;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.player.PlayerHandTracker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityUsePacket;
import de.jpx3.intave.packet.contract.mutable.MutableHeldItemSlotInPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import io.netty.buffer.ByteBuf;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.function.ThrowingConsumer;

import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static de.jpx3.intave.check.movement.environment.MoveMetric.FLYING_PACKET_ACCURATE;
import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

abstract class LegacyPacketScenarios extends ProtocolPacketTestBase {
  static final BlockPosition AIR_USE = new BlockPosition(-1, -1, -1);
  static final BlockCache STONE_FLOOR = MockFullBlockStaticPlane.createWithHorizontalPlaneAt(63);
  User client;

  // JUnit only runs lifecycle hooks around the factory. Give every case its own channel and listeners.
  static <S extends LegacyPacketScenarios> DynamicTest scenario(String setting, Supplier<S> factory, ThrowingConsumer<S> test) {
    return dynamicTest(setting, () -> {
      S session = factory.get();
      var executor = field(Synchronizer.class, "synchronizationExecutor");
      Object saved = executor.get(null);
      try {
        session.setUp();
        executor.set(null, (Executor) Runnable::run);
        session.joinSurvival();
        UserRepository.manuallyRegisterUser(session.client.player(), session.client);
        try {
          test.accept(session);
        } finally {
          UserRepository.unregisterUser(session.client.player());
        }
      } finally {
        executor.set(null, saved);
        session.tearDown();
      }
    });
  }

  BlockCache worldBlocks() {
    return BlockCaches.emptyCache();
  }

  final void joinSurvival() throws ReflectiveOperationException {
    client = user(VER_1_8, worldBlocks());
    client.meta().abilities().setGameMode(GameMode.SURVIVAL);
    client.meta().abilities().unsynchronizedHealth = 20;
    field(Binding.class, "user").set(binding, client);
    field(Binding.class, "protocolVersion").set(binding, VER_1_8);
    var movement = client.meta().movement();
    movement.setPosition(0.5, 64, 0.5);
    movement.setLastPosition(0.5, 64, 0.5);
    movement.setVerifiedLastPosition(movement.position(), "join");
    movement.setPast(TELEPORT, 100);
    linker.linkSubscriptionsIn(new Constraints(client, check));
    linker.linkSubscriptionsIn(new SentSlotTwice(client, check));
    linker.linkSubscriptionsIn(new InvalidRelease(check));
    linker.linkSubscriptionsIn(new InvalidPitch(check));
    linker.linkSubscriptionsIn(new SkinBlinker(check));
    linker.linkSubscriptionsIn(new ElytraInput(client, check));
    linker.linkSubscriptionsIn(new MoveTickLimit(client, check));
  }

  void tick() {
    var movement = client.meta().movement();
    assertFalse(move(FLYING, movement.position(), movement.onGround()).isCancelled(), "ordinary movement");
  }

  // Supply the keys and displacement that the movement simulation has already confirmed.
  void confirmWalking(int forward, int strafe, boolean sneaking) {
    var movement = client.meta().movement();
    movement.setSneaking(sneaking);
    movement.keyForward = forward;
    movement.keyStrafe = strafe;
    movement.setPast(FLYING_PACKET_ACCURATE, 10);
    double speed = (sneaking ? 0.06 : 0.2) / Math.hypot(forward, strafe);
    movement.updateMovement(0.5 + speed * strafe, 64, 0.5 + speed * forward, 0, 0, true, false);
  }

  PacketReceiveEvent move(Client type, Position position, boolean grounded) {
    return move(type, position, new Rotation(25, 10), grounded);
  }

  PacketReceiveEvent move(Client type, Position position, Rotation rotation, boolean grounded) {
    Packet packet = packet(client, type);
    var movement = (MutablePlayerMovement) packet;
    if (type == POSITION || type == POSITION_LOOK) {
      movement.setPosition(position);
    }
    if (type == LOOK || type == POSITION_LOOK) {
      movement.setRotation(rotation);
    }
    movement.setOnGround(grounded);
    return receive(client, type, packet);
  }

  void assertClean() {
    assertEquals(0, reports, "vanilla control must not report");
    assertTrue(diagnostics.isEmpty(), diagnostics::toString);
  }

  void assertDetected(boolean prevented, String reason) {
    assertTrue(prevented || reports > 0, () -> "Intave allowed " + reason + " without a report");
  }

  void drainReplays(Consumer<Packet> forwarded) {
    channel.runPendingTasks();
    ByteBuf replay;
    while ((replay = channel.readInbound()) != null) {
      try {
        forwarded.accept(WirePackets.decodeServerboundPacket(PLAY, VER_1_8, replay));
      } finally {
        replay.release();
      }
    }
  }

  Killaura combatCheck() throws ReflectiveOperationException {
    var combat = enabledCheck(Killaura.class);
    field(Killaura.class, "classicViolationLevelMap").set(combat, Map.of());
    return combat;
  }

  PacketReceiveEvent attack() {
    return attack(42);
  }

  void linkSwingChecks() throws ReflectiveOperationException {
    var combat = combatCheck();
    linker.linkSubscriptionsIn(new PacketOrderSwingHeuristic(combat));
    linker.linkSubscriptionsIn(new NoSwingHeuristic(combat));
  }

  Entity trackedPlayer(int id) {
    var target = new Entity(id, new EntityTypeData("Player", HitboxSize.playerDefault(), 1, true, 0), true);
    target.health = 20;
    client.meta().connection().enterEntity(target);
    client.meta().connection().tracedEntities().add(target);
    return target;
  }

  void positionEntity(Entity target, double x, double y, double z) {
    target.setPositionAndRotationSpawnMob(x, y, z, y);
    target.immediateServerPosition.setX(x);
    target.immediateServerPosition.setY(y);
    target.immediateServerPosition.setZ(z);
    assertTrue(target.clientSynchronized);
  }

  PacketReceiveEvent attack(int entityId) {
    MutableEntityUsePacket attack = packet(client, USE_ENTITY);
    attack.setAction(EntityUseAction.ATTACK);
    attack.setEntityId(entityId);
    return receive(client, USE_ENTITY, attack);
  }

  PacketReceiveEvent slot(int index) {
    MutableHeldItemSlotInPacket packet = packet(client, HELD_ITEM_SLOT_IN);
    packet.setSlot(index);
    return receive(client, HELD_ITEM_SLOT_IN, packet);
  }

  PacketReceiveEvent dig(PlayerDigAction action, BlockPosition position, Direction face) {
    MutableBlockDigPacket packet = packet(client, BLOCK_DIG);
    packet.setAction(action);
    packet.setBlockPosition(position);
    packet.setDirection(face);
    return receive(client, BLOCK_DIG, packet);
  }

  void equip(String item) {
    ItemProperties.setup();
    linker.linkSubscriptionsIn(new PlayerHandTracker());
    setHotbarItem(client, 0, item);
    setHotbarItem(client, 1, null);
  }

  void equipForUse(String item) {
    equip(item);
    if (item.equals("bow")) {
      setHotbarItem(client, 2, "arrow");
    } else if (item.equals("apple")) {
      foodLevel = 16;
      var abilities = client.meta().abilities();
      abilities.synchronizeVitals(20, foodLevel, 5);
      abilities.unsynchronizedFoodLevel = foodLevel;
    }
  }

  PacketReceiveEvent use(String item, BlockPosition position, Direction face, RawVector3d cursor) {
    var stack = item == null ? null : new ItemStack(MinecraftKey.withDefaultNamespace(item), 1, VER_1_8);
    return useStack(stack, position, face, cursor);
  }

  PacketReceiveEvent useStack(ItemStack stack, BlockPosition position, Direction face, RawVector3d cursor) {
    // The carried stack is immutable on the legacy packet. Include it in the decoded fixture.
    Packet packet = roundTrip(SERVERBOUND, USE_ITEM_ON, VER_1_8, out -> {
      BlockPosition.LEGACY_STREAM_CODEC.encode(out, position);
      out.writeByte(face == null ? 255 : face.getIndex());
      ItemStack.codecFor(VER_1_8).encode(out, stack);
      RawVector3d.BYTE_HIT_POSITION_STREAM_CODEC.encode(out, cursor);
    });
    return receive(client, USE_ITEM_ON, packet);
  }
}

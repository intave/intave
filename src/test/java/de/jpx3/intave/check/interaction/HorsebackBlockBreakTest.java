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

import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.check.interaction.interaction.BlockInteraction;
import de.jpx3.intave.check.interaction.interaction.InteractionType;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.entity.EntityTracker;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BlockCacheEntry;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.world.permission.BlockBreakPermissionCheck;
import de.jpx3.intave.world.permission.WorldPermission;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.UUID;
import java.util.concurrent.Executor;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.BLOCK_DIG;
import static de.jpx3.intave.packet.contract.PacketType.Client.ENTITY_ACTION_IN;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_METADATA;
import static de.jpx3.intave.packet.contract.PacketType.Server.SPAWN_ENTITY;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static org.junit.jupiter.api.Assertions.*;

final class HorsebackBlockBreakTest {
  private static final int HORSE = 42;
  private NativeFeedbackTestSupport modules;
  private User user;
  private Interaction check;
  private Object previousExecutor;
  private Object previousPermission;
  private BlockPosition minedBlock;

  @BeforeEach
  void mountHorseInFrontOfWall() throws Exception {
    modules = new NativeFeedbackTestSupport();
    previousExecutor = replaceStatic(Synchronizer.class, "synchronizationExecutor", (Executor) Runnable::run);
    previousPermission = replaceStatic(WorldPermission.class, "blockBreakPermissionCheck", (BlockBreakPermissionCheck) (p, block) -> true);
    modules.linker.linkSubscriptionsIn(new EntityTracker());
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    UUID id = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getGameMode" -> GameMode.SURVIVAL;
      case "getLocation" -> new Location(world, 0.5, 64.4, 0.5);
      case "getUniqueId" -> id;
      case "isOnline" -> false;
      default -> null;
    });
    BlockCache wall = (BlockCache) Proxy.newProxyInstance(BlockCache.class.getClassLoader(), new Class<?>[]{BlockCache.class},
      (proxy, method, args) -> {
        if (method.getName().equals("override") && args[4] == Material.AIR) {
          minedBlock = new BlockPosition((int) args[1], (int) args[2], (int) args[3]);
        }
        if (method.getName().equals("typeAt")) {
          return Material.STONE;
        }
        if (method.getName().equals("variantIndexAt")) {
          return 0;
        }
        if (!method.getName().equals("outlineShapeAt") && !method.getName().equals("peekStateAt")) return null;
        int x = (int) args[0], y = (int) args[1], z = (int) args[2];
        boolean stone = z == 3 && y >= 65 && y <= 67;
        var shape = stone ? BlockShapes.cubeAt(x, y, z) : BlockShapes.emptyShape();
        if (method.getName().equals("peekStateAt")) {
          return new BlockCacheEntry(shape, shape, stone ? Material.STONE : Material.AIR, 0);
        }
        return shape;
      });
    user = UserFactory.createTestUserFor(player, (ignored, key) -> switch (key) {
      case "protocolVersion" -> 777;
      case "blockCache" -> wall;
      default -> null;
    });
    UserRepository.manuallyRegisterUser(player, user);
    setHotbarItem(user, 0, null);
    var spawn = roundTrip(CLIENTBOUND, SPAWN_ENTITY, 777, out ->
      out.writeByte(HORSE).writeZero(16).writeByte(67).writeDouble(0.5).writeDouble(64.4).writeDouble(0.5).writeZero(5));
    PacketEventBus.dispatch(new PacketSendEvent(user, spawn));
    var movement = user.meta().movement();
    movement.setVehicle(user.meta().connection().clientEntityById(HORSE));
    movement.positionX = movement.lastPositionX = 0.5;
    movement.positionY = movement.lastPositionY = 64.4;
    movement.positionZ = movement.lastPositionZ = 0.5;
    movement.setVerifiedPosition(movement.position());

    // The production constructors require a live plugin and register Bukkit listeners.
    check = new InteractionTestSupport().interaction;
    modules.linker.linkSubscriptionsIn(check);
  }

  @AfterEach
  void close() throws Exception {
    if (user != null) UserRepository.unregisterUser(user.player());
    replaceStatic(Synchronizer.class, "synchronizationExecutor", previousExecutor);
    replaceStatic(WorldPermission.class, "blockBreakPermissionCheck", previousPermission);
    modules.close();
  }

  @Test
  void acceptsUpperBlockAtRestAndRetainsRearingSeatForQueuedBreak() throws Exception {
    var movement = user.meta().movement();
    movement.recordRiderPosition(Rotation.zero());
    assertInitialBreak(new BlockPosition(0, 66, 3));

    sendHorseFlags(18, 0x20);
    var horse = movement.vehicle();
    horse.onUpdate();
    movement.recordRiderPosition(new Rotation(90, 0));
    assertEquals(0.5 + 0.7 * 0.45F, movement.interactionPosition().getX(), 1e-6);
    for (int tick = 0; tick < 5; tick++) horse.onUpdate();
    movement.recordRiderPosition(new Rotation(90, 0));
    BlockPosition target = new BlockPosition(1, 67, 3);
    assertInitialBreak(target);

    var queued = new BlockInteraction(1, null, user.player().getWorld(), user.player(), target, Direction.NORTH.getIndex(),
      InteractionType.BREAK, Material.AIR, null, PlayerHand.MAIN_HAND, PlayerDigAction.STOP_DESTROY_BLOCK,
      Float.NaN, Float.NaN, Float.NaN, 1);
    queued.allowBreakPrediction();
    var interactions = (Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class);
    interactions.interactionList.add(queued);
    // The horse turns on the next vehicle move. The held dig used the seat before the turn.
    movement.recordRiderPosition(new Rotation(-90, 0));
    assertTrue(check.receiveMovement(user));
    assertEquals(target, queued.raytraceResult().getBlockPos());
    assertEquals(target, minedBlock);
  }

  @Test
  void chargedJumpStartsRearingAfterTheHorseTickAndThenDecays() throws Exception {
    var movement = user.meta().movement();
    var horse = movement.vehicle();
    Rotation east = new Rotation(90, 0);
    var jump = roundTrip(SERVERBOUND, ENTITY_ACTION_IN, 777, out -> {
      VARINT.encode(out, user.entityId());
      out.writeByte(3).writeByte(100);
    });
    modules.linker.linkSubscriptionsIn(new MovementDispatcher());
    PacketEventBus.dispatch(new PacketReceiveEvent(user, jump));
    horse.onUpdate();
    movement.recordRiderPosition(east);
    assertEquals(0.5, movement.interactionPosition().getX(), 1e-6);
    horse.onUpdate();
    movement.recordRiderPosition(east);
    assertEquals(0.5 + 0.7 * 0.45F, movement.interactionPosition().getX(), 1e-6);
    for (int tick = 0; tick < 30; tick++) horse.onUpdate();
    movement.recordRiderPosition(east);
    assertEquals(0.5, movement.interactionPosition().getX(), 1e-6);

    sendHorseFlags(15, 1); // NoAI horses do not start a local rear on jump.
    PacketEventBus.dispatch(new PacketReceiveEvent(user, jump));
    horse.onUpdate();
    horse.onUpdate();
    movement.recordRiderPosition(east);
    assertEquals(0.5, movement.interactionPosition().getX(), 1e-6);
  }

  private void sendHorseFlags(int index, int flags) {
    var packet = roundTrip(CLIENTBOUND, ENTITY_METADATA, 777, out -> out.writeByte(HORSE)
      .writeByte(index).writeByte(0).writeByte(flags).writeByte(255));
    var forwarded = PacketEventBus.dispatch(new PacketSendEvent(user, packet));
    PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, forwarded.get(1)));
  }

  private void assertInitialBreak(BlockPosition target) {
    MutableBlockDigPacket dig = WirePackets.createPlayPacket(BLOCK_DIG, 777);
    dig.setBlockPosition(target);
    dig.setAction(PlayerDigAction.START_DESTROY_BLOCK);
    dig.setDirection(Direction.NORTH);
    var event = new PacketReceiveEvent(user, dig);
    PacketEventBus.dispatch(event);
    var interactions = (Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class);
    assertFalse(event.isCancelled());
    assertTrue(interactions.isBreakingBlock);
    assertTrue(interactions.interactionList.isEmpty());
  }

  private static Object replaceStatic(Class<?> owner, String name, Object value) throws ReflectiveOperationException {
    var field = owner.getDeclaredField(name);
    field.setAccessible(true);
    Object previous = field.get(null);
    field.set(null, value);
    return previous;
  }
}

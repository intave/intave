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

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.property.BlockStateProperties;
import de.jpx3.intave.block.tick.ShulkerBoxPhysics;
import de.jpx3.intave.block.tick.piston.PistonTick;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.block.view.MockFullBlockStaticPlane;
import de.jpx3.intave.check.movement.config.MovementConfiguration;
import de.jpx3.intave.check.movement.simulator.Simulation;
import de.jpx3.intave.check.movement.update.PistonActionUpdate;
import de.jpx3.intave.check.movement.update.SetOrAddMotion;
import de.jpx3.intave.check.movement.update.ShulkerBoxActionUpdate;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.mutable.MutableBlockActionPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.player.collider.complex.SimulationResult;
import de.jpx3.intave.share.Axis;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.world.PacketTerrain;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.Test;

import java.util.List;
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
      PacketTerrain.put(user, POSITION.east(2), Material.SLIME_BLOCK);
      PacketTerrain.put(user, POSITION.east(2).up(), Material.SLIME_BLOCK);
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
      for (int distance = 1; distance < 12; distance++) {
        PacketTerrain.put(user, POSITION.east(distance), Material.STONE);
      }
      PacketTerrain.put(user, POSITION.east(12), Material.SLIME_BLOCK);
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
  void movedShapesComeFromTheRecipientsStateAtDispatchTime() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    User user = client(777, null);
    PacketTerrain.put(user, POSITION.east(), Material.OAK_SLAB);
    PacketTerrain.put(user, POSITION.east(2), Material.SLIME_BLOCK);
    PacketTerrain.put(user, POSITION.east(3), Material.HONEY_BLOCK);
    PacketTerrain.put(user, POSITION.east(2).up(), Material.HONEY_BLOCK);
    PacketTerrain.put(user, POSITION.east(4), Material.TORCH);

    var snapshot = PistonStructure.resolve(user, POSITION, Direction.EAST, true);
    assertEquals(3, snapshot.blocks.size());
    assertEquals(List.of(new BoundingBox(0, 0, 0, 1, 0.5, 1)), snapshot.blocks.get(0).boxes());
    assertEquals(List.of(POSITION.east(2)), snapshot.slimeSources);
    assertTrue(snapshot.blocks.get(1).slime());
    assertTrue(snapshot.blocks.get(2).honey());
    PacketTerrain.put(user, POSITION.east(), Material.AIR);
    assertTrue(PistonStructure.resolve(user, POSITION, Direction.EAST, true).blocks.isEmpty());
    var retract = PistonStructure.resolve(user, POSITION, Direction.EAST, false);
    assertEquals(List.of(POSITION.east(2)), retract.slimeSources);
    assertEquals(1, retract.blocks.size());
    assertEquals(3, snapshot.blocks.size());
  }

  @Test
  void pistonLinesRespectObstructionsPushOnlyBlocksAndTheHeightLimit() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    var user = PacketTerrain.client(777);
    PacketTerrain.put(user, POSITION.east(), Material.SLIME_BLOCK);
    PacketTerrain.put(user, POSITION.east().up(), Material.OBSIDIAN);
    PacketTerrain.put(user, POSITION.east().south(), Material.WHITE_GLAZED_TERRACOTTA);
    PacketTerrain.put(user, POSITION.east(2), Material.WHITE_GLAZED_TERRACOTTA);
    assertEquals(2, PistonStructure.resolve(user, POSITION, Direction.EAST, true).blocks.size());
    assertSame(PistonStructure.EMPTY, PistonStructure.resolve(user, POSITION, Direction.EAST, false));
    PacketTerrain.put(user, POSITION.east(3), Material.OBSIDIAN);
    assertSame(PistonStructure.EMPTY, PistonStructure.resolve(user, POSITION, Direction.EAST, true));
    PacketTerrain.put(user, POSITION.east(3), Material.RED_BED);
    assertEquals(2, PistonStructure.resolve(user, POSITION, Direction.EAST, true).blocks.size());
    var ceiling = new BlockPosition(0, 255, 0);
    PacketTerrain.put(user, ceiling, Material.STONE);
    assertSame(PistonStructure.EMPTY, PistonStructure.resolve(user, ceiling.down(), Direction.UP, true));
  }

  @Test
  void stickyAttachmentsCountTowardsThePushLimit() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    var user = PacketTerrain.client(777);
    PacketTerrain.put(user, POSITION.east(), Material.SLIME_BLOCK);
    for (int i = 2; i <= 12; i++) {
      PacketTerrain.put(user, POSITION.east(i), Material.STONE);
    }
    assertEquals(12, PistonStructure.resolve(user, POSITION, Direction.EAST, true).blocks.size());
    PacketTerrain.put(user, POSITION.east().up(), Material.STONE);
    assertSame(PistonStructure.EMPTY, PistonStructure.resolve(user, POSITION, Direction.EAST, true));
    PacketTerrain.put(user, POSITION.east(12), Material.AIR);
    PacketTerrain.put(user, POSITION.east(2).up(), Material.CHEST);
    assertSame(PistonStructure.EMPTY, PistonStructure.resolve(user, POSITION, Direction.EAST, true));
  }

  @Test
  void queuedPistonCannotStartInAnotherDimension() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
      User user = client(777, null);
      user.meta().movement().setPosition(1.5, 64, 0.5);
      PacketTerrain.put(user, POSITION.east(), Material.HONEY_BLOCK);
      var sent = PacketEventBus.dispatch(action(user, PISTON, 0, 5));
      user.world().resetWorldState();
      acknowledge(user, sent.get(1));
      assertFalse(user.meta().movement().pistonTick().replaces(2, 64, 0));
    }
  }

  @Test
  void recipientsInTheSameWorldUseTheirOwnAcknowledgedPackets() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      var dispatcher = new MovementDispatcher();
      feedback.linker.linkSubscriptionsIn(dispatcher);
      User first = client(777, null);
      World world = first.player().getWorld();
      User second = client(777, null, world);
      first.meta().movement().setPosition(1.5, 64, 0.5);
      second.meta().movement().setPosition(1.5, 64, 0.5);
      PacketTerrain.put(first, POSITION.east(), Material.HONEY_BLOCK);
      PacketTerrain.put(second, POSITION.east(), Material.AIR);
      var cancelled = new PacketSendEvent(second, action(second, PISTON, 0, 5).packet(), true);
      assertTrue(PacketEventBus.dispatch(cancelled).isEmpty());
      var sent = PacketEventBus.dispatch(action(first, PISTON, 0, 5));
      acknowledge(first, sent.get(1));
      assertTrue(first.meta().movement().pistonTick().replaces(2, 64, 0));
      assertFalse(second.meta().movement().pistonTick().replaces(2, 64, 0));
      assertEquals(0, second.meta().connection().feedbackQueue().size());
      var other = PacketEventBus.dispatch(action(second, PISTON, 0, 5));
      acknowledge(second, other.get(1));
      assertFalse(second.meta().movement().pistonTick().replaces(2, 64, 0));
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
      PacketTerrain.put(user, POSITION.east(), Material.SLIME_BLOCK);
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
        PacketTerrain.put(user, POSITION.east(), Material.SLIME_BLOCK);
        var sent = PacketEventBus.dispatch(event);
        PacketTerrain.put(user, POSITION.east(), Material.AIR);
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
  void acknowledgedCloseRetractsTheHitboxWhileThePlayerIsIdle() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
      User user = client(777, null);
      var movement = user.meta().movement();
      movement.setPosition(2, 64, 0.5);
      PacketTerrain.put(user, POSITION, PURPLE_SHULKER_BOX);
      var state = user.blocks().stateAt(POSITION);
      var open = PacketEventBus.dispatch(action(user, PURPLE_SHULKER_BOX, 1, 1));
      acknowledge(user, open.get(0));
      acknowledge(user, open.get(2));
      for (int tick = 0; tick < 10; tick++) {
        PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777)));
      }
      assertEquals(65.5, user.blocks().playerCollisionShapeAt(state, POSITION).max(Axis.Y_AXIS));

      var close = PacketEventBus.dispatch(action(user, PURPLE_SHULKER_BOX, 1, 0));
      acknowledge(user, close.get(0));
      acknowledge(user, close.get(2));
      for (int tick = 1; tick <= 10; tick++) {
        PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777)));
        assertEquals(65.5 - tick * 0.05, user.blocks().playerCollisionShapeAt(state, POSITION).max(Axis.Y_AXIS), 1E-7);
      }
      assertTrue(movement.shulkerBoxes().isEmpty());
      assertTrue(user.blocks().outlineShapeAt(POSITION).isCubic());
      assertTrue(movement.tickAmbiguousUpdates.isEmpty());
    }
  }

  @Test
  void aShulkerTicksOnceAcrossIdleAndSimulatedTicks() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
      User user = client(768, null);
      var movement = user.meta().movement();
      movement.setPosition(2, 64, 0.5);
      PacketTerrain.put(user, POSITION, PURPLE_SHULKER_BOX);
      var sent = PacketEventBus.dispatch(action(user, PURPLE_SHULKER_BOX, 1, 1));
      acknowledge(user, sent.get(0));
      acknowledge(user, sent.get(2));
      PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 768)));
      assertTrue(movement.shulkerBoxes().containsKey(POSITION));
      assertEquals(0.1F, movement.shulkerBoxes().get(POSITION).progress());

      var result = SimulationResult.untouched(Motion.newEmpty());
      movement.assumeOccurred(Simulation.of(user, MovementConfiguration.blank(), movement, result));
      var branch = movement.mutableView();
      ShulkerBoxPhysics.applyAfterPlayerTick(user, branch, branch.position(), branch.mutableBaseMotionCopy());
      branch.commitTo(movement);
      movement.recordTickMovement(true, false);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 768)));
      assertEquals(0.2F, movement.shulkerBoxes().get(POSITION).progress());

      movement.recordTickMovement(false, true);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 768)));
      assertEquals(0.3F, movement.shulkerBoxes().get(POSITION).progress());
    }
  }

  @Test
  void idleShulkerPushWaitsForItsDeadlineAndPreservesEarlierVelocity() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    User user = client(768, null);
    PacketTerrain.put(user, POSITION, PURPLE_SHULKER_BOX);
    var movement = user.meta().movement();
    movement.setPosition(0.5, 65, 0.5);
    movement.setVerifiedLastPosition(movement.position(), "Standing on the box");
    var velocity = SetOrAddMotion.replacement(new Motion(0.1, 0.2, 0), movement);
    movement.queueTickAmbiguousUpdate(velocity);
    var open = ShulkerBoxActionUpdate.openEnded(POSITION, Direction.UP, true, movement);
    open.setRunNotAfter(movement.currentTick() + 1);
    movement.queueTickAmbiguousUpdate(open);

    movement.completeClientTick();
    assertTrue(movement.shulkerBoxes().isEmpty());
    assertEquals(65, movement.positionY());
    movement.completeClientTick();
    assertEquals(65 + (double) 0.1F + 0.01, movement.positionY(), 1E-12);
    assertEquals(movement.position(), movement.verifiedLastPosition());
    assertEquals(List.of(velocity), movement.possibleTickAmbiguousUpdates());
  }

  @Test
  void coloredShulkerOpensAndClosesOnItsPacketFacingAxis() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
      for (int protocol : new int[]{315, 777}) {
        for (int openCount : new int[]{1, 0}) {
          User user = client(protocol, null);
          var state = Blocks.forProtocol(protocol).get(PURPLE_SHULKER_BOX).defaultBlockState();
          PacketTerrain.put(user, POSITION, state.withProperty(BlockStateProperties.FACING, Direction.EAST));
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
    }
  }

  @Test
  void unknownTerrainLeavesOnlyThePacketDrivenHead() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      var dispatcher = new MovementDispatcher();
      feedback.linker.linkSubscriptionsIn(dispatcher);
      User user = client(777, null);
      var movement = user.meta().movement();
      movement.setPosition(1.5, 64, 0.5);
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
      PacketTerrain.put(user, POSITION.east(2), Material.SLIME_BLOCK);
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

  private static PacketSendEvent action(User user, Material material, int action, int data) {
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

  private static User client(int protocol, BlockView cache) {
    UUID worldId = UUID.randomUUID();
    return client(protocol, cache, FakeWorldFactory.createWorld((name, args) -> name.equals("getUID") ? worldId : null));
  }

  private static User client(int protocol, BlockView cache, World world) {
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
      case "blocks" -> cache;
      default -> null;
    });
    result.meta().connection().playerWorldId = world.getUID();
    return result;
  }
}

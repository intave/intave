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

import de.jpx3.intave.block.tick.ShulkerBox;
import de.jpx3.intave.block.tick.piston.PistonMovement;
import de.jpx3.intave.block.tick.piston.PistonTick;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.config.CrystalOptimizerMode;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.BundleDelimiterPacket;
import de.jpx3.intave.packet.contract.mutable.MutableAttackEntityPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityDestroyPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityUsePacket;
import de.jpx3.intave.packet.contract.mutable.MutableHeldItemSlotInPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemOnPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.BUNDLE_DELIMITER;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_DESTROY;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.share.PlayerHand.MAIN_HAND;
import static de.jpx3.intave.version.ProtocolVersions.*;
import static org.junit.jupiter.api.Assertions.*;

// Marlow's Crystal Optimizer 2.0.0 re-picks past an attacked crystal for both attack and use.
// FastCrystal also sends a placement outside vanilla's prediction counter.
// Exercise the gameplay packets without the mods' custom payloads.
final class MarlowsCrystalOptimizerPacketTest extends ProtocolPacketTestBase {
  private static final BlockPosition BASE = new BlockPosition(-2, 63, 1);
  private static final int CRYSTAL = 42;

  @Test
  void crystalRepicksRespectTheModeBeforeStandaloneAttackPackets() throws Exception {
    for (var mode : CrystalOptimizerMode.values()) {
      field(Protocol.class, "crystalOptimizerMode").set(check, mode);
      for (int protocol = VER_1_21_2; protocol < VER_26_1_1; protocol++) {
        testClient(protocol, user -> {
          attack(user, CRYSTAL);
          use(user, BASE, Direction.UP, 1);
          if (mode == CrystalOptimizerMode.ALLOW) {
            receive(user, CLIENT_TICK_END);
          } else {
            expectConflict(user, "block target changed");
          }
        });
      }
    }
  }

  @Test
  void allowAcceptsCrystalRepicksAndImmediateReplacement() throws Exception {
    field(Protocol.class, "crystalOptimizerMode").set(check, CrystalOptimizerMode.ALLOW);
    forEachClient(user -> {
      BlockPosition otherBase = BASE.add(-2, 0, 0);
      spawnCrystal(user, 43, otherBase);
      attack(user, CRYSTAL);
      attack(user, 43);
      use(user, otherBase, Direction.UP, 1);
      receive(user, CLIENT_TICK_END);
      attack(user, CRYSTAL);
      receive(user, CLIENT_TICK_END);
      use(user, BASE, Direction.UP, 2);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void allowStillChecksOtherTargetsAndPredictionSequences() throws Exception {
    field(Protocol.class, "crystalOptimizerMode").set(check, CrystalOptimizerMode.ALLOW);
    forEachClient(user -> {
      attack(user, CRYSTAL);
      attack(user, 99);
      expectConflict(user, "entity target changed");
      attack(user, 99);
      use(user, BASE, Direction.UP, 1);
      expectConflict(user, "block target changed");
      attack(user, CRYSTAL);
      use(user, BASE, Direction.UP, 3);
      expectConflict(user, "expected sequence 2");
      setHotbarItem(user, 0, "stone");
      attack(user, CRYSTAL);
      use(user, BASE, Direction.UP, 4);
      expectConflict(user, "block target changed");
    });
  }

  @Test
  void allowKeepsVanillaPredictionAcrossFastCrystalPlacements() throws Exception {
    field(Protocol.class, "crystalOptimizerMode").set(check, CrystalOptimizerMode.ALLOW);
    for (int protocol : new int[]{VER_1_21_11, VER_26_3}) {
      testClient(protocol, user -> {
        use(user, BASE, Direction.UP, 0);
        receive(user, CLIENT_TICK_END);
        use(user, BASE, Direction.UP, 5);
        receive(user, CLIENT_TICK_END);
        attack(user, CRYSTAL);
        use(user, BASE, Direction.UP, 0);
        use(user, BASE, Direction.UP, 6);
        receive(user, CLIENT_TICK_END);
        use(user, BASE, Direction.UP, 0);
        receive(user, CLIENT_TICK_END);
        assertTrue(diagnostics.isEmpty(), diagnostics::toString);
        use(user, BASE, Direction.UP, 8);
        expectConflict(user, "expected sequence 7 received 8");
        attack(user, 99);
        use(user, BASE, Direction.UP, 0);
        expectConflict(user, "block target changed");
      });
    }
  }

  @Test
  void allowStillChecksZeroSequencesForOtherItemsAndAirUse() throws Exception {
    field(Protocol.class, "crystalOptimizerMode").set(check, CrystalOptimizerMode.ALLOW);
    testClient(VER_1_21_11, user -> {
      use(user, BASE, Direction.UP, 5);
      receive(user, CLIENT_TICK_END);
      setHotbarItem(user, 0, "stone");
      use(user, BASE, Direction.UP, 0);
      expectConflict(user, "expected sequence 6 received 0");
      setHotbarItem(user, 0, "end_crystal");
      MutableUseItemPacket airUse = packet(user, USE_ITEM);
      airUse.setHand(MAIN_HAND);
      airUse.setSequenceNumber(0);
      receive(user, USE_ITEM, airUse);
      expectConflict(user, "expected sequence 1 received 0");
    });
  }

  @Test
  void allowCountsZeroWhenVanillaPredictionWrapsToZero() throws Exception {
    field(Protocol.class, "crystalOptimizerMode").set(check, CrystalOptimizerMode.ALLOW);
    testClient(VER_1_21_11, user -> {
      use(user, BASE, Direction.UP, -1);
      receive(user, CLIENT_TICK_END);
      use(user, BASE, Direction.UP, 0);
      receive(user, CLIENT_TICK_END);
      use(user, BASE, Direction.UP, 1);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void bothDetectionModesCheckFastCrystalPlacements() throws Exception {
    for (var mode : new CrystalOptimizerMode[]{CrystalOptimizerMode.DETECT, CrystalOptimizerMode.DETECT_AND_BLOCK}) {
      field(Protocol.class, "crystalOptimizerMode").set(check, mode);
      testClient(VER_1_21_11, user -> {
        use(user, BASE, Direction.UP, 5);
        receive(user, CLIENT_TICK_END);
        use(user, BASE, Direction.UP, 0);
        expectConflict(user, "expected sequence 6 received 0");
      });
    }
  }

  @Test
  void bothDetectionModesCheckCrystalRepicksAndObstruction() throws Exception {
    for (var mode : new CrystalOptimizerMode[]{CrystalOptimizerMode.DETECT, CrystalOptimizerMode.DETECT_AND_BLOCK}) {
      field(Protocol.class, "crystalOptimizerMode").set(check, mode);
      forEachClient(user -> {
        spawnCrystal(user, 43, BASE.add(-2, 0, 0));
        attack(user, CRYSTAL);
        attack(user, 43);
        expectConflict(user, "entity target changed");
        attack(user, CRYSTAL);
        use(user, BASE, Direction.UP, 1);
        expectConflict(user, "block target changed");
        use(user, BASE, Direction.UP, 2);
        expectConflict(user, "end crystal obstructs block");
      });
    }
  }

  @Test
  void placingThroughTheCrystalInTheAttackTickChangesTheTarget() {
    forEachClient(user -> {
      attack(user, CRYSTAL);
      use(user, BASE, Direction.UP, 1);
      expectConflict(user, "block target changed");
    });
  }

  @Test
  void attackingTheCrystalBehindTheFirstOneChangesTheTarget() {
    forEachClient(user -> {
      spawnCrystal(user, 43, BASE.add(-2, 0, 0));
      attack(user, CRYSTAL);
      attack(user, 43);
      expectConflict(user, "entity target changed");
    });
  }

  @Test
  void theCrystalStillCoversItsBaseOnTheNextTick() {
    forEachClient(user -> {
      attack(user, CRYSTAL);
      receive(user, CLIENT_TICK_END);
      use(user, BASE, Direction.UP, 1);
      expectConflict(user, "end crystal obstructs block");
    });
  }

  @Test
  void removalBecomesVisibleWithItsBundledFeedback() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      forEachClient(user -> {
        attack(user, CRYSTAL);
        receive(user, CLIENT_TICK_END);
        var acknowledgement = removeCrystal(user);
        use(user, BASE, Direction.UP, 1);
        expectConflict(user, "end crystal obstructs block");
        PacketEventBus.dispatch(acknowledgement);
        use(user, BASE, Direction.UP, 2);
        receive(user, CLIENT_TICK_END);
      });
    }
  }

  @Test
  void aDelayedRemovalAcknowledgementStillAllowsImmediateReplacement() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      forEachClient(user -> {
        attack(user, CRYSTAL);
        receive(user, CLIENT_TICK_END);
        var acknowledgement = removeCrystal(user);
        for (int tick = 0; tick < 8; tick++) {
          receive(user, CLIENT_TICK_END);
        }
        PacketEventBus.dispatch(acknowledgement);
        use(user, BASE, Direction.UP, 1);
        receive(user, CLIENT_TICK_END);
      });
    }
  }

  @Test
  void suppressingFeedbackCannotLeaveAGhostCrystal() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(Modules.feedback());
      forEachClient(user -> {
        attack(user, CRYSTAL);
        receive(user, CLIENT_TICK_END);
        user.meta().connection().simulatedFeedbackLossUntilNanos = System.nanoTime() + TimeUnit.MINUTES.toNanos(1);
        var removal = removalPacket(user);
        assertEquals(List.of(removal), PacketEventBus.dispatch(new PacketSendEvent(user, removal)));
        use(user, BASE, Direction.UP, 1);
        receive(user, CLIENT_TICK_END);
      });
    }
  }

  @Test
  void delayedRemovalFeedbackCannotClearANewerAttack() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      forEachClient(user -> {
        BlockPosition otherBase = BASE.add(2, 0, 0);
        spawnCrystal(user, 43, otherBase);
        attack(user, CRYSTAL);
        receive(user, CLIENT_TICK_END);
        var acknowledgement = removeCrystal(user);
        attack(user, 43);
        receive(user, CLIENT_TICK_END);
        PacketEventBus.dispatch(acknowledgement);
        use(user, otherBase, Direction.UP, 1);
        expectConflict(user, "end crystal obstructs block");
      });
    }
  }

  @Test
  void ordinaryClicksCanRepeatTheTargetOrReachAnExposedFace() {
    forEachClient(user -> {
      attack(user, CRYSTAL);
      attack(user, CRYSTAL);
      receive(user, CLIENT_TICK_END);
      user.meta().movement().setPosition(-1.5, 62, -1);
      use(user, BASE, Direction.NORTH, 1);
      receive(user, CLIENT_TICK_END);
      user.meta().movement().setPosition(0, 64, 0);
      use(user, BASE.add(2, 0, 0), Direction.UP, 2);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void vanillaCanClickTheBaseFromTheMaximumFaceOfTheCrystal() {
    forEachClient(user -> {
      user.meta().movement().setPosition(-0.4, 64, 1.5);
      attack(user, CRYSTAL);
      receive(user, CLIENT_TICK_END);
      // The eye is outside the half-open box and the ray enters at distance zero.
      user.meta().movement().setPosition(-0.5, 64, 1.5);
      clickBlock(user, BASE, Direction.UP, 1);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void anUnreportedMoveCanPutTheEyeOnTheCrystalBoundary() {
    forEachClient(user -> {
      user.meta().movement().setPosition(-1.5, 64, 2.5001);
      attack(user, CRYSTAL);
      receive(user, CLIENT_TICK_END);
      // Moving to z = 2.5 does not require the client to send its position.
      clickBlock(user, BASE, Direction.UP, 1);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void vanillaCanLookStraightDownFromTheTopBoundary() {
    forEachClient(user -> {
      var movement = user.meta().movement();
      movement.setPosition(-1.5, 64.3, 1.5);
      attack(user, CRYSTAL);
      receive(user, CLIENT_TICK_END);
      movement.setPosition(-1.5, 66 - (double) movement.eyeHeight(), 1.5);
      clickBlock(user, BASE, Direction.UP, 1);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void aDifferentCameraOrUnconfirmedPlayerPositionCannotProveObstruction() {
    forEachClient(user -> {
      attack(user, CRYSTAL);
      receive(user, CLIENT_TICK_END);
      user.meta().abilities().hasViewEntity = true;
      clickBlock(user, BASE, Direction.UP, 1);
      receive(user, CLIENT_TICK_END);
      user.meta().abilities().hasViewEntity = false;
      user.meta().movement().inRecovery = true;
      clickBlock(user, BASE, Direction.UP, 2);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void aSpectatorCanClickTheBlock() {
    forEachClient(user -> {
      attack(user, CRYSTAL);
      receive(user, CLIENT_TICK_END);
      user.meta().abilities().setGameMode(GameMode.SPECTATOR);
      clickBlock(user, BASE, Direction.UP, 1);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void dismountingDoesNotRestoreTheOriginalCrystalPosition() {
    forEachClient(user -> {
      attack(user, CRYSTAL);
      receive(user, CLIENT_TICK_END);
      var crystal = user.meta().connection().clientEntityById(CRYSTAL);
      var boat = EntitySpawnWirePacket.typeByName(user.protocolVersion(), "oak_boat", false);
      crystal.mountToEntity(Entity.create(43, boat, false, user.protocolVersion()));
      crystal.unmountFromEntity();
      use(user, BASE, Direction.UP, 1);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void aPistonCanStillMoveACrystalWhileRemovalIsInFlight() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      forEachClient(user -> {
        attack(user, CRYSTAL);
        receive(user, CLIENT_TICK_END);
        var acknowledgement = removeCrystal(user);
        var piston = new PistonMovement(BASE.add(-1, 1, 0), Direction.EAST, true, List.of());
        user.meta().movement().pistonTick = PistonTick.EMPTY.start(piston);
        receive(user, CLIENT_TICK_END);
        user.meta().movement().pistonTick = PistonTick.EMPTY;
        clickBlock(user, BASE, Direction.UP, 1);
        receive(user, CLIENT_TICK_END);
        PacketEventBus.dispatch(acknowledgement);
      });
    }
  }

  @Test
  void aShulkerBoxCanDisplaceTheCrystalBeforeTheNextPick() {
    forEachClient(user -> {
      attack(user, CRYSTAL);
      var movement = user.meta().movement();
      movement.setShulkerBoxes(Map.of(BASE.add(-1, 1, 0), ShulkerBox.opening(Direction.EAST)));
      receive(user, CLIENT_TICK_END);
      movement.setShulkerBoxes(Map.of());
      clickBlock(user, BASE, Direction.UP, 1);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void pistonContactMakesTheOriginalCrystalPositionUncertain() {
    forEachClient(user -> {
      attack(user, CRYSTAL);
      receive(user, CLIENT_TICK_END);
      var connection = user.meta().connection();
      connection.entityPistons.start(BASE.add(-1, 1, 0), Direction.EAST, true, false, false);
      connection.entityPistons.tick(List.of(connection.clientEntityById(CRYSTAL)));
      use(user, BASE, Direction.UP, 1);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void changingTheHeldItemAfterPickingMakesTheRangeUncertain() {
    forEachClient(user -> {
      attack(user, CRYSTAL);
      receive(user, CLIENT_TICK_END);
      MutableHeldItemSlotInPacket switchSlot = packet(user, HELD_ITEM_SLOT_IN);
      switchSlot.setSlot(1);
      receive(user, HELD_ITEM_SLOT_IN, switchSlot);
      use(user, BASE, Direction.UP, 1);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void aNewSpawnWithTheSameIdReplacesTheOldCrystal() {
    forEachClient(user -> {
      attack(user, CRYSTAL);
      receive(user, CLIENT_TICK_END);
      var replacement = EntitySpawnWirePacket.blockDisplay(user.protocolVersion(), CRYSTAL, UUID.randomUUID(), new Position());
      PacketEventBus.dispatch(new PacketSendEvent(user, replacement));
      use(user, BASE, Direction.UP, 1);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void thePredictionWindowExpiresAfterThirtyClientTicks() {
    forEachClient(user -> {
      attack(user, CRYSTAL);
      for (int tick = 0; tick < 30; tick++) {
        receive(user, CLIENT_TICK_END);
      }
      use(user, BASE, Direction.UP, 1);
      receive(user, CLIENT_TICK_END);
    });
  }

  @Test
  void anUncertainCrystalPositionCannotProveObstruction() {
    forEachClient(user -> {
      attack(user, CRYSTAL);
      receive(user, CLIENT_TICK_END);
      user.meta().connection().clientEntityById(CRYSTAL).clientSynchronized = false;
      use(user, BASE, Direction.UP, 1);
      receive(user, CLIENT_TICK_END);
    });
  }

  private void forEachClient(Consumer<User> scenario) {
    for (int protocol : new int[]{VER_26_1_1, VER_26_2, VER_26_3, VER_26_4, VER_26_4_1}) {
      testClient(protocol, scenario);
    }
  }

  private void testClient(int protocol, Consumer<User> scenario) {
    User user = user(protocol);
    user.meta().abilities().setGameMode(GameMode.SURVIVAL);
    user.meta().movement().setPosition(0, 64, 0);
    setHotbarItem(user, 0, "end_crystal");
    spawnCrystal(user, CRYSTAL, BASE);
    var constraints = new Constraints(user, check);
    linker.linkSubscriptionsIn(constraints);
    receive(user, CLIENT_TICK_END);
    scenario.accept(user);
    assertTrue(diagnostics.isEmpty(), () -> "protocol " + protocol + " " + diagnostics);
    linker.removeSubscriptionsOf(constraints);
  }

  private void spawnCrystal(User user, int id, BlockPosition base) {
    var type = EntitySpawnWirePacket.typeByName(user.protocolVersion(), "end_crystal", false);
    var crystal = Entity.create(id, type, false, user.protocolVersion());
    crystal.setPosition(base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5);
    user.meta().connection().enterEntity(crystal);
  }

  private MutableEntityDestroyPacket removalPacket(User user) {
    MutableEntityDestroyPacket removal = WirePackets.createPlayPacket(ENTITY_DESTROY, user.protocolVersion());
    removal.setEntityIds(new int[]{17, CRYSTAL});
    var connection = user.meta().connection();
    connection.removeClientEntity(connection.clientEntityById(CRYSTAL));
    return removal;
  }

  private PacketReceiveEvent removeCrystal(User user) {
    MutableEntityDestroyPacket removal = removalPacket(user);
    BundleDelimiterPacket delimiter = WirePackets.createPlayPacket(BUNDLE_DELIMITER, user.protocolVersion());
    var plan = PacketEventBus.dispatchSendPlan(new PacketSendEvent(user, removal));
    var sent = plan.outgoingPackets(delimiter, false);
    assertEquals(4, sent.size());
    assertSame(delimiter, sent.getFirst());
    assertSame(removal, sent.get(1));
    assertSame(delimiter, sent.getLast());
    return NativeFeedbackTestSupport.acknowledgement(user, sent.get(2));
  }

  private void attack(User user, int id) {
    if (user.protocolVersion() >= VER_26_1_1) {
      MutableAttackEntityPacket attack = packet(user, ATTACK_ENTITY);
      attack.setEntityId(id);
      receive(user, ATTACK_ENTITY, attack);
    } else {
      MutableEntityUsePacket attack = packet(user, USE_ENTITY);
      attack.setEntityId(id);
      attack.setAction(EntityUseAction.ATTACK);
      receive(user, USE_ENTITY, attack);
    }
    receive(user, user.protocolVersion() >= VER_26_3 ? PUNCH : ARM_ANIMATION);
  }

  private void use(User user, BlockPosition base, Direction face, int sequence) {
    clickBlock(user, base, face, sequence);
    if (face == Direction.UP && user.protocolVersion() < VER_26_3) {
      receive(user, ARM_ANIMATION);
    }
  }

  private void clickBlock(User user, BlockPosition base, Direction face, int sequence) {
    MutableUseItemOnPacket use = packet(user, USE_ITEM_ON);
    use.setBlockPosition(base);
    use.setDirection(face);
    use.setHitPosition(face == Direction.UP ? new RawVector3d(0.5, 1, 0.5) : new RawVector3d(0.5, 0.5, 0));
    use.setSequenceNumber(sequence);
    receive(user, USE_ITEM_ON, use);
  }

  private void expectConflict(User user, String reason) {
    int before = reports;
    receive(user, CLIENT_TICK_END);
    assertEquals(before + 1, reports, () -> "protocol " + user.protocolVersion() + " " + diagnostics);
    assertEquals(1, diagnostics.size());
    assertTrue(diagnostics.getFirst().contains(reason), diagnostics::toString);
    diagnostics.clear();
  }
}

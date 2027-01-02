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

package de.jpx3.intave.check.combat.killaura;

import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.check.combat.killaura.accuracy.AccuracyHitboxCornerHeuristic;
import de.jpx3.intave.check.combat.killaura.accuracy.AccuracyLongTermHeuristic;
import de.jpx3.intave.check.combat.killaura.rotation.RotationAccuracyYawHeuristic;
import de.jpx3.intave.check.combat.killaura.rotation.RotationExactHeuristic;
import de.jpx3.intave.check.combat.killaura.rotation.RotationSnapHeuristic;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.CorrectionTestExtension;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.player.PlayerHandTracker;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.mutable.*;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.*;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import io.netty.buffer.Unpooled;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static de.jpx3.intave.check.movement.environment.MoveMetric.BLOCK_PLACEMENT;
import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(CorrectionTestExtension.class)
final class HeuristicsPacketTest {
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private MinecraftVersion savedVersion;
  private Killaura check;

  @BeforeEach
  void setUp() throws Exception {
    savedVersion = (MinecraftVersion) field(MinecraftVersion.class, "currentVersion").get(null);
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    // The constructor normally loads the classic check settings from the Bukkit plugin.
    check = (Killaura) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(Killaura.class, Object.class.getConstructor()).newInstance();
    field(Killaura.class, "classicViolationLevelMap").set(check, Map.of());
  }

  @AfterEach
  void tearDown() throws Exception {
    linker.disable();
    field(MinecraftVersion.class, "currentVersion").set(null, savedVersion);
  }

  @Test
  void separatesInteractionsFromAttacksAndSamplesPlayerLookPackets() throws Exception {
    var noSwing = new NoSwingHeuristic(check);
    var pre = new PreAttackHeuristic(check);
    var required = new AttackRequiredHeuristic(check);
    var snap = new RotationSnapHeuristic(check);
    var order = new PacketOrderSwingHeuristic(check);
    List.of(noSwing, pre, required, snap, order).forEach(linker::linkSubscriptionsIn);
    for (int protocol : new int[]{47, 776}) {
      User user = user(protocol);
      var counts = noSwing.metaOf(user);
      MutableEntityUsePacket use = WirePackets.createPlayPacket(USE_ENTITY, protocol);
      if (protocol == 47) use.setAction(EntityUseAction.INTERACT);
      receive(user, USE_ENTITY, use, false);
      assertEquals(0, counts.attacksThisTick);
      assertFalse(pre.metaOf(user).didAttack);
      assertFalse(required.metaOf(user).didAttack);

      Client attackType = protocol == 47 ? USE_ENTITY : ATTACK_ENTITY;
      var attack = (Packet & MutableEntityInteraction) WirePackets.createPlayPacket(attackType, protocol);
      attack.setAction(EntityUseAction.ATTACK);
      assertEquals(0, counts.attacksThisTick);
      assertEquals(0, counts.swingsThisTick);
      receive(user, ARM_ANIMATION);
      receive(user, attackType, attack, true);
      assertEquals(1, counts.attacksThisTick);
      assertEquals(1, counts.swingsThisTick);
      var swingTick = field(order.metaOf(user).getClass(), "swingTick");
      assertTrue(swingTick.getBoolean(order.metaOf(user)));
      assertTrue(pre.metaOf(user).didAttack && pre.metaOf(user).didSwing);
      assertTrue(required.metaOf(user).didAttack && required.metaOf(user).didSwing);
      assertTrue(field(snap.metaOf(user).getClass(), "lastAttack").getLong(snap.metaOf(user)) > 0);

      receive(user, POSITION);
      receive(user, LOOK);
      receive(user, POSITION_LOOK);
      if (protocol == 776) {
        receive(user, VEHICLE_MOVE);
        assertEquals(1, counts.attacksThisTick);
        assertTrue(swingTick.getBoolean(order.metaOf(user)));
        receive(user, CLIENT_TICK_END);
      }
      assertFalse(swingTick.getBoolean(order.metaOf(user)));
      assertEquals(0, counts.attacksThisTick);
      assertEquals(0, counts.swingsThisTick);
      assertEquals(2, field(snap.metaOf(user).getClass(), "rotationPacketCounter").getInt(snap.metaOf(user)));
    }
  }

  @Test
  void onlyTheSwingImmediatelyFollowingAPlacementIsExcludedFromCombatSnaps() throws Exception {
    linker.linkSubscriptionsIn(new RotationSnapHeuristic(check));
    for (int protocol : new int[]{47, 774, 777}) {
      for (boolean consecutive : new boolean[]{true, false}) {
        User user = user(protocol);
        MutableUseItemOnPacket place = WirePackets.createPlayPacket(USE_ITEM_ON, protocol);
        place.setHand(PlayerHand.MAIN_HAND);
        place.setBlockPosition(new BlockPosition(0, 63, 0));
        place.setDirection(Direction.UP);
        Client type = protocol == 777 ? PUNCH : ARM_ANIMATION;
        Packet swing = WirePackets.createPlayPacket(type, protocol);
        withReportCounter(reports -> {
          for (int yaw = 1; yaw <= 12; yaw++) {
            sendTurn(user, yaw, 0);
          }
          for (int i = 0; i < 4; i++) {
            long number = i * 6L + 1;
            PacketEventBus.dispatch(new PacketReceiveEvent(user, place, false, number));
            PacketEventBus.dispatch(new PacketReceiveEvent(user, swing, false, number + (consecutive ? 1 : 2)));
            float yaw = i % 2 == 0 ? 192 : 12;
            sendTurn(user, yaw, 0);
            sendTurn(user, yaw + 0.6f, 0);
          }
          assertEquals(consecutive && protocol != 777 ? 0 : 2, reports.get(), "protocol " + protocol);
          if (protocol == 774 && consecutive) {
            place.setHand(PlayerHand.OFF_HAND);
            for (int i = 0; i < 4; i++) {
              long number = 30L + i * 6L;
              PacketEventBus.dispatch(new PacketReceiveEvent(user, place, false, number));
              PacketEventBus.dispatch(new PacketReceiveEvent(user, swing, false, number + 1));
              float yaw = i % 2 == 0 ? 192 : 12;
              sendTurn(user, yaw, 0);
              sendTurn(user, yaw + 0.6f, 0);
            }
            assertEquals(2, reports.get(), "opposite hand");
          }
        });
      }
    }
  }

  @Test
  void turningBetweenBlocksWhileHoldingAttackDoesNotCountAsCombat() throws Exception {
    linker.linkSubscriptionsIn(new RotationSnapHeuristic(check));
    for (int protocol : new int[]{47, 774, 777}) {
      Client swing = protocol == 777 ? PUNCH : ARM_ANIMATION;
      Client attackType = protocol == 777 ? ATTACK_ENTITY : USE_ENTITY;
      var attack = (Packet & MutableEntityInteraction) WirePackets.createPlayPacket(attackType, protocol);
      attack.setAction(EntityUseAction.ATTACK);
      for (boolean mining : new boolean[]{true, false}) {
        User user = user(protocol);
        withReportCounter(reports -> {
          for (int yaw = 1; yaw <= 12; yaw++) {
            sendTurn(user, yaw, 0);
          }
          // Interaction sets this on START and clears it on ABORT or STOP.
          user.meta().attack().inBreakProcess = mining;
          for (int i = 0; i < 4; i++) {
            float yaw = i % 2 == 0 ? 192 : 12;
            receive(user, swing);
            sendTurn(user, yaw, 0);
            receive(user, swing);
            sendTurn(user, yaw + 0.6f, 0);
          }
          assertEquals(mining ? 0 : 2, reports.get(), "mining=" + mining + ", protocol=" + protocol);
          reports.set(0);
          for (int i = 0; i < 2; i++) {
            float yaw = i == 0 ? 192 : 12;
            receive(user, attackType, attack, false);
            receive(user, swing);
            sendTurn(user, yaw, 0);
            sendTurn(user, yaw + 0.6f, 0);
          }
          assertEquals(1, reports.get(), "entity attack on protocol " + protocol);
        });
      }
    }
  }

  @Test
  void turningIntoADiagonalStepRequiresPlacementForAScaffoldReport() throws Exception {
    linker.linkSubscriptionsIn(new RotationSnapHeuristic(check));
    for (int ticksSincePlacement : new int[]{100, 20, 19, 0}) {
      User user = user(774);
      var movement = user.meta().movement();
      movement.keyForward = 1;
      withReportCounter(reports -> {
        for (int yaw = 1; yaw <= 12; yaw++) sendTurn(user, yaw, 0);
        sendTurn(user, 12, 1);
        sendTurn(user, 12, 2);
        // A 30.3 degree turn while adding strafe, followed by a 2.25 degree adjustment.
        movement.keyStrafe = 1;
        sendTurn(user, 42.3f, 2);
        movement.setPast(BLOCK_PLACEMENT, ticksSincePlacement);
        sendTurn(user, 44.55f, 2);
        assertEquals(ticksSincePlacement < 20 ? 1 : 0, reports.get(), "placement age " + ticksSincePlacement);
      });
    }
  }

  private static void sendTurn(User user, float yaw, float pitch) {
    var movement = user.meta().movement();
    movement.setLastRotation(movement.rotation());
    movement.setRotation(yaw, pitch);
    movement.lastPositionZ = movement.positionZ;
    movement.positionZ += 0.2;
    MutablePlayerPositionLookPacket move = WirePackets.createPlayPacket(POSITION_LOOK, user.protocolVersion());
    move.setPosition(movement.position());
    move.setRotation(movement.rotation());
    move.setOnGround(true);
    receive(user, POSITION_LOOK, move, false);
    if (user.meta().protocol().sendsClientTickEnd()) {
      receive(user, CLIENT_TICK_END);
    }
  }

  @Test
  void spectatorCameraSelectionDoesNotRequireASwing() throws Exception {
    linker.linkSubscriptionsIn(new NoSwingHeuristic(check));
    User user = user(774);
    var abilities = user.meta().abilities();
    MutableEntityUsePacket attack = WirePackets.createPlayPacket(USE_ENTITY, 774);
    attack.setAction(EntityUseAction.ATTACK);
    withReportCounter(reports -> {
      abilities.setGameMode(GameMode.SURVIVAL);
      abilities.setPendingGameMode(GameMode.SPECTATOR);
      receive(user, USE_ENTITY, attack, false);
      receive(user, CLIENT_TICK_END);
      assertEquals(0, reports.get());
      abilities.setGameMode(GameMode.SPECTATOR);
      abilities.setPendingGameMode(GameMode.SURVIVAL);
      receive(user, USE_ENTITY, attack, false);
      abilities.setGameMode(GameMode.SURVIVAL);
      receive(user, CLIENT_TICK_END);
      assertEquals(0, reports.get());
      receive(user, USE_ENTITY, attack, false);
      receive(user, CLIENT_TICK_END);
      assertEquals(1, reports.get());
    });
  }

  @Test
  void checksAnOlderClientsAttackForASwingOnANewerServer() throws Exception {
    linker.linkSubscriptionsIn(new NoSwingHeuristic(check));
    User user = user(47);
    MutableEntityUsePacket attack = WirePackets.createPlayPacket(USE_ENTITY, 47);
    attack.setAction(EntityUseAction.ATTACK);
    withReportCounter(reports -> {
      receive(user, ARM_ANIMATION);
      receive(user, USE_ENTITY, attack, false);
      receive(user, FLYING);
      assertEquals(0, reports.get());
      receive(user, USE_ENTITY, attack, false);
      receive(user, FLYING);
      assertEquals(1, reports.get());
    });
  }

  @Test
  void attackRequiredUsesLegacyMovementOrExplicitClientTickEnd() throws Exception {
    var pre = new PreAttackHeuristic(check);
    var required = new AttackRequiredHeuristic(check);
    linker.linkSubscriptionsIn(pre);
    linker.linkSubscriptionsIn(required);
    for (int protocol : new int[]{47, 316, 767, 768, 774, 776, 777}) {
      User user = user(protocol);
      UserRepository.manuallyRegisterUser(user.player(), user);
      try {
        var target = trackTarget(user, 3);
        target.ticksAlive = 200;
        target.clientSynchronized = true;
        double y = user.meta().movement().lastPositionY;
        target.setShiftedPositionY(y);
        target.setPosition(5, y, 2);
        var attack = user.meta().attack();
        field(attack.getClass(), "lastAttackedEntity").set(attack, target);
        attack.setLastReach(2);
        var preMeta = pre.metaOf(user);
        var requiredMeta = required.metaOf(user);
        preMeta.ticksSinceFishingRodItemSwitch = requiredMeta.ticksSinceFishingRodItemSwitch = 5;
        setHotbarItem(user, 0, "stone");
        Client swing = protocol < 777 ? ARM_ANIMATION : PUNCH;
        Client tick = protocol < 768 ? FLYING : CLIENT_TICK_END;

        receive(user, swing);
        receive(user, tick);
        assertEquals(0, preMeta.preAttacks);
        assertEquals(0, requiredMeta.lastFlag);

        target.setPosition(0, y, 2);
        receive(user, swing);
        if (protocol >= 768) {
          receive(user, LOOK);
          receive(user, POSITION);
          assertEquals(0, requiredMeta.lastFlag);
          assertTrue(requiredMeta.didSwing);
        }
        receive(user, tick);
        assertEquals(1, preMeta.preAttacks);
        assertEquals(protocol == 47 || protocol >= 768, requiredMeta.lastFlag > 0, "client " + protocol);
        if (protocol >= 768) {
          requiredMeta.lastFlag = 0;
          receive(user, tick);
          assertEquals(0, requiredMeta.lastFlag, "Idle tick must not repeat a swing");

          Client attackType = protocol < 775 ? USE_ENTITY : ATTACK_ENTITY;
          var hit = (Packet & MutableEntityInteraction) WirePackets.createPlayPacket(attackType, protocol);
          hit.setAction(EntityUseAction.ATTACK);
          hit.setEntityId(target.entityId());
          receive(user, attackType, hit, false);
          receive(user, swing);
          receive(user, tick);
          assertEquals(0, requiredMeta.lastFlag, "Attack and swing in the same tick");

          receive(user, USE_ITEM);
          receive(user, swing);
          receive(user, tick);
          assertEquals(0, requiredMeta.lastFlag, "Item use swing");
          if (protocol < 777) {
            MutableArmAnimationPacket offhand = WirePackets.createPlayPacket(ARM_ANIMATION, protocol);
            offhand.setHand(PlayerHand.OFF_HAND);
            receive(user, ARM_ANIMATION, offhand, false);
            receive(user, tick);
            assertEquals(0, requiredMeta.lastFlag, "Off-hand swing");
          }
          if (protocol >= 774) {
            dig(user, PlayerDigAction.STAB, false);
            receive(user, swing);
            receive(user, tick);
            assertEquals(0, requiredMeta.lastFlag, "Spear stab");
            setHotbarItem(user, 0, "iron_spear");
            receive(user, swing);
            setHotbarItem(user, 0, "stone");
            receive(user, tick);
            assertEquals(0, requiredMeta.lastFlag, "Item range at the time of the swing");
          }
          target.setPosition(5, y, 2);
          receive(user, swing);
          target.setPosition(0, y, 2);
          receive(user, tick);
          assertEquals(0, requiredMeta.lastFlag, "Target moved under the cursor after the swing");
        }
      } finally {
        UserRepository.unregisterUser(user.player());
      }
    }
  }

  @Test
  void accuracyChecksCountSwingsAndAttacksOnAnEstablishedMovingTarget() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_2);
    var corner = new AccuracyHitboxCornerHeuristic(check);
    var longTerm = new AccuracyLongTermHeuristic(check);
    linker.linkSubscriptionsIn(corner);
    linker.linkSubscriptionsIn(longTerm);
    for (int protocol : new int[]{47, 776}) {
      User user = user(protocol);
      var attack = user.meta().attack();
      var meta = corner.metaOf(user);
      var longTermMeta = longTerm.metaOf(user);
      var target = trackTarget(user, 3);
      var nextTarget = trackTarget(user, 4);
      target.ticksAlive = nextTarget.ticksAlive = 200;
      field(attack.getClass(), "lastAttackedEntity").set(attack, target);
      Client type = protocol == 47 ? USE_ENTITY : ATTACK_ENTITY;
      var hit = (Packet & MutableEntityInteraction) WirePackets.createPlayPacket(type, protocol);
      hit.setAction(EntityUseAction.ATTACK);
      hit.setEntityId(target.entityId());
      receive(user, ARM_ANIMATION);
      assertEquals(0, meta.swings); // No recent attack.
      assertEquals(0, longTermMeta.swings);
      receive(user, type, hit, true);
      assertEquals(1, meta.attacks); // First hit after a pause on the same target.
      assertEquals(protocol == 47 ? 0 : -1, meta.swings);
      assertEquals(1, longTermMeta.attacks);
      assertEquals(-1, longTermMeta.swings);

      field(attack.getClass(), "lastAttack").setLong(attack, System.currentTimeMillis());
      receive(user, ARM_ANIMATION);
      assertEquals(protocol == 47 ? 1 : 0, meta.swings);
      assertEquals(0, longTermMeta.swings);
      MutableEntityUsePacket interact = WirePackets.createPlayPacket(USE_ENTITY, protocol);
      if (protocol == 47) interact.setAction(EntityUseAction.INTERACT);
      interact.setEntityId(target.entityId());
      receive(user, USE_ENTITY, interact, false);
      hit.setEntityId(nextTarget.entityId());
      receive(user, type, hit, false);
      hit.setEntityId(target.entityId());
      target.position.newPosX = target.position.posX;
      receive(user, type, hit, false);
      receive(user, ARM_ANIMATION);
      assertEquals(1, meta.attacks);
      assertEquals(protocol == 47 ? 1 : 0, meta.swings);
      assertEquals(1, longTermMeta.attacks);
      assertEquals(0, longTermMeta.swings);
    }
  }

  @Test
  void longTermStartsSamplingAtTwoHundredTargetTicks() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_2);
    var longTerm = new AccuracyLongTermHeuristic(check);
    linker.linkSubscriptionsIn(longTerm);
    User user = user(776);
    var meta = longTerm.metaOf(user);
    var attack = user.meta().attack();
    var target = trackTarget(user, 3);
    MutableAttackEntityPacket hit = WirePackets.createPlayPacket(ATTACK_ENTITY, 776);
    hit.setEntityId(target.entityId());
    target.ticksAlive = 199;
    field(attack.getClass(), "lastAttack").setLong(attack, System.currentTimeMillis());
    receive(user, ARM_ANIMATION);
    assertEquals(0, meta.swings);
    field(attack.getClass(), "lastAttackedEntity").set(attack, target);
    receive(user, ARM_ANIMATION);
    receive(user, ATTACK_ENTITY, hit, false);
    assertEquals(0, meta.attacks);
    assertEquals(0, meta.swings);
    target.ticksAlive++;
    var lastSwitch = field(attack.getClass(), "lastEntitySwitch");
    lastSwitch.setLong(attack, System.currentTimeMillis());
    receive(user, ATTACK_ENTITY, hit, false);
    assertEquals(0, meta.attacks);
    lastSwitch.setLong(attack, 0);
    receive(user, ATTACK_ENTITY, hit, false);
    assertEquals(1, meta.attacks);
    receive(user, ARM_ANIMATION);
    assertEquals(0, meta.swings);
  }

  @Test
  void longTermPairsTheAttackWithItsFollowingPunchOn263() throws Exception {
    var longTerm = new AccuracyLongTermHeuristic(check);
    linker.linkSubscriptionsIn(longTerm);
    User user = user(777);
    var target = trackTarget(user, 3);
    target.ticksAlive = 200;
    var attack = user.meta().attack();
    field(attack.getClass(), "lastAttackedEntity").set(attack, target);
    MutableAttackEntityPacket hit = WirePackets.createPlayPacket(ATTACK_ENTITY, 777);
    hit.setEntityId(target.entityId());
    receive(user, ATTACK_ENTITY, hit, false);
    assertEquals(1, longTerm.metaOf(user).attacks);
    assertEquals(-1, longTerm.metaOf(user).swings);
    field(attack.getClass(), "lastAttack").setLong(attack, System.currentTimeMillis());
    receive(user, PUNCH);
    assertEquals(0, longTerm.metaOf(user).swings);
  }

  @Test
  void longTermCountsMissesBetweenCooledDownHits() throws Exception {
    var longTerm = new AccuracyLongTermHeuristic(check);
    linker.linkSubscriptionsIn(longTerm);
    for (int protocol : new int[]{774, 777}) {
      User user = user(protocol);
      var target = trackTarget(user, 3);
      target.ticksAlive = 200;
      var attack = user.meta().attack();
      field(attack.getClass(), "lastAttackedEntity").set(attack, target);
      var lastAttack = field(attack.getClass(), "lastAttack");
      Client type = protocol == 774 ? USE_ENTITY : ATTACK_ENTITY;
      Client swing = protocol == 774 ? ARM_ANIMATION : PUNCH;
      var hit = (Packet & MutableEntityInteraction) WirePackets.createPlayPacket(type, protocol);
      hit.setAction(EntityUseAction.ATTACK);
      hit.setEntityId(target.entityId());
      var meta = longTerm.metaOf(user);
      for (int[] missDelays : List.of(
        new int[]{250, 250, 250},
        new int[]{250, 650, 950, 650, 950, 650, 950, 650, 950},
        new int[]{250, 250},
        new int[0]
      )) {
        for (int i = 0; i < 80; i++) {
          lastAttack.setLong(attack, System.currentTimeMillis() - 650);
          receive(user, type, hit, false);
          lastAttack.setLong(attack, System.currentTimeMillis());
          receive(user, swing);
          receive(user, CLIENT_TICK_END);
          if (i < missDelays.length) {
            lastAttack.setLong(attack, System.currentTimeMillis() - missDelays[i]);
            receive(user, swing);
            receive(user, CLIENT_TICK_END);
          }
        }
        lastAttack.setLong(attack, System.currentTimeMillis());
        withReportCounter(reports -> {
          receive(user, type, hit, false);
          receive(user, swing);
          receive(user, CLIENT_TICK_END);
          assertEquals(missDelays.length < 3 ? 1 : 0, reports.get(), "misses in 81 attacks: " + missDelays.length);
        });
        assertEquals(0, meta.attacks);
        assertEquals(0, meta.swings);
      }
    }
  }

  @Test
  void longTermScoresAndResetsOnTheEightyFirstAttack() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_2);
    var longTerm = new AccuracyLongTermHeuristic(check);
    linker.linkSubscriptionsIn(longTerm);
    User user = user(47);
    var meta = longTerm.metaOf(user);
    var target = trackTarget(user, 3);
    target.ticksAlive = 200;
    field(user.meta().attack().getClass(), "lastAttackedEntity").set(user.meta().attack(), target);
    MutableEntityUsePacket hit = WirePackets.createPlayPacket(USE_ENTITY, 47);
    hit.setAction(EntityUseAction.ATTACK);
    hit.setEntityId(target.entityId());

    withReportCounter(reports -> {
      for (int misses : new int[]{-1, 0, 2, 3}) {
        int before = reports.get();
        meta.attacks = 79;
        meta.swings = misses + 2;
        receive(user, USE_ENTITY, hit, false);
        assertEquals(80, meta.attacks);
        assertEquals(before, reports.get());
        receive(user, USE_ENTITY, hit, false);
        assertEquals(before + (misses == 0 || misses == 2 ? 1 : 0), reports.get());
        assertEquals(0, meta.attacks);
        assertEquals(0, meta.swings);
      }
    });
  }

  @SuppressWarnings("unchecked")
  private static void withReportCounter(Consumer<AtomicInteger> assertions) throws ReflectiveOperationException {
    // The real violation processor looks up the player once per report and exits when the player is offline.
    var reports = new AtomicInteger();
    var offlineServer = Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class}, (proxy, method, args) -> {
      if (method.getName().equals("getPlayer")) reports.incrementAndGet();
      return null;
    });
    var server = field(Bukkit.class, "server");
    var savedServer = server.get(null);
    var pool = field(Modules.class, "pool").get(null);
    var modules = (Map<Class<?>, Object>) field(pool.getClass(), "moduleClassMappings").get(pool);
    var savedProcessor = modules.put(ViolationProcessor.class, new ViolationProcessor());
    try {
      server.set(null, offlineServer);
      assertions.accept(reports);
    } finally {
      server.set(null, savedServer);
      if (savedProcessor == null) modules.remove(ViolationProcessor.class);
      else modules.put(ViolationProcessor.class, savedProcessor);
    }
  }

  @Test
  void legacySwingsAfterPausesCannotEraseMissesFromEarlierAttacks() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_2);
    var corner = new AccuracyHitboxCornerHeuristic(check);
    linker.linkSubscriptionsIn(corner);
    for (boolean miss : new boolean[]{true, false}) {
      User user = user(47);
      var target = trackTarget(user, 3);
      target.position.posZ = 2;
      var attack = user.meta().attack();
      attack.setLastReach(2);
      field(attack.getClass(), "lastAttackedEntity").set(attack, target);
      var lastAttack = field(attack.getClass(), "lastAttack");
      MutableEntityUsePacket hit = WirePackets.createPlayPacket(USE_ENTITY, 47);
      hit.setAction(EntityUseAction.ATTACK);
      hit.setEntityId(target.entityId());
      MutablePlayerLookPacket look = WirePackets.createPlayPacket(LOOK, 47);
      var movement = user.meta().movement();
      for (int i = 0; i < 21; i++) {
        // 1.8 swings before attacking. Pause after every third hit, beyond the miss cooldown.
        lastAttack.setLong(attack, System.currentTimeMillis() - (i % 3 == 0 ? 800 : 200));
        receive(user, ARM_ANIMATION);
        receive(user, USE_ENTITY, hit, false);
        movement.setLastRotation(new Rotation(0, 0));
        look.setRotation(new Rotation(15, 0));
        lastAttack.setLong(attack, System.currentTimeMillis());
        receive(user, LOOK, look, false);
        if (miss && i % 3 == 2) {
          lastAttack.setLong(attack, System.currentTimeMillis() - 150);
          receive(user, ARM_ANIMATION);
        }
      }
      assertEquals(21, corner.metaOf(user).attacks);
      assertEquals(miss ? 7 : 0, corner.metaOf(user).swings);
      assertEquals(21, corner.metaOf(user).yawSpeedList.size());
      withReportCounter(reports -> {
        receive(user, LOOK, look, false);
        assertEquals(miss ? 0 : 1, reports.get());
      });
    }
  }

  @Test
  void modernCooldownMissesAreCountedAcrossSwordAndAxeIntervals() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_2);
    var corner = new AccuracyHitboxCornerHeuristic(check);
    linker.linkSubscriptionsIn(corner);
    for (boolean miss : new boolean[]{true, false}) {
      User user = user(774);
      var target = trackTarget(user, 3);
      target.position.posZ = 2;
      var attack = user.meta().attack();
      attack.setLastReach(2);
      field(attack.getClass(), "lastAttackedEntity").set(attack, target);
      var lastAttack = field(attack.getClass(), "lastAttack");
      MutableEntityUsePacket hit = WirePackets.createPlayPacket(USE_ENTITY, 774);
      hit.setAction(EntityUseAction.ATTACK);
      hit.setEntityId(target.entityId());
      MutablePlayerLookPacket look = WirePackets.createPlayPacket(LOOK, 774);
      var movement = user.meta().movement();
      for (int i = 0; i < 21; i++) {
        // 1.9+ clients attack first, then send the matching swing, spaced by weapon cooldown (> 500 ms).
        lastAttack.setLong(attack, System.currentTimeMillis() - 650);
        receive(user, USE_ENTITY, hit, false);
        lastAttack.setLong(attack, System.currentTimeMillis());
        receive(user, ARM_ANIMATION);
        movement.setLastRotation(new Rotation(0, 0));
        look.setRotation(new Rotation(15, 0));
        receive(user, LOOK, look, false);
        receive(user, CLIENT_TICK_END);
        if (miss && i % 10 == 9) {
          // Missed swing after a normal 650 ms sword / 950 ms axe cooldown.
          lastAttack.setLong(attack, System.currentTimeMillis() - (i == 9 ? 650 : 950));
          receive(user, ARM_ANIMATION);
        }
      }
      assertEquals(21, corner.metaOf(user).attacks);
      assertEquals(miss ? 2 : 0, corner.metaOf(user).swings);
      assertEquals(21, corner.metaOf(user).yawSpeedList.size());
      lastAttack.setLong(attack, System.currentTimeMillis());
      withReportCounter(reports -> {
        receive(user, LOOK, look, false);
        assertEquals(miss ? 0 : 1, reports.get());
      });
    }
  }

  @Test
  void aTurnAfterTheAttackTickDoesNotCountAsAnotherAimedHit() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_2);
    var corner = new AccuracyHitboxCornerHeuristic(check);
    linker.linkSubscriptionsIn(corner);
    User user = user(774);
    var target = trackTarget(user, 3);
    target.position.posZ = 2;
    var attack = user.meta().attack();
    field(attack.getClass(), "lastAttackedEntity").set(attack, target);
    attack.setLastReach(2);
    var lastAttack = field(attack.getClass(), "lastAttack");
    MutableEntityUsePacket hit = WirePackets.createPlayPacket(USE_ENTITY, 774);
    hit.setAction(EntityUseAction.ATTACK);
    hit.setEntityId(target.entityId());
    MutablePlayerLookPacket look = WirePackets.createPlayPacket(LOOK, 774);
    var movement = user.meta().movement();
    withReportCounter(reports -> {
      for (int i = 0; i < 21; i++) {
        // Turn onto the target, look away one client tick later, then line up the next hit.
        receive(user, USE_ENTITY, hit, false);
        assertDoesNotThrow(() -> lastAttack.setLong(attack, System.currentTimeMillis()));
        receive(user, ARM_ANIMATION);
        movement.setLastRotation(new Rotation(-6, 0));
        look.setRotation(new Rotation(0, 0));
        receive(user, LOOK, look, false);
        assertEquals(i + 1, corner.metaOf(user).yawSpeedList.size());
        receive(user, CLIENT_TICK_END);
        movement.setLastRotation(new Rotation(0, 0));
        look.setRotation(new Rotation(24, 0));
        assertDoesNotThrow(() -> lastAttack.setLong(attack, System.currentTimeMillis() - 50));
        receive(user, LOOK, look, false);
        receive(user, CLIENT_TICK_END);
        movement.setLastRotation(new Rotation(24, 0));
        look.setRotation(new Rotation(-6, 0));
        assertDoesNotThrow(() -> lastAttack.setLong(attack, System.currentTimeMillis() - 500));
        receive(user, LOOK, look, false);
        receive(user, CLIENT_TICK_END);
      }
      assertEquals(0, reports.get());
    });
    assertTrue(corner.metaOf(user).yawSpeedList.isEmpty());
  }

  @Test
  void sidesteppingAfterAnAttackDoesNotMoveTheAimOrigin() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_2);
    var corner = new AccuracyHitboxCornerHeuristic(check);
    linker.linkSubscriptionsIn(corner);
    User user = user(774);
    var target = trackTarget(user, 3);
    target.position.posZ = 2;
    var attack = user.meta().attack();
    field(attack.getClass(), "lastAttackedEntity").set(attack, target);
    attack.setLastReach(2);
    var lastAttack = field(attack.getClass(), "lastAttack");
    MutableEntityUsePacket hit = WirePackets.createPlayPacket(USE_ENTITY, 774);
    hit.setAction(EntityUseAction.ATTACK);
    hit.setEntityId(target.entityId());
    MutablePlayerPositionLookPacket step = WirePackets.createPlayPacket(POSITION_LOOK, 774);
    var movement = user.meta().movement();
    withReportCounter(reports -> {
      for (float yaw : new float[]{8.7f, 12.0f}) {
        for (int i = 0; i < 21; i++) {
          movement.positionX = movement.positionZ = 0;
          movement.setLastRotation(new Rotation(yaw - 8.7f, 0));
          receive(user, USE_ENTITY, hit, false);
          assertDoesNotThrow(() -> lastAttack.setLong(attack, System.currentTimeMillis()));
          receive(user, ARM_ANIMATION);
          step.setPosition(new Position(-0.097, 0, 0));
          step.setRotation(new Rotation(yaw, 0));
          receive(user, POSITION_LOOK, step, false);
          receive(user, CLIENT_TICK_END);
        }
        assertEquals(21, corner.metaOf(user).attacks);
        assertEquals(21, corner.metaOf(user).yawSpeedList.size());
        receive(user, LOOK);
        receive(user, CLIENT_TICK_END);
        assertEquals(yaw == 8.7f ? 0 : 1, reports.get());
      }
    });
  }

  @Test
  void hitboxCornerSamplesTheIncomingLookFromTheAttackPositionOnce() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_2);
    var corner = new AccuracyHitboxCornerHeuristic(check);
    linker.linkSubscriptionsIn(corner);
    User user = user(768);
    var attack = user.meta().attack();
    var movement = user.meta().movement();
    var meta = corner.metaOf(user);
    var target = trackTarget(user, 3);
    target.position.posZ = 10;
    field(attack.getClass(), "lastAttackedEntity").set(attack, target);
    attack.setLastReach(2);
    movement.positionX = movement.positionZ = 0;
    movement.setRotation(10, 5);

    MutablePlayerLookPacket look = WirePackets.createPlayPacket(LOOK, 768);
    look.setRotation(new Rotation(40, 15));
    MutablePlayerPositionLookPacket moveLook = WirePackets.createPlayPacket(POSITION_LOOK, 768);
    moveLook.setPosition(new Position(10, 0, 10));
    moveLook.setRotation(new Rotation(65, 15));
    var lookEvent = decodedEvent(user, LOOK, look, true);
    var moveLookEvent = decodedEvent(user, POSITION_LOOK, moveLook, false);
    MutableEntityUsePacket hit = WirePackets.createPlayPacket(USE_ENTITY, 768);
    hit.setAction(EntityUseAction.ATTACK);
    hit.setEntityId(target.entityId());
    receive(user, USE_ENTITY, hit, false);
    var lastAttack = field(attack.getClass(), "lastAttack");
    lastAttack.setLong(attack, System.currentTimeMillis());
    PacketEventBus.dispatch(lookEvent);
    assertFalse(lookEvent.dirty());
    assertTrue(meta.yawSpeedList.isEmpty());
    movement.setLastRotation(movement.rotation());
    movement.setRotation(40, 15);
    receive(user, LOOK, look, false);
    receive(user, CLIENT_TICK_END);
    receive(user, USE_ENTITY, hit, false);
    movement.setLastRotation(movement.rotation());
    movement.setRotation(65, 15);
    // Both packets still belong to the same tick when delivery takes longer than 60 ms.
    lastAttack.setLong(attack, System.currentTimeMillis() - 120);
    PacketEventBus.dispatch(moveLookEvent);
    assertFalse(moveLookEvent.dirty());
    assertEquals(List.of(40f, 25f), meta.yawSpeedList);
    assertEquals(List.of(40f, 65f), meta.distanceToPerfectYawList);

    receive(user, VEHICLE_MOVE);
    receive(user, FLYING);
    receive(user, POSITION);
    receive(user, CLIENT_TICK_END);
    lastAttack.setLong(attack, 0);
    receive(user, POSITION_LOOK, moveLook, false);
    assertEquals(2, meta.distanceToPerfectYawList.size());
  }

  private static Entity trackTarget(User user, int id) {
    var type = new EntityTypeData("player", HitboxSize.of(0.6f, 1.8f), 0, true, 0);
    var entity = new Entity(id, type, true);
    entity.position.newPosX = 1;
    user.meta().connection().enterEntity(entity);
    return entity;
  }

  @Test
  void attackHeuristicsIgnoreRejectedSwitchesAndKnownEmptySlots() {
    var pre = new PreAttackHeuristic(check);
    var required = new AttackRequiredHeuristic(check);
    linker.linkSubscriptionsIn(pre);
    linker.linkSubscriptionsIn(required);
    for (int protocol : new int[]{47, 776}) {
      User user = user(protocol);
      setHotbarItem(user, 0, null);
      setHotbarItem(user, 8, "stone");
      var preMeta = pre.metaOf(user);
      var requiredMeta = required.metaOf(user);
      preMeta.ticksSinceFishingRodItemSwitch = requiredMeta.ticksSinceFishingRodItemSwitch = 7;
      MutableHeldItemSlotInPacket slot = WirePackets.createPlayPacket(HELD_ITEM_SLOT_IN, protocol);
      for (int index : new int[]{0, 9, -1}) {
        slot.setSlot(index);
        PacketEventBus.dispatch(decodedEvent(user, HELD_ITEM_SLOT_IN, slot, false));
      }
      slot.setSlot(8);
      PacketEventBus.dispatch(decodedEvent(user, HELD_ITEM_SLOT_IN, slot, true));
      assertEquals(7, preMeta.ticksSinceFishingRodItemSwitch);
      assertEquals(7, requiredMeta.ticksSinceFishingRodItemSwitch);
      PacketEventBus.dispatch(decodedEvent(user, HELD_ITEM_SLOT_IN, slot, false));
      assertEquals(0, preMeta.ticksSinceFishingRodItemSwitch);
      assertEquals(0, requiredMeta.ticksSinceFishingRodItemSwitch);
      preMeta.ticksSinceFishingRodItemSwitch = requiredMeta.ticksSinceFishingRodItemSwitch = 7;
      slot.setSlot(1);
      PacketEventBus.dispatch(decodedEvent(user, HELD_ITEM_SLOT_IN, slot, false));
      assertEquals(0, preMeta.ticksSinceFishingRodItemSwitch);
      assertEquals(0, requiredMeta.ticksSinceFishingRodItemSwitch);
    }
  }

  @Test
  void civbreakConsumesOneAcceptedStartPerStopOnClientsBefore114() throws Exception {
    field(Check.class, "enabled").setBoolean(check, true);
    linker.linkSubscriptionsIn(new CivbreakHeuristic(check));
    User legacy = user(404);
    dig(legacy, PlayerDigAction.START_DESTROY_BLOCK, true);
    assertTrue(dig(legacy, PlayerDigAction.STOP_DESTROY_BLOCK, false).isCancelled());
    assertTrue(dig(legacy, PlayerDigAction.STOP_DESTROY_BLOCK, false).isCancelled());

    dig(legacy, PlayerDigAction.START_DESTROY_BLOCK, false);
    dig(legacy, PlayerDigAction.DROP_ITEM, false);
    assertFalse(dig(legacy, PlayerDigAction.STOP_DESTROY_BLOCK, false).isCancelled());
    assertTrue(dig(legacy, PlayerDigAction.STOP_DESTROY_BLOCK, false).isCancelled());

    dig(legacy, PlayerDigAction.START_DESTROY_BLOCK, false);
    assertTrue(dig(legacy, PlayerDigAction.STOP_DESTROY_BLOCK, true).isCancelled());
    assertTrue(dig(legacy, PlayerDigAction.STOP_DESTROY_BLOCK, false).isCancelled());
    User modern = user(477);
    assertFalse(dig(modern, PlayerDigAction.STOP_DESTROY_BLOCK, false).isCancelled());
  }

  private static PacketReceiveEvent dig(User user, PlayerDigAction action, boolean cancelled) {
    return dig(user, action, BlockPosition.ORIGIN, cancelled);
  }

  private static PacketReceiveEvent dig(User user, PlayerDigAction action, BlockPosition position, boolean cancelled) {
    MutableBlockDigPacket packet = WirePackets.createPlayPacket(BLOCK_DIG, user.protocolVersion());
    packet.setAction(action);
    packet.setBlockPosition(position);
    var event = decodedEvent(user, BLOCK_DIG, packet, cancelled);
    PacketEventBus.dispatch(event);
    return event;
  }

  @Test
  void legacyBlockingFollowsTheClientProtocolAcrossServerVersions() {
    var blocking = new BlockingHeuristic(check);
    linker.linkSubscriptionsIn(blocking);
    for (MinecraftVersion server : List.of(MinecraftVersions.VER1_8_0, MinecraftVersions.VER26_3)) {
      MinecraftVersion.setCurrent(server);
      for (int protocol : new int[]{47, 107}) {
        User user = user(protocol);
        receive(user, FLYING);
        dig(user, PlayerDigAction.RELEASE_USE_ITEM, false);
        assertEquals(protocol == 47, blocking.metaOf(user).releasedItemAfterClientTick,
          () -> "client " + protocol + ", server " + server);
      }
    }
  }

  @Test
  void sameTickLegacySwordReleasePassesThroughAndPreventsImmediateReuse() throws Exception {
    linker.linkSubscriptionsIn(new BlockingHeuristic(check));
    linker.linkSubscriptionsIn(new PlayerHandTracker());
    for (MinecraftVersion server : List.of(MinecraftVersions.VER1_8_0, MinecraftVersions.VER26_3)) {
      MinecraftVersion.setCurrent(server);
      User user = user(47);
      setHotbarItem(user, 0, "diamond_sword");
      receive(user, FLYING);
      receive(user, USE_ITEM_ON, legacyPlacement(255, 276), false);
      assertTrue(user.meta().inventory().handActive());

      withReportCounter(reports -> {
        assertFalse(dig(user, PlayerDigAction.RELEASE_USE_ITEM, false).isCancelled());
        assertEquals(1, reports.get());
      });
      assertFalse(user.meta().inventory().handActive());
      var retry = new PacketReceiveEvent(user, legacyPlacement(255, 276), false);
      PacketEventBus.dispatch(retry);
      assertTrue(retry.isCancelled());
      assertFalse(user.meta().inventory().handActive());
    }
  }

  @Test
  void legacyBlockingUsesTheItemAndFaceFromThePlacementPacket() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    var blocking = new BlockingHeuristic(check);
    linker.linkSubscriptionsIn(blocking);
    User user = user(47);
    var meta = blocking.metaOf(user);
    receive(user, FLYING);
    user.meta().movement().setPast(TELEPORT, 9);
    dig(user, PlayerDigAction.RELEASE_USE_ITEM, false);
    receive(user, USE_ITEM_ON, legacyPlacement(255, -1), false);
    assertFalse(meta.releasedItemAfterClientTick);
    assertEquals(1, meta.ticksBetweenBlockAndUnblock);
    user.meta().movement().setPast(TELEPORT, 10);
    user.meta().abilities().hasViewEntity = true;
    dig(user, PlayerDigAction.RELEASE_USE_ITEM, false);
    receive(user, USE_ITEM_ON, legacyPlacement(255, -1), false);
    assertFalse(meta.releasedItemAfterClientTick);
    assertEquals(1, meta.ticksBetweenBlockAndUnblock);
    user.meta().abilities().hasViewEntity = false;
    dig(user, PlayerDigAction.DROP_ITEM, false);
    dig(user, PlayerDigAction.RELEASE_USE_ITEM, true);
    assertFalse(meta.releasedItemAfterClientTick);

    dig(user, PlayerDigAction.RELEASE_USE_ITEM, false);
    assertTrue(meta.releasedItemAfterClientTick);
    receive(user, FLYING);
    assertFalse(meta.releasedItemAfterClientTick);
    assertEquals(1, meta.clientTicksBetweenBlockingToggle);
    meta.acaBlockingVL = 3;
    user.player().getInventory().setItem(0, new ItemStack(Material.DIAMOND_SWORD));
    receive(user, USE_ITEM_ON, legacyPlacement(255, -1), false);
    receive(user, USE_ITEM_ON, legacyPlacement(255, 1), false);
    var sword = legacyPlacement(255, 276);
    receive(user, USE_ITEM_ON, legacyPlacement(1, 276), false);
    receive(user, USE_ITEM_ON, legacyPlacement(254, 276), false);
    receive(user, USE_ITEM_ON, sword, true);
    assertEquals(0, meta.ticksBetweenBlockAndUnblock);
    assertEquals(3, meta.acaBlockingVL);
    assertTrue(meta.ventosFreundlicherBoolean);

    user.player().getInventory().setItem(0, new ItemStack(Material.STONE));
    receive(user, USE_ITEM_ON, sword, false);
    assertEquals(1, meta.acaBlockingVL);
    assertFalse(meta.ventosFreundlicherBoolean);
    assertEquals(0, meta.clientTicksBetweenBlockingToggle);
  }

  @Test
  void standaloneHotbarChangesDoNotTriggerBlockingViolations() throws Exception {
    var blocking = new BlockingHeuristic(check);
    linker.linkSubscriptionsIn(blocking);
    linker.linkSubscriptionsIn(new PlayerHandTracker());
    for (int protocol : new int[]{47, 107, 767, 768, 777}) {
      User user = user(protocol);
      user.player().getInventory().setItem(1, new ItemStack(Material.STONE) {
        @Override
        public short getDurability() {
          return 0;
        }
      });
      Client tick = protocol < 768 ? FLYING : CLIENT_TICK_END;
      withReportCounter(reports -> {
        receive(user, tick);
        selectSlot(user, 1);
        assertEquals(Material.STONE, user.meta().inventory().heldItem().getType());
        receive(user, tick);
        assertEquals(0, reports.get(), "Selecting stone on protocol " + protocol);
        selectSlot(user, 2);
        selectSlot(user, 3);
        receive(user, tick);
        assertEquals(0, reports.get(), "Two slot syncs on protocol " + protocol);
        selectSlot(user, 4);
        selectSlot(user, 5);
        if (protocol >= 768) receive(user, POSITION);
        selectSlot(user, 6);
        receive(user, tick);
        int expected = protocol == 47 || protocol >= 768 ? 1 : 0;
        assertEquals(expected, reports.get(), "Slot syncs between observable ticks on protocol " + protocol);
        receive(user, tick);
        assertEquals(expected, reports.get());
      });
    }
  }

  private static void selectSlot(User user, int index) {
    MutableHeldItemSlotInPacket slot = WirePackets.createPlayPacket(HELD_ITEM_SLOT_IN, user.protocolVersion());
    slot.setSlot(index);
    receive(user, HELD_ITEM_SLOT_IN, slot, false);
  }

  private static Packet legacyPlacement(int face, int itemId) {
    return roundTrip(SERVERBOUND, USE_ITEM_ON, 47, out -> {
      out.writeLong(-1L).writeByte(face).writeShort(itemId);
      if (itemId >= 0) out.writeByte(1).writeShort(0).writeByte(0);
      out.writeZero(3);
    });
  }

  @Test
  void toolSwitchObservesTheSlotUpdatedByTheHandTracker() {
    var tool = new ToolSwitchHeuristic(check);
    var blocking = new BlockingHeuristic(check);
    linker.linkSubscriptionsIn(tool);
    linker.linkSubscriptionsIn(blocking);
    linker.linkSubscriptionsIn(new PlayerHandTracker());
    User user = user(47);
    var meta = tool.metaOf(user);
    dig(user, PlayerDigAction.START_DESTROY_BLOCK, false);
    MutableHeldItemSlotInPacket slot = WirePackets.createPlayPacket(HELD_ITEM_SLOT_IN, 47);
    slot.setSlot(3);
    receive(user, HELD_ITEM_SLOT_IN, slot, false);
    assertEquals(3, user.meta().inventory().handSlot());
    assertEquals(3, meta.lastSlot);
    assertTrue(meta.suspiciousBreakStart);
    assertEquals(1, blocking.metaOf(user).heldItemOperations);
    slot.setSlot(4);
    receive(user, HELD_ITEM_SLOT_IN, slot, false);
    assertEquals(4, meta.lastSlot);
    assertEquals(2, blocking.metaOf(user).heldItemOperations);
  }

  @Test
  void changingFromShovelToPickaxeOnTheNextBlockCountsAsOneSelection() throws Exception {
    var tool = new ToolSwitchHeuristic(check);
    linker.linkSubscriptionsIn(tool);
    linker.linkSubscriptionsIn(new PlayerHandTracker());
    var dirt = BlockPosition.of(0, 65, 2);
    var stone = BlockPosition.of(0, 65, 3);
    withReportCounter(reports -> {
      for (int protocol : new int[]{774, 777}) {
        User user = user(protocol);
        // MiningToolChangeGameTest started with the shovel selected and mined four dirt/stone pairs.
        for (int pair = 0; pair < 4; pair++) {
          if (pair > 0) selectSlot(user, 0);
          miningTicks(user, 8);
          dig(user, PlayerDigAction.START_DESTROY_BLOCK, dirt, false);
          miningTicks(user, pair == 0 ? 2 : 7);
          dig(user, PlayerDigAction.STOP_DESTROY_BLOCK, dirt, false);
          receive(user, CLIENT_TICK_END);
          dig(user, PlayerDigAction.START_DESTROY_BLOCK, stone, false);
          selectSlot(user, 1);
          miningTicks(user, 12);
          dig(user, PlayerDigAction.STOP_DESTROY_BLOCK, stone, false);
          miningTicks(user, 8);
        }
        assertEquals(0, reports.get(), "client " + protocol);
        assertEquals(0, tool.metaOf(user).vl);
      }
    });
  }

  @Test
  void toolSwitchDiscardsAbortedAndMismatchedBreaks() {
    var tool = new ToolSwitchHeuristic(check);
    linker.linkSubscriptionsIn(tool);
    linker.linkSubscriptionsIn(new PlayerHandTracker());
    User user = user(774);
    var meta = tool.metaOf(user);
    selectSlot(user, 1);
    assertFalse(meta.suspiciousBreakStart);
    assertEquals(0, meta.vl);

    dig(user, PlayerDigAction.START_DESTROY_BLOCK, false);
    selectSlot(user, 2);
    assertTrue(meta.suspiciousBreakStart);
    dig(user, PlayerDigAction.ABORT_DESTROY_BLOCK, false);
    assertFalse(meta.suspiciousBreakStart);

    dig(user, PlayerDigAction.START_DESTROY_BLOCK, false);
    selectSlot(user, 3);
    assertTrue(meta.suspiciousBreakStart);
    dig(user, PlayerDigAction.STOP_DESTROY_BLOCK, BlockPosition.of(1, 0, 0), false);
    assertFalse(meta.suspiciousBreakStart);
    assertEquals(0, meta.vl);
  }

  private static void miningTicks(User user, int count) {
    Client tick = user.protocolVersion() < 768 ? FLYING : CLIENT_TICK_END;
    for (int i = 0; i < count; i++) receive(user, tick);
  }

  @Test
  void toolSwitchStillCountsTheSameSlotAtBothEndsOfOneBreak() throws Exception {
    var tool = new ToolSwitchHeuristic(check);
    linker.linkSubscriptionsIn(tool);
    linker.linkSubscriptionsIn(new PlayerHandTracker());
    withReportCounter(reports -> {
      for (int protocol : new int[]{47, 774, 777}) {
        User user = user(protocol);
        int before = reports.get();
        for (int i = 0; i < 4; i++) {
          miningTicks(user, 2);
          if (i > 0) selectSlot(user, 0);
          dig(user, PlayerDigAction.START_DESTROY_BLOCK, false);
          selectSlot(user, 1);
          miningTicks(user, 2);
          selectSlot(user, 2);
          dig(user, PlayerDigAction.STOP_DESTROY_BLOCK, false);
          miningTicks(user, 1);
          selectSlot(user, 1);
          assertEquals(before + (i == 3 ? 1 : 0), reports.get());
        }
      }
    });
  }

  @Test
  void digTimersAndActionCountersUseTheClientTickBoundary() {
    var tool = new ToolSwitchHeuristic(check);
    var toggle = new PacketPlayerActionToggleHeuristic(check);
    List.of(tool, toggle).forEach(linker::linkSubscriptionsIn);
    for (int protocol : new int[]{47, 768}) {
      User user = user(protocol);
      var timers = tool.metaOf(user);
      var toggles = toggle.metaOf(user);
      MutableBlockDigPacket dig = WirePackets.createPlayPacket(BLOCK_DIG, protocol);
      dig.setAction(PlayerDigAction.START_DESTROY_BLOCK);
      timers.ticksSinceLastBreak = timers.ticksSinceLastStop = 5;
      receive(user, BLOCK_DIG, dig, false);
      assertEquals(0, timers.ticksSinceLastBreak);
      assertEquals(5, timers.ticksSinceLastStop);
      dig.setAction(PlayerDigAction.STOP_DESTROY_BLOCK);
      receive(user, BLOCK_DIG, dig, false);
      MutablePlayerActionPacket action = WirePackets.createPlayPacket(ENTITY_ACTION_IN, protocol);
      action.setPlayerAction(PlayerAction.START_SPRINTING);
      receive(user, ENTITY_ACTION_IN, action, false);
      assertEquals(1, toggles.sprintTogglesInTick);
      receive(user, POSITION);
      if (protocol == 768) {
        receive(user, LOOK);
        receive(user, VEHICLE_MOVE);
        assertEquals(0, timers.ticksSinceLastBreak);
        assertEquals(1, toggles.sprintTogglesInTick);
        receive(user, CLIENT_TICK_END);
      }
      assertEquals(1, timers.ticksSinceLastBreak);
      assertEquals(1, timers.ticksSinceLastStop);
      assertEquals(0, toggles.sprintTogglesInTick);
    }
  }

  @Test
  void crossingTheTargetResetsCornerAccuracyEvenAfterFullTurns() throws Exception {
    linker.linkSubscriptionsIn(new RotationAccuracyYawHeuristic(check));
    for (float initialYaw : new float[]{0, 360, -360}) {
      User user = user(774);
      var movement = user.meta().movement();
      var attack = user.meta().attack();
      var target = trackTarget(user, 7);
      target.position.posZ = 2;
      target.position.newPosZ = 2.1;
      target.position.newPosX = 0;
      movement.setPosition(0, 0, 0);
      field(movement.getClass(), "motionZ").setDouble(movement, 0.1);
      field(attack.getClass(), "lastAttackedEntity").set(attack, target);
      field(attack.getClass(), "lastAttack").setLong(attack, System.currentTimeMillis());
      attack.setLastReach(2);
      attack.updatePerfectRotation();
      withReportCounter(reports -> {
        for (int i = 0; i < 12; i++) {
          float offset = i % 2 == 0 ? 6 : -6;
          movement.setLastRotation(new Rotation(initialYaw - offset, 0));
          movement.setRotation(initialYaw + offset, 0);
          receive(user, LOOK);
        }
        assertEquals(0, reports.get(), "alternating at " + initialYaw);
        for (int i = 0; i < 9; i++) {
          movement.setLastRotation(new Rotation(initialYaw, 0));
          movement.setRotation(initialYaw + 6, 0);
          receive(user, LOOK);
        }
        assertEquals(1, reports.get(), "same side at " + initialYaw);
      });
    }
  }

  @Test
  void exactYawKeepsSmallDifferencesAfterFullTurns() throws Exception {
    linker.linkSubscriptionsIn(new RotationExactHeuristic(check));
    User user = user(774);
    var movement = user.meta().movement();
    var attack = user.meta().attack();
    var target = trackTarget(user, 7);
    field(attack.getClass(), "lastAttackedEntity").set(attack, target);
    field(attack.getClass(), "lastAttack").setLong(attack, System.currentTimeMillis());
    movement.setPosition(0, 0, 0);

    // Nearby target positions on the relative movement grid, just off a -30 degree turn.
    for (boolean closest : new boolean[]{false, true}) {
      target.position.posX = (closest ? 3312 : 3008) / 4096.0;
      target.position.posZ = (closest ? 4837 : 5210) / 4096.0;
      target.position.newPosX = target.position.posX + 0.1;
      attack.updatePerfectRotation();
      float targetYaw = closest ? attack.perfectClosestYaw() : attack.perfectYaw();
      assertNotEquals(-30f, targetYaw);
      assertEquals(-30f, targetYaw, 0.0001f);
      withReportCounter(reports -> {
        for (float previousYaw : new float[]{0, 3600, -3600}) {
          movement.setLastRotation(new Rotation(previousYaw, 0));
          movement.setRotation(previousYaw - 200 * 0.15f, 0);
          receive(user, LOOK);
          assertEquals(0, reports.get(), "previous yaw " + previousYaw + ", closest=" + closest);
        }
      });
    }

    target.position.posX = 1.5;
    target.position.posZ = 1.5;
    target.position.newPosX = 1.6;
    attack.updatePerfectRotation();
    assertEquals(-45f, attack.perfectYaw());
    withReportCounter(reports -> {
      movement.setLastRotation(new Rotation(3600f, 0));
      movement.setRotation(3555f, 0);
      receive(user, LOOK);
      assertEquals(1, reports.get());
    });
  }

  @Test
  void exactRotationIgnoresAxisAlignedCardinalYawAndFlatPitch() throws Exception {
    var exact = new RotationExactHeuristic(check);
    linker.linkSubscriptionsIn(exact);
    User user = user(776);
    var movement = user.meta().movement();
    var attack = user.meta().attack();
    var target = trackTarget(user, 7);
    target.position.posX = 0.15;
    target.position.newPosX = 0.25;
    target.position.posY = 0.0;
    target.position.posZ = 2.5;
    field(attack.getClass(), "lastAttackedEntity").set(attack, target);
    field(attack.getClass(), "lastAttack").setLong(attack, System.currentTimeMillis());
    movement.setPosition(0.0, 0.0, 0.0);
    attack.updatePerfectRotation();
    assertEquals(0.0f, attack.perfectClosestYaw(), 1e-6f);
    assertEquals(0.0f, Math.abs(attack.perfectPitch()), 1e-6f);

    withReportCounter(reports -> {
      // Cardinal closest-yaw match from axis-aligned bounding-box clamping must not flag.
      movement.setLastRotation(new Rotation(3.0f, 10.0f));
      movement.setRotation(0.0f, 10.0f);
      receive(user, LOOK);
      assertEquals(0, reports.get());

      // Flat-ground horizontal pitch (0.0f) must not flag.
      movement.setLastRotation(new Rotation(15.0f, 3.0f));
      movement.setRotation(15.0f, 0.0f);
      receive(user, LOOK);
      assertEquals(0, reports.get());

      // Controls: non-cardinal exact yaw, non-cardinal exact closest yaw, and non-zero exact pitch still flag.
      target.position.posX = 2.3;
      target.position.newPosX = 2.4;
      target.position.posY = 1.5;
      target.position.posZ = 1.7;
      attack.updatePerfectRotation();

      movement.setLastRotation(new Rotation(0.0f, 10.0f));
      movement.setRotation(attack.perfectYaw(), 10.0f);
      receive(user, LOOK);
      assertEquals(1, reports.get());

      movement.setLastRotation(new Rotation(0.0f, 10.0f));
      movement.setRotation(attack.perfectClosestYaw(), 10.0f);
      receive(user, LOOK);
      assertEquals(2, reports.get());

      movement.setLastRotation(new Rotation(0.0f, 0.0f));
      movement.setRotation(0.0f, attack.perfectPitch());
      receive(user, LOOK);
      assertEquals(3, reports.get());
    });
  }

  private User user(int protocol) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "isDead" -> false;
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    var blocks = MockFullBlockStaticPlane.createWithHorizontalPlaneAt(63);
    User user = UserFactory.createTestUserFor(player, (ignored, key) -> switch (key) {
      case "protocolVersion" -> protocol;
      case "blockCache" -> blocks;
      default -> null;
    });
    user.meta().movement().setPast(TELEPORT, 100);
    return user;
  }

  private static void receive(User user, Client type) {
    receive(user, type, WirePackets.createPlayPacket(type, user.protocolVersion()), false);
  }

  private static PacketReceiveEvent decodedEvent(User user, Client type, Packet packet, boolean cancelled) {
    assertSame(type, packet.type());
    var bytes = Unpooled.buffer();
    try {
      WirePackets.encodePacket(PLAY, packet, user.protocolVersion(), bytes);
      var event = new PacketReceiveEvent(user, WirePackets.decodeServerboundPacket(PLAY, user.protocolVersion(), bytes), cancelled);
      assertFalse(event.dirty());
      return event;
    } finally {
      bytes.release();
    }
  }

  private static void receive(User user, Client type, Packet packet, boolean cancelled) {
    assertSame(type, packet.type());
    var event = new PacketReceiveEvent(user, packet, cancelled);
    PacketEventBus.dispatch(event);
  }

  private static Field field(Class<?> type, String name) throws NoSuchFieldException {
    var field = type.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}

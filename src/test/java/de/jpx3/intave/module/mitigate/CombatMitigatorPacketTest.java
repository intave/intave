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

package de.jpx3.intave.module.mitigate;

import ac.intave.access.event.CorrectionType;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.check.combat.Hitbox;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.module.correction.CorrectionListener;
import de.jpx3.intave.module.correction.CorrectionProcessor;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.contract.immutable.EntityVelocityPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static de.jpx3.intave.module.mitigate.AttackNerfStrategy.RECEIVE_MORE_KNOCKBACK;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.ARM_ANIMATION;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_VELOCITY;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.encodePayload;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class CombatMitigatorPacketTest {
  private static final int SELF = 12;
  private final List<Player> online = new ArrayList<>();
  private NativeFeedbackTestSupport feedback;
  private Field serverField;
  private Server previousServer;
  private World world;

  @BeforeEach
  void link() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
    feedback.linker.linkSubscriptionsIn(new CombatMitigator());
    world = FakeWorldFactory.createWorld((name, args) -> null);
    previousServer = Bukkit.getServer();
    serverField = Bukkit.class.getDeclaredField("server");
    serverField.setAccessible(true);
    serverField.set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getOnlinePlayers" -> online;
        case "getWorlds" -> List.of(world);
        default -> null;
      }));
  }

  @AfterEach
  void unlink() throws Exception {
    online.forEach(UserRepository::unregisterUser);
    serverField.set(null, previousServer);
    feedback.close();
  }

  @Test
  void clearingModelDamageReductionKeepsManualIpAndAccountDeadlines() {
    var nerfer = user(SELF, 773).meta().punishment().nerferOfType(AttackNerfStrategy.DMG_MEDIUM);
    long now = System.currentTimeMillis();
    nerfer.activateForModelUntil(now + 86_400_000L);
    assertTrue(nerfer.active());
    assertFalse(nerfer.activeForAccount());
    nerfer.clearModelMitigation();
    assertFalse(nerfer.active());

    nerfer.activateForIpUntil(now + 120_000L);
    nerfer.activateForModelUntil(now + 86_400_000L);
    nerfer.activate();
    assertEquals(now + 86_400_000L, nerfer.expiry());
    nerfer.clearModelMitigation();
    assertTrue(nerfer.activeForAccount());
    assertEquals(now + 120_000L, nerfer.expiry());
  }

  @Test
  void ipExpiryIsIndependentOfAccountStorageAndShorterMitigations() {
    var nerfer = user(SELF, 773).meta().punishment().nerferOfType(AttackNerfStrategy.DMG_MEDIUM);
    long now = System.currentTimeMillis();
    nerfer.activateForIpUntil(now - 1);
    assertFalse(nerfer.active());
    long deadline = now + 86_400_000L;
    nerfer.activateForIpUntil(deadline);
    assertTrue(nerfer.active());
    assertFalse(nerfer.activeForAccount());
    assertTrue(nerfer.accountExpiry() < now);
    nerfer.activateForIpUntil(now + 1000);
    nerfer.activate();
    assertTrue(nerfer.activeForAccount());
    assertEquals(deadline, nerfer.expiry());
    assertTrue(nerfer.accountExpiry() < deadline);
    nerfer.activatePermanently();
    assertEquals(Long.MAX_VALUE, nerfer.expiry());
  }

  @Test
  void damageAndAttackCorrectionsHonorVetoesAndReportTheirOrigin() throws Exception {
    var attacker = user(SELF, 773);
    var target = (LivingEntity) Proxy.newProxyInstance(LivingEntity.class.getClassLoader(),
      new Class<?>[]{LivingEntity.class}, (proxy, method, args) -> null);
    UserRepository.manuallyRegisterUser(attacker.player(), attacker);
    online.add(attacker.player());
    var damage = attacker.meta().punishment().nerferOfType(AttackNerfStrategy.DMG_HIGH);
    damage.activatePermanently(Timer.class);
    var applied = new ArrayList<String>();
    feedback.register(new CorrectionProcessor(applied::add));
    var requested = new ArrayList<CorrectionType>();
    var mitigator = new CombatMitigator();
    var hit = new EntityDamageByEntityEvent(attacker.player(), target, DamageCause.ENTITY_ATTACK, null, 8.0);
    try (var listener = new CorrectionListener(feedback, event -> {
      assertEquals(attacker.id(), event.playerId());
      assertEquals("timer", event.checkName());
      requested.add(event.type());
      event.setCancelled(true);
    })) {
      mitigator.receiveAttack(hit);
      assertEquals(8.0, hit.getDamage());
    }
    assertEquals(List.of(CorrectionType.DAMAGE_REDUCTION), requested);
    assertTrue(applied.isEmpty());
    mitigator.receiveAttack(hit);
    assertEquals(4.0, hit.getDamage());
    assertTrue(applied.getFirst().contains("timer DAMAGE_REDUCTION dmg/high"));
    attacker.meta().punishment().nerferOfType(AttackNerfStrategy.CANCEL).activatePermanently(Hitbox.class);
    mitigator.receiveAttack(hit);
    assertTrue(hit.isCancelled());
    assertEquals(4.0, hit.getDamage());
    assertEquals(2, applied.size());
    assertTrue(applied.getLast().contains("hitbox ATTACK_PREVENTION cancel"));
  }

  @Test
  void vetoingReducedKnockbackLeavesTheVictimsVelocityUnchanged() throws Exception {
    var attacker = user(SELF + 1, 773);
    UserRepository.manuallyRegisterUser(attacker.player(), attacker);
    online.add(attacker.player());
    var target = user(SELF, 773);
    var movement = target.meta().movement();
    movement.setRotation(movement.position().rotationTo(attacker.meta().movement().position()));
    attacker.meta().punishment().nerferOfType(AttackNerfStrategy.APPLY_LESS_KNOCKBACK).activatePermanently(Movement.class);
    attacker.meta().punishment().lastLowVelocityApplyId = SELF;
    var packet = velocity(SELF, 773);
    Motion before = packet.copyMotion();
    var requests = new ArrayList<CorrectionType>();
    try (var listener = new CorrectionListener(feedback, event -> {
      assertEquals(attacker.id(), event.playerId());
      assertEquals("movement", event.checkName());
      requests.add(event.type());
      event.setCancelled(true);
    })) {
      PacketEventBus.dispatch(new PacketReceiveEvent(target, WirePackets.createPlayPacket(ARM_ANIMATION, 773)));
      PacketEventBus.dispatch(new PacketSendEvent(target, packet));
    }
    assertEquals(List.of(CorrectionType.KNOCKBACK_MODIFICATION), requests);
    assertEquals(before, packet.copyMotion());
    assertTracked(target, packet);
  }

  @Test
  void reducedKnockbackIsConsumedOnceAndTrackedAtClientPrecision() {
    User attacker = user(SELF + 1, 773);
    UserRepository.manuallyRegisterUser(attacker.player(), attacker);
    online.add(attacker.player());
    for (int protocol : new int[]{47, 773}) {
      User target = user(SELF, protocol);
      var movement = target.meta().movement();
      movement.setRotation(movement.position().rotationTo(attacker.meta().movement().position()));
      var punishment = target.meta().punishment();
      punishment.nerferOfType(RECEIVE_MORE_KNOCKBACK).activatePermanently();
      attacker.meta().punishment().lastLowVelocityApplyId = SELF;
      var packet = velocity(SELF, protocol);
      Motion before = packet.copyMotion();
      PacketEventBus.dispatch(new PacketReceiveEvent(target, WirePackets.createPlayPacket(ARM_ANIMATION, protocol)));
      PacketEventBus.dispatch(new PacketSendEvent(target, packet));

      Motion scaled = packet.motion();
      double factor = scaled.motionX() / before.motionX();
      assertTrue(Math.abs(factor - 0.36) < 1e-10 || Math.abs(factor - 0.6) < 1e-10 || Math.abs(factor - 0.8) < 1e-10);
      assertEquals(before.motionZ() * factor, scaled.motionZ(), 1e-10);
      assertEquals(before.motionY(), scaled.motionY());
      assertEquals(-1, attacker.meta().punishment().lastLowVelocityApplyId);
      assertEquals(6, punishment.velocityIncreaseTokens);
      assertTracked(target, packet);
    }
  }

  @Test
  void onlyDeliveredSelfVelocityCanSpendOrRefillTokens() {
    for (int protocol : new int[]{47, 773}) {
      User target = user(SELF, protocol);
      var punishment = target.meta().punishment();
      punishment.nerferOfType(RECEIVE_MORE_KNOCKBACK).activatePermanently();
      punishment.velocityIncreaseTokens = 2;
      punishment.lastVelocityIncreaseReset = 0;
      var packet = velocity(SELF, protocol);
      var other = velocity(SELF + 1, protocol);
      PacketEventBus.dispatch(new PacketSendEvent(target, other));
      PacketEventBus.dispatch(new PacketSendEvent(target, packet, true));
      assertFalse(other.couldHaveBeenMutated());
      assertFalse(packet.couldHaveBeenMutated());
      assertEquals(2, punishment.velocityIncreaseTokens);
      assertEquals(0, punishment.lastVelocityIncreaseReset);

      punishment.velocityIncreaseTokens = 0;
      PacketEventBus.dispatch(new PacketSendEvent(target, packet));
      assertFalse(packet.couldHaveBeenMutated());
      assertEquals(6, punishment.velocityIncreaseTokens);
      Motion before = packet.copyMotion();
      PacketEventBus.dispatch(new PacketSendEvent(target, packet));
      assertTrue(packet.couldHaveBeenMutated());
      assertTrue(punishment.velocityIncreaseTokens >= 5 && punishment.velocityIncreaseTokens < 6);
      double factor = packet.motion().motionX() / before.motionX();
      assertTrue(factor >= 1 && factor <= 1.6 + 1e-10);
      assertEquals(before.motionZ() * factor, packet.motion().motionZ(), 1e-10);
      assertEquals(before.motionY(), packet.motion().motionY());
      assertTracked(target, packet);
    }
  }

  private User user(int id, int protocol) {
    Player player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getEntityId" -> id;
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, id, 64, 0);
      default -> null;
    });
    return UserFactory.createTestUserFor(player, (user, key) -> switch (key) {
      case "protocolVersion" -> protocol;
      case "trustFactor" -> TrustFactor.YELLOW;
      default -> null;
    });
  }

  private static MutableEntityVelocityPacket velocity(int id, int protocol) {
    return roundTrip(CLIENTBOUND, ENTITY_VELOCITY, protocol, out -> {
      out.writeByte(id);
      if (protocol < 773) out.writeShort(24599).writeShort(-2949).writeShort(-7001);
      else Motion.LOW_PRECISION_STREAM_CODEC.encode(out, new Motion(3.075, -0.369, -0.875));
    });
  }

  private static void assertTracked(User target, EntityVelocityPacket packet) {
    EntityVelocityPacket decoded = roundTrip(CLIENTBOUND, ENTITY_VELOCITY, target.protocolVersion(), out -> encodePayload(packet, out));
    assertEquals(decoded.copyMotion(), target.meta().movement().applyPendingVelocity(Motion.newEmpty()));
  }
}

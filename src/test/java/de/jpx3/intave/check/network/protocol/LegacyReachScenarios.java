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
import de.jpx3.intave.check.combat.Hitbox;
import de.jpx3.intave.check.combat.HitboxTestSupport;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.EntityTracker;
import de.jpx3.intave.module.trustfactor.TrustFactorTestSupport;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.packet.contract.mutable.MutableEntityTeleportPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.function.ThrowingConsumer;

import java.util.HashSet;
import java.util.Set;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_TELEPORT;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_VELOCITY;
import static de.jpx3.intave.packet.contract.PacketType.Server.SPAWN_ENTITY;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static org.junit.jupiter.api.Assertions.*;

final class LegacyReachScenarios extends LegacyPacketScenarios {
  private Entity target;

  static DynamicTest reach(String setting, ThrowingConsumer<LegacyReachScenarios> test) {
    return scenario(setting, LegacyReachScenarios::new, session -> {
      session.setTrustFactors(TrustFactorTestSupport.withSettings((key, trust) -> 10));
      session.linker.linkSubscriptionsIn(HitboxTestSupport.create());
      setHotbarItem(session.client, 0, "diamond_sword");
      test.accept(session);
    });
  }

  @Override
  BlockCache worldBlocks() {
    return STONE_FLOOR;
  }

  private void trackPlayer(int id) {
    target = trackedPlayer(id);
    positionEntity(target, 0.5, 64, 3.5);
  }

  private void playerInRange() {
    client.meta().movement().setOnGround(true);
    trackPlayer(42);
    assertFalse(blockedAfterMovement());
    assertEquals(2.6, client.meta().attack().lastReach(), 1.0E-5, "normal attack was raytraced");
    assertClean();
  }

  void staleTarget() throws ReflectiveOperationException {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.register(new Nayoro());
      feedback.linker.linkSubscriptionsIn(new EntityTracker());
      playerInRange();
      target.setResponseTracingEnabled(true);
      MutableEntityTeleportPacket update = WirePackets.createPlayPacket(ENTITY_TELEPORT, client.protocolVersion());
      update.setEntityId(target.entityId());
      update.setPosition(new Position(0.5, 64, 5));
      var sent = PacketEventBus.dispatch(new PacketSendEvent(client, update));
      assertEquals(1, target.pendingFeedbackPackets());
      assertEquals(5, target.immediateServerPosition.getZ());
      assertEquals(3.5, target.position.posZ);
      assertFalse(blockedAfterMovement(), "the previous position is valid until confirmed");
      var reply = NativeFeedbackTestSupport.acknowledgement(client, sent.getLast());
      assertTrue(receive(client, TRANSACTION_IN, reply.packet()).isCancelled());
      assertEquals(0, target.pendingFeedbackPackets());
      for (int step = 0; step < 3; step++) {
        tick();
      }
      assertEquals(5, target.position.posZ, "legacy interpolation completed");
      assertClean();
      assertDetected(blockedAfterMovement(), "an attack only in range at the old position");
    }
  }

  void multipleTargets(int count) throws ReflectiveOperationException {
    linkSwingChecks();
    playerInRange();
    // Keep every individual ray valid so geometry cannot explain a report for the sequence.
    for (int i = 1; i < count; i++) {
      trackPlayer(42 + i);
    }
    assertEquals(Set.of(42), attackedTargets(count), "only the first target of one swing may be hit");
    assertTrue(reports > 0, "a reused swing must be reported");
  }

  void separateSwings() throws ReflectiveOperationException {
    linkSwingChecks();
    playerInRange();
    trackPlayer(43);
    for (int id : new int[]{42, 42, 43}) {
      assertFalse(receive(client, ARM_ANIMATION).isCancelled());
      assertFalse(attack(id).isCancelled(), "each attack has its own swing");
    }
    tick();
    assertClean();
  }

  void heldAttackConsumesSwing() throws ReflectiveOperationException {
    linkSwingChecks();
    playerInRange();
    trackPlayer(43);
    positionEntity(target, 0.5, 64, 6);
    assertFalse(receive(client, ARM_ANIMATION).isCancelled());
    assertTrue(attack(43).isCancelled(), "hold the distant attack until rotation arrives");
    assertClean();
    assertTrue(attack(42).isCancelled(), "the held attack already used this swing");
    assertEquals(1, reports);
    tick();
    drainReplays(packet -> fail("neither attack may be replayed"));
  }

  void attacksAcrossRespawn() throws ReflectiveOperationException {
    linkSwingChecks();
    playerInRange();
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
      aimAtPlayer(5.0);
      assertFalse(receive(client, ARM_ANIMATION).isCancelled());
      assertTrue(attack().isCancelled());
      var meta = (Hitbox.HitboxMeta) client.checkMetadata(Hitbox.HitboxMeta.class);
      assertEquals(1, meta.queuedActions.size());
      requestRespawn(client);
      sendRespawn(client, true);
      assertEquals(1, meta.queuedActions.size());
      var sent = sendRespawn(client, false);
      assertTrue(meta.queuedActions.isEmpty());
      assertFalse(receive(client, ARM_ANIMATION).isCancelled());
      assertTrue(attack().isCancelled());
      var reply = NativeFeedbackTestSupport.acknowledgement(client, sent.getLast());
      assertTrue(receive(client, TRANSACTION_IN, reply.packet()).isCancelled());
    }
    tick();
    drainReplays(packet -> fail("pre-respawn attacks must be discarded"));
    assertClean();
    aimAtPlayer(2.5);
    assertFalse(blockedAfterMovement());
    assertClean();
  }

  void swingsAcrossRespawn() throws ReflectiveOperationException {
    linkSwingChecks();
    playerInRange();
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
      assertFalse(receive(client, ARM_ANIMATION).isCancelled());
      requestRespawn(client);
      sendRespawn(client, true);
      assertFalse(attack().isCancelled());
      assertClean();
      assertFalse(receive(client, ARM_ANIMATION).isCancelled());
      var sent = sendRespawn(client, false);
      assertTrue(attack().isCancelled(), "the previous swing expired on respawn");
      assertFalse(receive(client, ARM_ANIMATION).isCancelled());
      var reply = NativeFeedbackTestSupport.acknowledgement(client, sent.getLast());
      assertTrue(receive(client, TRANSACTION_IN, reply.packet()).isCancelled());
      assertTrue(attack().isCancelled(), "a swing in flight belongs to the old player");
      assertEquals(2, reports);
      assertFalse(receive(client, ARM_ANIMATION).isCancelled());
      assertFalse(attack().isCancelled());
      assertEquals(2, reports);
    }
  }

  private boolean blockedAfterMovement() {
    return !attackedTargets(1).contains(42);
  }

  private Set<Integer> attackedTargets(int count) {
    assertFalse(receive(client, ARM_ANIMATION).isCancelled());
    Set<Integer> forwarded = new HashSet<>();
    for (int i = 0; i < count; i++) {
      var event = attack(42 + i);
      if (!event.isCancelled()) {
        recordAttack(forwarded, event.packet());
      }
    }
    var movement = client.meta().movement();
    assertFalse(move(POSITION, movement.position(), movement.onGround()).isCancelled());
    drainReplays(packet -> recordAttack(forwarded, packet));
    var meta = (Hitbox.HitboxMeta) client.checkMetadata(Hitbox.HitboxMeta.class);
    assertTrue(meta.queuedActions.isEmpty(), "resolve held attacks on the next movement");
    return forwarded;
  }

  private void recordAttack(Set<Integer> forwarded, Packet packet) {
    if (packet instanceof EntityInteraction action && action.action() == EntityUseAction.ATTACK) {
      forwarded.add(action.entityId());
    }
  }

  private void positionAttacker(double x, double y, double z) {
    var movement = client.meta().movement();
    movement.setPosition(x, y, z);
    movement.setLastPosition(x, y, z);
    movement.setVerifiedLastPosition(movement.position(), "stationary attack");
    movement.setOnGround(y == 64);
  }

  private void aimAtPlayer(double distance) {
    // Keep the entity on the 1/32 grid and account for the 1.8 player width and pick margin.
    positionEntity(target, 0.5, 64, 4);
    positionAttacker(0.5, 64, 4 - 0.3 - 0.1 - distance);
  }

  void atReachLimit() {
    playerInRange();
    aimAtPlayer(3.0);
    assertFalse(blockedAfterMovement(), "legal survival reach");
    assertEquals(3.0, client.meta().attack().lastReach(), 1.0E-5);
    assertClean();
  }

  void extendedReach(double distance) {
    playerInRange();
    aimAtPlayer(distance);
    assertDetected(blockedAfterMovement(), "a " + distance + " block survival attack");
  }

  void outsideHitbox(double expansion, boolean vertical) {
    playerInRange();
    // Place the ray halfway into the added margin to avoid a floating-point boundary hit.
    if (vertical) {
      positionEntity(target, 0.5, 67, 3.5);
      positionAttacker(0.5, 67 - client.meta().movement().eyeHeight() - 0.1 - expansion / 2, 0.5);
    } else {
      positionEntity(target, 1, 64, 3.5);
      positionAttacker(1 - 0.3 - 0.1 - expansion / 2, 64, 0.5);
    }
    assertDetected(blockedAfterMovement(), "a ray outside the server hitbox with expansion " + expansion);
  }

  void throughSolidBlock() {
    playerInRange();
    positionEntity(target, 0.5, 61, 0.5);
    var movement = client.meta().movement();
    movement.setRotation(0, 90);
    movement.setLastRotation(0, 90);
    assertDetected(blockedAfterMovement(), "an in-range attack through a solid stone floor");
  }

  private void spawnFireball(double x, double z) {
    spawnFireball(x, z, 800);
  }

  private void spawnFireball(double x, double z, int launchZ) {
    var spawn = roundTrip(CLIENTBOUND, SPAWN_ENTITY, client.protocolVersion(), out -> {
      VARINT.encode(out, 42);
      out.writeByte(63);
      Position.FIXED_POINT_STREAM_CODEC.encode(out, new Position(x, 65, z));
      out.writeZero(2);
      out.writeInt(1);
      out.writeShort(0).writeShort(0).writeShort(launchZ);
    });
    PacketEventBus.dispatch(new PacketSendEvent(client, spawn));
    target = client.meta().connection().clientEntityById(42);
    assertTrue(target.typeData().isFireball());
    assertEquals(0, target.health);
  }

  private void fireballInRange() {
    linker.linkSubscriptionsIn(new EntityTracker());
    spawnFireball(0.5, 3.5);
    assertFalse(blockedAfterMovement());
    assertClean();
  }

  void fireballPickMargin() {
    fireballInRange();
    assertEquals(1.5, client.meta().attack().lastReach(), 1.0E-5);
    spawnFireball(0.5, 5);
    assertFalse(blockedAfterMovement(), "three blocks to the expanded surface");
    assertEquals(3.0, client.meta().attack().lastReach(), 1.0E-5);
    spawnFireball(2, 3.5);
    assertFalse(blockedAfterMovement(), "a ray on the side of the expanded box is legal");
    assertClean();
  }

  void unconfirmedFireballPosition() {
    fireballInRange();
    MutableEntityTeleportPacket update = WirePackets.createPlayPacket(ENTITY_TELEPORT, client.protocolVersion());
    update.setEntityId(target.entityId());
    update.setPosition(new Position(0.5, 65, 8));
    PacketEventBus.dispatch(new PacketSendEvent(client, update));
    assertFalse(target.clientSynchronized);
    assertFalse(blockedAfterMovement(), "an unconfirmed projectile move cannot disprove a deflection");
    assertClean();
  }

  void movingFireball() {
    linker.linkSubscriptionsIn(new EntityTracker());
    spawnFireball(0.5, 6, -800);
    for (int tick = 0; tick < 6; tick++) {
      tick();
    }
    assertFalse(blockedAfterMovement(), "the incoming fireball can already be in reach");
    assertClean();
    spawnFireball(0.5, 6, 800);
    for (int tick = 0; tick < 6; tick++) {
      tick();
    }
    assertTrue(blockedAfterMovement(), "a receding fireball cannot get closer");
    assertEquals(1, reports);
  }

  void redirectedFireball() {
    linker.linkSubscriptionsIn(new EntityTracker());
    spawnFireball(0.5, 6, 800);
    MutableEntityVelocityPacket velocity = WirePackets.createPlayPacket(ENTITY_VELOCITY, client.protocolVersion());
    velocity.setEntityId(target.entityId());
    velocity.setMotion(new Motion(0, 0, -1.5));
    PacketEventBus.dispatch(new PacketSendEvent(client, velocity));
    tick();
    tick();
    assertFalse(blockedAfterMovement(), "a velocity change invalidates the launch path");
    assertClean();
  }

  void distantFireball() {
    distantFireball(4.0);
  }

  void distantFireball(double distance) {
    fireballInRange();
    // Keep the spawn on the 1/32 grid. The large fireball has a 1.5-block pick radius.
    positionAttacker(0.5, 64, 6 - 1.5 - distance);
    spawnFireball(0.5, 6);
    assertTrue(blockedAfterMovement(), "a fireball attack at " + distance + " blocks");
    assertEquals(1, reports);
  }

  void missedFireball() {
    fireballInRange();
    // One fixed-point step outside the half-width plus the 1.0 pick border.
    spawnFireball(2 + 1.0 / 32, 2);
    assertTrue(blockedAfterMovement(), "an in-range fireball attack outside the player's aim");
    assertEquals(1, reports);
  }
}

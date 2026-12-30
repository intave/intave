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

package de.jpx3.intave.check.combat;

import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.module.correction.CorrectionListener;
import de.jpx3.intave.module.correction.CorrectionProcessor;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.EntityTracker;
import de.jpx3.intave.module.trustfactor.TrustFactorTestSupport;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.PlayerGroundPacket;
import de.jpx3.intave.packet.contract.mutable.MutableBlockActionPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityTeleportPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import java.util.List;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.UUID;

import static de.jpx3.intave.check.combat.Hitbox.RaytraceResult.*;
import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.FLYING;
import static de.jpx3.intave.packet.contract.PacketType.Client.USE_ENTITY;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class PistonReachTest {
  private static final int TARGET = 42;
  private final EntityTracker tracker = new EntityTracker();
  private NativeFeedbackTestSupport feedback;
  private User user;

  @BeforeEach
  void setUp() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    feedback.register(new Nayoro());
    feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
    feedback.linker.linkSubscriptionsIn(tracker);
    MinecraftVersion.setCurrent(new MinecraftVersion(1, 8, 8));
    UUID id = UUID.randomUUID();
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getUniqueId" -> id;
      case "getGameMode" -> GameMode.SURVIVAL;
      case "getLocation" -> new Location(world, 0, 64, 0);
      case "getWorld" -> world;
      default -> null;
    });
    user = UserFactory.createTestUserFor(player, (u, key) -> switch (key) {
      case "protocolVersion" -> 47;
      case "latency" -> 0;
      case "blockCache" -> new MockFullBlockStaticPlane();
      default -> null;
    });
    UserRepository.manuallyRegisterUser(player, user);
    user.meta().movement().setPosition(0.5, 64, 0.0625);
    user.meta().movement().setPast(TELEPORT, 10);
  }

  @AfterEach
  void tearDown() throws Exception {
    UserRepository.unregisterUser(user.player());
    feedback.close();
  }

  @Test
  void reachExemptionIsLocalToThePushedTargetAndTheClick() {
    Entity target = spawn(TARGET, 0.5, 3.9375);
    spawn(43, 1.34375, 3.9375);
    var action = piston(new BlockPosition(0, 64, 5), Direction.NORTH);
    tick(3);
    assertFalse(target.pistonPositionUncertain());
    acknowledge(action);
    tick(1);
    Hitbox.Attack before = attack(TARGET);
    tick(1);
    assertEquals(0, user.meta().movement().pistonMotionToleranceRemaining);
    assertFalse(before.pistonExempt());
    assertFalse(attack(43).pistonExempt());
    Hitbox.Attack attack = attack(TARGET);
    assertEquals(REACH, of(attack.raytrace(user, 0.13f), attack.maximumReach()));
    assertTrue(attack.pistonExempt());
    user.meta().movement().setPosition(0.5, 64, -1);
    assertFalse(attack(TARGET).pistonExempt());
  }

  @Test
  void sidewaysPushCanCauseAHitboxMiss() {
    user.meta().movement().setPosition(-0.625, 64, 0.375);
    spawn(TARGET, -0.0625, 3.5);
    acknowledge(piston(new BlockPosition(1, 64, 3), Direction.WEST));
    tick(2);
    Hitbox.Attack attack = attack(TARGET);
    assertEquals(MISS, of(attack.raytrace(user, 0.13f), attack.maximumReach()));
    assertTrue(attack.pistonExempt());
  }

  @Test
  void checksLatencyBeforeAndAfterAnExemptClickEvenWhenTheTargetRecovers() throws Exception {
    var settings = new ArrayList<String>();
    feedback.register(TrustFactorTestSupport.withSettings((key, trust) -> {
      settings.add(key);
      return 10;
    }));
    Hitbox check = HitboxTestSupport.create();
    feedback.linker.linkSubscriptionsIn(check);
    user.meta().abilities().unsynchronizedHealth = 20;
    spawn(TARGET, 0.5, 3.9375);
    acknowledge(piston(new BlockPosition(0, 64, 5), Direction.NORTH));
    tick(3);
    acknowledge(relativeMove(0));
    tick(2);
    Packet click = roundTrip(SERVERBOUND, USE_ENTITY, 47, out -> out.writeByte(TARGET).writeByte(1));
    var event = new PacketReceiveEvent(user, click);
    PacketEventBus.dispatch(event);
    assertFalse(event.isCancelled());
    var meta = (Hitbox.HitboxMeta) user.checkMetadata(Hitbox.HitboxMeta.class);
    assertEquals(1, meta.queuedActions.size());
    assertTrue(settings.contains("hitbox.pending-allowance"));
    settings.clear();
    tick(1);
    assertFalse(attack(TARGET).pistonExempt());
    check.receiveMovementPacket(user, WirePackets.createPlayPacket(FLYING, 47));
    assertTrue(meta.queuedActions.isEmpty());
    assertTrue(settings.contains("hitbox.pending-allowance"));
  }

  @Test
  void onlyWithheldHitsCountAsTimeoutPreventionsAndAVetoReplaysOnce() throws Exception {
    feedback.register(TrustFactorTestSupport.withSettings((key, trust) -> 10));
    var reports = feedback.captureReports();
    var applied = new ArrayList<String>();
    feedback.register(new CorrectionProcessor(applied::add));
    var check = HitboxTestSupport.create();
    user.meta().abilities().unsynchronizedHealth = 20;
    spawn(TARGET, 0.5, 2.5);
    var meta = (Hitbox.HitboxMeta) user.checkMetadata(Hitbox.HitboxMeta.class);
    var replays = new ArrayList<Integer>();
    var requests = new ArrayList<String>();
    try (var listener = new CorrectionListener(feedback, event -> {
      requests.add(event.correction().reason());
      event.setCancelled(requests.size() == 1);
    })) {
      for (int attempt = 0; attempt < 3; attempt++) {
        var attack = new Hitbox.Attack(TARGET, 100, Pose.STANDING, user);
        if (attempt != 0) {
          int id = attempt;
          attack.replay = () -> replays.add(id);
        }
        meta.queuedActions.add(attack);
        check.receiveMovementPacket(user, WirePackets.createPlayPacket(FLYING, 47));
        assertTrue(meta.queuedActions.isEmpty());
      }
    }
    assertEquals(3, reports.size());
    assertEquals(List.of("entity_timeout", "entity_timeout"), requests);
    assertEquals(List.of(1), replays);
    assertEquals(1, applied.size());
    assertTrue(applied.getFirst().contains("hitbox ATTACK_PREVENTION entity_timeout"));
  }

  @Test
  void idleTargetNeedsAcknowledgedCoordinatesAndCompletedInterpolation() {
    Entity target = spawn(TARGET, 0.5, 3.9375);
    acknowledge(piston(new BlockPosition(0, 64, 5), Direction.NORTH));
    tick(15);
    assertTrue(attack(TARGET).pistonExempt());
    acknowledge(send(roundTrip(CLIENTBOUND, ENTITY_LOOK, 47, out -> out.writeByte(TARGET).writeZero(2).writeBoolean(true))));
    tick(3);
    assertTrue(attack(TARGET).pistonExempt());

    // The periodic position refresh of a stationary player still supplies a valid endpoint.
    var refresh = relativeMove(0);
    tick(4);
    assertTrue(attack(TARGET).pistonExempt());
    acknowledge(refresh);
    tick(2);
    Hitbox.Attack during = attack(TARGET);
    tick(1);
    assertTrue(during.pistonExempt());
    assertFalse(target.pistonPositionUncertain());
    assertFalse(attack(TARGET).pistonExempt());
  }

  @Test
  void interruptedInterpolationWaitsForTheNewEndpointEvenWithTracingDisabled() {
    Entity target = spawn(TARGET, 0.5, 3.9375);
    target.setResponseTracingEnabled(false);
    acknowledge(piston(new BlockPosition(0, 64, 5), Direction.NORTH));
    tick(3);
    acknowledge(relativeMove(-18));
    tick(2);
    MutableEntityTeleportPacket teleport = WirePackets.createPlayPacket(ENTITY_TELEPORT, 47);
    teleport.setEntityId(TARGET);
    teleport.setPosition(new Position(0.5, 64, 3));
    acknowledge(send(teleport));
    tick(2);
    assertTrue(attack(TARGET).pistonExempt());
    tick(1);
    assertFalse(attack(TARGET).pistonExempt());
    assertEquals(3, target.position.posZ);
  }

  @Test
  void aCorrectionThatFinishesAfterTheLastPushRestoresTracking() {
    spawn(TARGET, 0.5, 3.9375);
    acknowledge(piston(new BlockPosition(0, 64, 5), Direction.NORTH));
    tick(2);
    acknowledge(relativeMove(0));
    tick(2);
    assertTrue(attack(TARGET).pistonExempt());
    tick(1);
    assertFalse(attack(TARGET).pistonExempt());
  }

  @Test
  void contactOnTheFinalInterpolationTickStillNeedsANewPosition() {
    spawn(TARGET, 0.5, 3.9375);
    acknowledge(piston(new BlockPosition(0, 64, 5), Direction.NORTH));
    tick(3);
    acknowledge(relativeMove(0));
    acknowledge(piston(new BlockPosition(0, 64, 5), Direction.NORTH));
    tick(4);
    assertTrue(attack(TARGET).pistonExempt());
    acknowledge(relativeMove(-18));
    tick(3);
    assertFalse(attack(TARGET).pistonExempt());
  }

  @Test
  void enteringTheHeadAfterItStopsDoesNotStartAnExemption() {
    acknowledge(piston(new BlockPosition(0, 64, 5), Direction.NORTH));
    tick(3);
    spawn(TARGET, 0.5, 3.9375);
    tick(1);
    assertFalse(attack(TARGET).pistonExempt());
  }

  private Entity spawn(int id, double x, double z) {
    Packet spawn = roundTrip(CLIENTBOUND, NAMED_ENTITY_SPAWN, 47, out -> {
      out.writeByte(id).writeZero(16);
      out.writeInt((int) (x * 32)).writeInt(64 * 32).writeInt((int) (z * 32));
      out.writeZero(4).writeByte(127);
    });
    PacketEventBus.dispatch(new PacketSendEvent(user, spawn));
    Entity entity = user.meta().connection().clientEntityById(id);
    entity.health = 20;
    entity.setResponseTracingEnabled(true);
    return entity;
  }

  private PacketReceiveEvent piston(BlockPosition base, Direction facing) {
    MutableBlockActionPacket action = WirePackets.createPlayPacket(BLOCK_ACTION, 47);
    action.setBlockType(Material.PISTON);
    action.setBlockPosition(base);
    action.setAction(0);
    action.setData(facing.getIndex());
    return send(action);
  }

  private PacketReceiveEvent relativeMove(int dz) {
    return send(roundTrip(CLIENTBOUND, REL_ENTITY_MOVE, 47, out ->
      out.writeByte(TARGET).writeZero(2).writeByte(dz).writeBoolean(true)));
  }

  private PacketReceiveEvent send(Packet packet) {
    var sent = PacketEventBus.dispatch(new PacketSendEvent(user, packet));
    assertEquals(2, sent.size());
    return NativeFeedbackTestSupport.acknowledgement(user, sent.get(1));
  }

  private void acknowledge(PacketReceiveEvent reply) {
    PacketEventBus.dispatch(reply);
    assertTrue(reply.isCancelled());
  }

  private void tick(int count) {
    for (int i = 0; i < count; i++) {
      PlayerGroundPacket flying = WirePackets.createPlayPacket(FLYING, 47);
      tracker.receiveMovement(user, flying, new PacketReceiveEvent(user, flying));
    }
  }

  private Hitbox.Attack attack(int id) {
    return new Hitbox.Attack(id, 0, Pose.STANDING, user);
  }
}

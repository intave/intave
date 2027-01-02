/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.module.dispatch;

import ac.intave.access.event.CorrectionType;
import ac.intave.access.event.EventHandler;
import ac.intave.access.event.IntaveCorrectionEvent;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.OneForAll;
import de.jpx3.intave.module.linker.packet.PacketEventSubscriber;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerPositionPacket;
import de.jpx3.intave.packet.contract.mutable.MutableVehicleMovePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.*;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.util.*;

import static de.jpx3.intave.packet.contract.PacketType.Client.POSITION;
import static de.jpx3.intave.packet.contract.PacketType.Client.VEHICLE_MOVE;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_4;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_4;
import static org.junit.jupiter.api.Assertions.*;

final class UnsafePositionSetbackTest {
  private static final Position VERIFIED = new Position(10, 64, -5);
  private static final Position FAR_AWAY = new Position(10, 120, -5);

  private NativeFeedbackTestSupport modules;
  private List<UUID> reports;
  private final List<Teleport> sentTeleports = new ArrayList<>();
  private final List<IntaveCorrectionEvent> correctionEvents = new ArrayList<>();
  private boolean cancelCorrections;
  private TestTeleportController controller;

  @BeforeEach
  void setUp() throws Exception {
    sentTeleports.clear();
    correctionEvents.clear();
    cancelCorrections = false;
    modules = new NativeFeedbackTestSupport();
    reports = modules.captureReports();
    modules.register(new PacketLogging());
    modules.events.register(new Object() {
      @EventHandler
      public void onCorrection(IntaveCorrectionEvent event) {
        correctionEvents.add(event);
        if (cancelCorrections) {
          event.setCancelled(true);
        }
      }
    });

    controller = new TestTeleportController(Runnable::run, teleport -> {
      teleport.allow();
      sentTeleports.add(teleport);
    });
    Movement check = (Movement) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(Movement.class, Object.class.getConstructor()).newInstance();
    var enabled = Check.class.getDeclaredField("enabled");
    enabled.setAccessible(true);
    enabled.setBoolean(check, true);

    var dispatcher = new MovementDispatcher();
    var physics = MovementDispatcher.class.getDeclaredField("physicsCheck");
    physics.setAccessible(true);
    physics.set(dispatcher, check);
    var teleports = MovementDispatcher.class.getDeclaredField("teleportController");
    teleports.setAccessible(true);
    teleports.set(dispatcher, controller);

    var provider = new OneForAll<MovementDispatcher, PacketEventSubscriber, User>(dispatcher);
    modules.linker.linkSubscription(provider, MovementDispatcher.class.getMethod("classifyMovement", User.class, PlayerMovement.class, PacketReceiveEvent.class));
    modules.linker.linkSubscription(provider, MovementDispatcher.class.getMethod("filterMovement", User.class, MutablePlayerMovement.class, Cancellable.class));
  }

  @AfterEach
  void tearDown() throws Exception {
    modules.close();
  }

  @Test
  void unsafePositionMoveCancelsPacketAndIssuesSetbackToVerifiedPosition() {
    for (int protocol : new int[]{47, VER_1_21_4, VER_26_4}) {
      sentTeleports.clear();
      correctionEvents.clear();
      reports.clear();

      User user = user(protocol, TrustFactor.YELLOW, GameMode.SURVIVAL);
      var movement = user.meta().movement();

      PacketReceiveEvent jump = receivePosition(user, FAR_AWAY);
      assertTrue(jump.isCancelled(), "protocol " + protocol);
      assertEquals(List.of(user.id()), reports, "protocol " + protocol);
      assertEquals(1, correctionEvents.size(), "protocol " + protocol);
      assertEquals(CorrectionType.MOVEMENT_SETBACK, correctionEvents.get(0).type(), "protocol " + protocol);
      assertEquals("unsafe_position", correctionEvents.get(0).reason(), "protocol " + protocol);
      assertEquals("movement", correctionEvents.get(0).checkName(), "protocol " + protocol);
      assertEquals(1, sentTeleports.size(), "protocol " + protocol);
      assertEquals(VERIFIED, sentTeleports.get(0).change().position(), "protocol " + protocol);
      assertEquals(Motion.newEmpty(), sentTeleports.get(0).change().motion(), "protocol " + protocol);
      assertTrue(movement.inRecovery, "protocol " + protocol);
      assertFalse(movement.invalidMovement, "protocol " + protocol);
      assertFalse(movement.dropPostTickMotionProcessing, "protocol " + protocol);

      // Follow-up movement stays blocked until the setback is confirmed.
      PacketReceiveEvent followUp = receivePosition(user, VERIFIED.add(1, 0, 0));
      assertTrue(followUp.isCancelled(), "protocol " + protocol);
      assertEquals(1, sentTeleports.size(), "protocol " + protocol);

      // Confirming the setback exits recovery and restores verified state.
      Teleport setback = sentTeleports.get(0);
      controller.beforeTeleportTransactionReceive(user, setback);
      if (protocol >= VER_26_4) {
        assertFalse(controller.receiveTeleportAccept(user, setback.id().getAsInt(), new PositionAndRotation(VERIFIED, Rotation.zero())), "protocol " + protocol);
        assertTrue(setback.wasAccepted(), "protocol " + protocol);
      } else {
        if (setback.id().isPresent()) {
          movement.sentTeleportIdBefore = true;
          movement.lastTeleportAcceptId = setback.id().getAsInt();
        }
        assertTrue(controller.confirmTeleport(user, VERIFIED, Rotation.zero()));
      }
      controller.afterTeleportTransactionReceive(user, setback);
      assertFalse(movement.inRecovery, "protocol " + protocol);
      assertEquals(VERIFIED, movement.verifiedLastPosition(), "protocol " + protocol);
    }
  }

  @Test
  void unsafePositionDuringPendingServerTeleportPreservesServerTeleport() {
    User user = user(VER_1_21_4, TrustFactor.YELLOW, GameMode.SURVIVAL);
    var movement = user.meta().movement();
    Teleport serverTeleport = new Teleport(
      movement.teleportSequence++,
      OptionalInt.of(42),
      PositionMoveRotation.withoutMotion(new Position(100, 80, 100), Rotation.zero()),
      EnumSet.noneOf(Relative.class)
    );
    movement.pendingTeleports.get().add(serverTeleport);

    PacketReceiveEvent jump = receivePosition(user, FAR_AWAY);
    assertTrue(jump.isCancelled());
    assertTrue(movement.inRecovery);
    assertFalse(movement.invalidMovement);
    assertFalse(movement.dropPostTickMotionProcessing);
    assertTrue(sentTeleports.isEmpty());
    assertTrue(correctionEvents.isEmpty());
    assertSame(serverTeleport, movement.pendingTeleports.get().peekFirst());
  }

  @Test
  void cancelledCorrectionEventSuppressesSetbackWhileKeepingPacketCancelled() {
    cancelCorrections = true;
    User user = user(VER_1_21_4, TrustFactor.YELLOW, GameMode.SURVIVAL);
    var movement = user.meta().movement();

    PacketReceiveEvent jump = receivePosition(user, FAR_AWAY);
    assertTrue(jump.isCancelled());
    assertEquals(1, correctionEvents.size());
    assertEquals("unsafe_position", correctionEvents.get(0).reason());
    assertTrue(sentTeleports.isEmpty());
    assertFalse(movement.inRecovery);
  }

  @Test
  void bypassSpectatorAndRecordingSkipUnsafePositionSetback() {
    User bypass = user(VER_1_21_4, TrustFactor.BYPASS, GameMode.SURVIVAL);
    assertTrue(receivePosition(bypass, FAR_AWAY).isCancelled());
    assertFalse(bypass.meta().movement().inRecovery);

    User spectator = user(VER_1_21_4, TrustFactor.YELLOW, GameMode.SPECTATOR);
    assertTrue(receivePosition(spectator, FAR_AWAY).isCancelled());
    assertFalse(spectator.meta().movement().inRecovery);

    User recording = user(VER_1_21_4, TrustFactor.YELLOW, GameMode.SURVIVAL);
    Modules.physicsTestRecorder().setRecordingStatus(recording, true);
    assertTrue(receivePosition(recording, FAR_AWAY).isCancelled());
    assertFalse(recording.meta().movement().inRecovery);

    assertTrue(sentTeleports.isEmpty());
    assertTrue(correctionEvents.isEmpty());
  }

  @Test
  void vehicleMoveOverFiftyBlocksUsesVehicleSetbackOnModernProtocols() {
    User user = user(VER_1_21_4, TrustFactor.YELLOW, GameMode.SURVIVAL);
    var movement = user.meta().movement();
    var horseType = new EntityTypeData("horse", HitboxSize.of(1.3964844F, 1.6F), 1, true, 11);
    movement.setVehicle(Entity.create(10, horseType, false, user.protocolVersion()));
    movement.setVerifiedLastPosition(VERIFIED, "riding");

    MutableVehicleMovePacket move = WirePackets.createPlayPacket(VEHICLE_MOVE, user.protocolVersion());
    move.setPosition(FAR_AWAY);
    move.setRotation(Rotation.zero());
    PacketReceiveEvent event = new PacketReceiveEvent(user, move);
    PacketEventBus.dispatch(event);

    assertTrue(event.isCancelled());
    assertEquals(1, correctionEvents.size());
    assertEquals(CorrectionType.VEHICLE_SETBACK, correctionEvents.get(0).type());
    assertEquals("unsafe_position", correctionEvents.get(0).reason());
    assertEquals(1, sentTeleports.size());
    assertEquals(VERIFIED, sentTeleports.get(0).change().position());
    assertTrue(movement.inRecovery);
  }

  @Test
  void moveWithinFiftyBlockLimitDoesNotIssueUnsafePositionSetback() {
    User user = user(VER_1_21_4, TrustFactor.YELLOW, GameMode.SURVIVAL);
    PacketReceiveEvent move = receivePosition(user, VERIFIED.add(49.9, 0, 0));
    assertFalse(move.isCancelled());
    assertTrue(sentTeleports.isEmpty());
    assertTrue(correctionEvents.isEmpty());
    assertFalse(user.meta().movement().inRecovery);
  }

  private User user(int protocol, TrustFactor trustFactor, GameMode gameMode) {
    World world = FakeWorldFactory.createWorld((method, args) -> null);
    UUID id = UUID.randomUUID();
    Player player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getUniqueId" -> id;
      case "getName" -> "TestPlayer";
      case "getEntityId" -> 12;
      case "getWorld" -> world;
      case "getLocation" -> VERIFIED.toLocation(world);
      case "getGameMode" -> gameMode;
      case "isDead" -> false;
      default -> null;
    });
    User user = UserFactory.createTestUserFor(player, (u, key) -> switch (key) {
      case "protocolVersion" -> protocol;
      case "trustFactor" -> trustFactor;
      default -> null;
    });
    user.meta().movement().setVerifiedLastPosition(VERIFIED, "test");
    user.meta().movement().setPosition(VERIFIED);
    return user;
  }

  private PacketReceiveEvent receivePosition(User user, Position position) {
    MutablePlayerPositionPacket packet = WirePackets.createPlayPacket(POSITION, user.protocolVersion());
    packet.setPosition(position);
    packet.setOnGround(false);
    PacketReceiveEvent event = new PacketReceiveEvent(user, packet);
    PacketEventBus.dispatch(event);
    return event;
  }
}

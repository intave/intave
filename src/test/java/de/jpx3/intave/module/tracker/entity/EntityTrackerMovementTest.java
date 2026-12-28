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

package de.jpx3.intave.module.tracker.entity;

import ac.intave.samples.event.EntitySpawnEvent;
import ac.intave.samples.event.Event;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.module.nayoro.SampleTypes;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.mutable.MutableEntityPositionUpdate;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityPositionPath;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.HitboxSize;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.share.TeamCollisionRule;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.CLIENT_TICK_END;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class EntityTrackerMovementTest {
  private static final int ID = 123;
  private final List<Player> players = new ArrayList<>();
  private NativeFeedbackTestSupport feedback;
  private EntityTracker tracker;

  @BeforeEach
  void linkTracker() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    feedback.register(new Nayoro());
    tracker = new EntityTracker();
    feedback.linker.linkSubscriptionsIn(tracker);
    MinecraftVersion.setCurrent(new MinecraftVersion(1, 8, 8));
  }

  @AfterEach
  void unlinkTracker() throws Exception {
    players.forEach(UserRepository::unregisterUser);
    feedback.close();
  }

  @Test
  void spawnedPlayerKeepsItsProfileNameForTeamCollisionAfterTabRemoval() {
    int protocol = 107;
    User user = client(protocol);
    UUID id = UUID.randomUUID();
    send(user, PLAYER_INFO, roundTrip(CLIENTBOUND, PLAYER_INFO, protocol, out -> {
      out.writeByte(0).writeByte(1).writeLong(id.getMostSignificantBits()).writeLong(id.getLeastSignificantBits());
      VARINT_STRING.encode(out, "Remote");
      out.writeZero(4); // no properties, survival, zero latency, no display name
    }), false);
    send(user, NAMED_ENTITY_SPAWN, roundTrip(CLIENTBOUND, NAMED_ENTITY_SPAWN, protocol, out -> {
      VARINT.encode(out, ID);
      out.writeLong(id.getMostSignificantBits()).writeLong(id.getLeastSignificantBits());
      out.writeZero(24).writeByte(-64).writeByte(32).writeByte(255);
    }), false);
    send(user, PLAYER_INFO, roundTrip(CLIENTBOUND, PLAYER_INFO, protocol, out ->
      out.writeByte(4).writeByte(1).writeLong(id.getMostSignificantBits()).writeLong(id.getLeastSignificantBits())
    ), false);
    user.meta().connection().clientScoreboard().createTeam("remote", "", "", "reset", TeamCollisionRule.NEVER, List.of("Remote"));
    assertFalse(user.meta().connection().serverEntityById(ID).teamAllowsPush(user));
    assertEquals(new Rotation(-90, 45), user.meta().connection().serverEntityById(ID).rotation());
    EntitySpawnEvent spawn = sampledSpawn(user);
    assertEquals(id, spawn.entityUuid());
    assertEquals("Player", spawn.name());
    assertEquals("Remote", spawn.playerName());
  }

  @Test
  void samplesEmbeddedPlayerNamesAndLeavesUnknownProfilesUnnamed() {
    User legacy = client(5);
    UUID id = UUID.randomUUID();
    send(legacy, NAMED_ENTITY_SPAWN, roundTrip(CLIENTBOUND, NAMED_ENTITY_SPAWN, 5, out -> {
      VARINT.encode(out, ID);
      VARINT_STRING.encode(out, id.toString());
      VARINT_STRING.encode(out, "Alex");
      VARINT.encode(out, 0);
      out.writeZero(12 + 2 + 2).writeByte(127);
    }), false);
    assertEquals("Alex", sampledSpawn(legacy).playerName());

    User modern = client(776);
    spawn(modern);
    assertNull(sampledSpawn(modern).playerName());
  }

  @Test
  void horseSpawnPreservesTheTrackedIdentityAndTeamCollisionRule() {
    User user = client(776);
    UUID uuid = UUID.randomUUID();
    var type = EntitySpawnWirePacket.typeByName(776, "horse", true);
    send(user, SPAWN_ENTITY, roundTrip(CLIENTBOUND, SPAWN_ENTITY, 776, out -> {
      VARINT.encode(out, ID);
      out.writeLong(uuid.getMostSignificantBits()).writeLong(uuid.getLeastSignificantBits());
      VARINT.encode(out, type.typeId());
      out.writeDouble(1).writeDouble(64).writeDouble(3).writeZero(5);
    }), false);
    var connection = user.meta().connection();
    var horse = assertInstanceOf(HorseEntity.class, connection.serverEntityById(ID));
    assertEquals(uuid, horse.entityUuid());
    assertNotNull(horse.horseAttachment());
    assertTrue(horse.teamAllowsPush(user));
    connection.clientScoreboard().createTeam("mounts", "", "", "reset", TeamCollisionRule.NEVER, List.of(uuid.toString()));
    assertFalse(horse.teamAllowsPush(user));
  }

  @Test
  void samplesNonPlayerUuidOnlyWhenPresentOnTheSpawnPacket() {
    User modern = client(776);
    UUID uuid = UUID.randomUUID();
    send(modern, SPAWN_ENTITY, roundTrip(CLIENTBOUND, SPAWN_ENTITY, 776, out -> {
      VARINT.encode(out, ID);
      out.writeLong(uuid.getMostSignificantBits()).writeLong(uuid.getLeastSignificantBits());
      VARINT.encode(out, 53);
      out.writeDouble(1).writeDouble(64).writeDouble(3).writeZero(5);
    }), false);
    EntitySpawnEvent spawn = sampledSpawn(modern);
    assertEquals(uuid, spawn.entityUuid());
    assertNull(spawn.playerName());

    User legacy = client(47);
    send(legacy, SPAWN_ENTITY_LIVING, roundTrip(CLIENTBOUND, SPAWN_ENTITY_LIVING, 47, out -> {
      VARINT.encode(out, ID);
      out.writeByte(54).writeInt(32).writeInt(2048).writeInt(96);
      out.writeZero(9).writeByte(127);
    }), false);
    assertNull(sampledSpawn(legacy).entityUuid());
  }

  private EntitySpawnEvent sampledSpawn(User user) {
    List<Event> events = new ArrayList<>();
    SampleTypes.emitEntitySpawn(user.meta().connection().serverEntityById(ID), events::add);
    return assertInstanceOf(EntitySpawnEvent.class, events.get(0));
  }

  @Test
  void spawnMoveTeleportAndMoveAdvanceOnlyOnTheirOwnAcknowledgements() {
    for (int protocol : new int[]{47, 776}) {
      User user = client(protocol);
      Entity entity = spawn(user);
      entity.setResponseTracingEnabled(true);
      entity.clientSynchronized = false;
      int scale = protocol == 47 ? 32 : 4096;
      assertEquals(-12.5, entity.immediateServerPosition.getX());

      var first = send(user, REL_ENTITY_MOVE, move(protocol, REL_ENTITY_MOVE, ID, scale / 2), false);
      assertEquals(-12, entity.immediateServerPosition.getX());
      Server absoluteType = protocol == 47 ? ENTITY_TELEPORT : ENTITY_POSITION_SYNC;
      var teleport = absolute(protocol, absoluteType, -4.25);
      var second = send(user, absoluteType, teleport, false);
      assertEquals(-4.25, entity.immediateServerPosition.getX());
      ((MutableEntityPositionUpdate) teleport).setPosition(new Position(99, 99, 99));
      var third = send(user, REL_ENTITY_MOVE_LOOK, move(protocol, REL_ENTITY_MOVE_LOOK, ID, -1), false);
      double end = -4.25 - 1.0 / scale;
      assertEquals(end, entity.immediateServerPosition.getX());
      assertEquals(64, entity.immediateServerPosition.getY());
      assertEquals(-12.5 * scale, entity.serverPosX);
      assertEquals(0, entity.position.newPosRotationIncrements);
      assertEquals(3, entity.pendingFeedbackPackets());

      acknowledge(user, first, REL_ENTITY_MOVE);
      assertEquals(-12, entity.position.newPosX);
      assertFalse(entity.clientSynchronized);
      acknowledge(user, second, absoluteType);
      assertEquals(-4.25, entity.position.newPosX);
      assertTrue(entity.clientSynchronized);
      acknowledge(user, third, REL_ENTITY_MOVE_LOOK);
      assertEquals(end, entity.position.newPosX);
      assertEquals(0, entity.pendingFeedbackPackets());
      for (int tick = 0; tick < 3; tick++) entity.onUpdate();
      assertEquals(new Rotation(7 * 360f / 256, 12 * 360f / 256), entity.rotation());
    }
  }

  @Test
  void historicalReachUsesRecordedInterpolationWithoutMovingTheTrackedEntity() {
    Entity entity = spawn(client(775));
    entity.setPositionAndRotationEntityLiving(-9.5, 65.5, 3, 3);
    entity.setAlternativeYPosition(67);
    entity.onUpdate();
    var livePosition = entity.position;
    var liveBox = entity.boundingBox();
    var history = entity.positionHistory.back(0);
    int historySize = entity.positionHistory.size();
    assertEquals(3, history.newPosRotationIncrements);
    for (int step = 0; step <= 3; step++) {
      var box = entity.historicalHitbox(history, step, true);
      assertEquals(-12.5 + step + entity.typeData().size().width() / 2.0, box.maxX);
      assertEquals(64 + step * 0.5, box.minY);
      assertEquals(64.0 + step + entity.typeData().size().height(), box.maxY);
    }
    assertSame(livePosition, entity.position);
    assertSame(liveBox, entity.boundingBox());
    assertSame(history, entity.positionHistory.back(0));
    assertEquals(historySize, entity.positionHistory.size());
    assertEquals(1, entity.ticksAlive);
    assertEquals(-11.5, entity.position.posX);
    assertEquals(2, entity.position.newPosRotationIncrements);
    assertEquals(65.0, entity.alternativePosition.posY);
  }

  @Test
  void deathStatusWaitsForItsOwnAcknowledgementAndOnlyUpdatesTheOriginalEntity() {
    for (int protocol : new int[]{47, 776}) {
      User user = client(protocol);
      Entity original = spawn(user);
      original.health = 18f;
      original.setResponseTracingEnabled(true);
      var movement = send(user, REL_ENTITY_MOVE, move(protocol, REL_ENTITY_MOVE, ID, 1), false);
      var status = roundTrip(CLIENTBOUND, ENTITY_STATUS, protocol, out -> out.writeInt(ID).writeByte(3));
      var death = send(user, ENTITY_STATUS, status, false);
      assertEquals(2, original.pendingFeedbackPackets());
      assertEquals(18f, original.health);
      assertFalse(original.fakeDead);

      acknowledge(user, movement, REL_ENTITY_MOVE);
      assertEquals(1, original.pendingFeedbackPackets());
      assertEquals(18f, original.health);
      assertFalse(original.fakeDead);

      Entity replacement = spawn(user);
      replacement.health = 20f;
      acknowledge(user, death, ENTITY_STATUS);
      assertEquals(0, original.pendingFeedbackPackets());
      assertEquals(0f, original.health);
      assertTrue(original.fakeDead);
      assertEquals(20f, replacement.health);
      assertFalse(replacement.fakeDead);
    }
  }

  @Test
  void relativeTeleportCannotResolveAPistonPushOnTheSameAxis() {
    User user = client(776);
    user.meta().movement().setPast(TELEPORT, 5);
    Entity entity = spawn(user);
    entity.setResponseTracingEnabled(true);
    user.meta().connection().entityPistons.start(new BlockPosition(-14, 64, 3), Direction.EAST, true, false, false);
    Packet tick = WirePackets.createPlayPacket(CLIENT_TICK_END, 776);
    for (int i = 0; i < 2; i++) PacketEventBus.dispatch(new PacketReceiveEvent(user, tick));
    assertTrue(entity.pistonPositionUncertain());

    Packet relative = roundTrip(CLIENTBOUND, ENTITY_TELEPORT, 776, out -> {
      VARINT.encode(out, ID);
      out.writeDouble(1).writeDouble(64).writeDouble(3);
      out.writeZero(24 + 8);
      out.writeInt(1).writeBoolean(false); // relative X
    });
    acknowledge(user, send(user, ENTITY_TELEPORT, relative, false), ENTITY_TELEPORT);
    for (int i = 0; i < 3; i++) PacketEventBus.dispatch(new PacketReceiveEvent(user, tick));
    assertTrue(entity.pistonPositionUncertain());

    Packet sync = absolute(776, ENTITY_POSITION_SYNC, -11.5);
    acknowledge(user, send(user, ENTITY_POSITION_SYNC, sync, false), ENTITY_POSITION_SYNC);
    assertTrue(entity.pistonPositionUncertain());
    for (int i = 0; i < 3; i++) PacketEventBus.dispatch(new PacketReceiveEvent(user, tick));
    assertFalse(entity.pistonPositionUncertain());
  }

  @Test
  void syncReseedsBothBasesAndRelativeTeleportUsesTheLastSentTarget() {
    User user = client(776);
    Entity entity = spawn(user);
    entity.setResponseTracingEnabled(true);
    double x = -5.0001;
    var sync = absolute(776, ENTITY_POSITION_SYNC, x);
    var first = send(user, ENTITY_POSITION_SYNC, sync, false);
    var second = send(user, REL_ENTITY_MOVE, move(776, REL_ENTITY_MOVE, ID, 1), false);
    double moved = (Math.round(x * 4096) + 1) / 4096.0;
    assertEquals(moved, entity.immediateServerPosition.getX());
    var relativeTeleport = roundTrip(CLIENTBOUND, ENTITY_TELEPORT, 776, out -> {
      VARINT.encode(out, ID);
      out.writeDouble(2).writeDouble(65).writeDouble(-3);
      out.writeZero(24 + 8);
      out.writeInt(1).writeBoolean(false); // Relative X only
    });
    var third = send(user, ENTITY_TELEPORT, relativeTeleport, false);
    assertEquals(moved + 2, entity.immediateServerPosition.getX());
    assertEquals(65, entity.immediateServerPosition.getY());
    assertEquals(-12.5, entity.position.posX);
    acknowledge(user, first, ENTITY_POSITION_SYNC);
    assertEquals(x, entity.position.newPosX);
    acknowledge(user, second, REL_ENTITY_MOVE);
    assertEquals(moved, entity.position.newPosX);
    acknowledge(user, third, ENTITY_TELEPORT);
    assertEquals(moved + 2, entity.position.newPosX);
    assertEquals(-3, entity.position.newPosZ);

    // Modern teleports move the interpolation target. Relative moves still use the last codec base.
    var nextMove = send(user, REL_ENTITY_MOVE, move(776, REL_ENTITY_MOVE, ID, 2), false);
    double nextX = moved + 2.0 / 4096;
    assertEquals(nextX, entity.immediateServerPosition.getX());
    acknowledge(user, nextMove, REL_ENTITY_MOVE);
    assertEquals(nextX, entity.position.newPosX);
  }

  @Test
  void positionSyncAndRelativeTeleportUseTheConfirmedRotationTarget() {
    User user = client(776);
    Entity entity = spawn(user);
    entity.setResponseTracingEnabled(true);
    Packet sync = roundTrip(CLIENTBOUND, ENTITY_POSITION_SYNC, 776, out -> {
      VARINT.encode(out, ID);
      out.writeDouble(-12.5).writeDouble(64).writeDouble(3).writeZero(24);
      out.writeFloat(90).writeFloat(-30).writeBoolean(false);
    });
    Packet teleport = roundTrip(CLIENTBOUND, ENTITY_TELEPORT, 776, out -> {
      VARINT.encode(out, ID);
      out.writeDouble(100).writeDouble(64).writeDouble(3).writeZero(24);
      out.writeFloat(15).writeFloat(20).writeInt(8).writeBoolean(false); // Relative yaw only.
    });
    var first = send(user, ENTITY_POSITION_SYNC, sync, false);
    var second = send(user, ENTITY_TELEPORT, teleport, false);
    assertEquals(Rotation.zero(), entity.rotation());
    acknowledge(user, first, ENTITY_POSITION_SYNC);
    entity.onUpdate();
    assertEquals(new Rotation(30, -10), entity.rotation());
    acknowledge(user, second, ENTITY_TELEPORT);
    assertFalse(entity.isInterpolating());
    assertEquals(new Rotation(105, 20), entity.rotation());
  }

  @Test
  void positionOnlyStepsAfterASnapPreserveTheDisplayedRotation() {
    for (int protocol : new int[]{777, 778}) {
      User user = client(protocol);
      Entity entity = spawn(user);
      Packet sync = roundTrip(CLIENTBOUND, ENTITY_POSITION_SYNC, protocol, out -> {
        VARINT.encode(out, ID);
        out.writeByte(0).writeDouble(100).writeDouble(64).writeDouble(3);
        out.writeFloat(90).writeFloat(-30);
        if (protocol >= 778) out.writeFloat(0);
        out.writeBoolean(true);
      });
      send(user, ENTITY_POSITION_SYNC, sync, false);
      assertEquals(new Rotation(90, -30), entity.rotation());
      Packet steps = roundTrip(CLIENTBOUND, REL_ENTITY_MOVE, protocol, out -> {
        VARINT.encode(out, ID);
        out.writeByte(4);
        if (protocol >= 778) out.writeBoolean(false);
        out.writeByte(1).writeShort(4096).writeZero(4);
        out.writeByte(1).writeShort(4096).writeZero(4);
      });
      send(user, REL_ENTITY_MOVE, steps, false);
      entity.onUpdate();
      assertTrue(entity.position.posX > 100);
      assertEquals(new Rotation(90, -30), entity.rotation());
    }
  }

  @Test
  void steppedMovementDecodesEachStepAndConfirmsTheEndpointOnce() {
    User user = client(777);
    Entity entity = spawn(user);
    var sync = absolute(777, ENTITY_POSITION_SYNC, 1.0001);
    send(user, ENTITY_POSITION_SYNC, sync, false);
    entity.setResponseTracingEnabled(true);
    var movement = roundTrip(CLIENTBOUND, REL_ENTITY_MOVE, 777, out -> {
      VARINT.encode(out, ID);
      VARINT.encode(out, 4); // Two steps
      VARINT.encode(out, 0);
      out.writeShort(1).writeZero(4);
      VARINT.encode(out, 3);
      out.writeShort(-1).writeZero(4);
    });
    var sent = send(user, REL_ENTITY_MOVE, movement, false);
    assertEquals(1.0, entity.immediateServerPosition.getX());
    assertEquals(1.0001, entity.position.newPosX);
    acknowledge(user, sent, REL_ENTITY_MOVE);
    assertEquals(1.0, entity.position.newPosX);
  }

  @Test
  void absoluteStepsKeepTheirDurationsWhenAnotherMoveIsAcknowledgedMidPath() {
    User user = client(777);
    Entity entity = spawn(user);
    entity.setResponseTracingEnabled(true);
    var sync = roundTrip(CLIENTBOUND, ENTITY_POSITION_SYNC, 777, out -> {
      VARINT.encode(out, ID);
      VARINT.encode(out, 1); // Stepped absolute path
      VARINT.encode(out, 3);
      out.writeDouble(-10.5).writeDouble(64).writeDouble(3).writeByte(0);
      out.writeDouble(-10.5).writeDouble(68).writeDouble(3).writeByte(2);
      out.writeDouble(-10.5).writeDouble(68).writeDouble(7).writeByte(2);
      out.writeFloat(0).writeFloat(0).writeBoolean(false);
    });
    var sent = send(user, ENTITY_POSITION_SYNC, sync, false);
    ((MutableEntityPositionUpdate) sync).setPosition(new Position(99, 99, 99));
    entity.onUpdate();
    assertEquals(new Position(-12.5, 64, 3), entity.position.toPosition());
    acknowledge(user, sent, ENTITY_POSITION_SYNC);
    entity.onUpdate();
    assertEquals(new Position(-10.5, 66, 3), entity.position.toPosition());

    var linear = roundTrip(CLIENTBOUND, REL_ENTITY_MOVE_LOOK, 777, out -> {
      VARINT.encode(out, ID);
      out.writeByte(0).writeShort(8192).writeZero(4).writeByte(50).writeByte(0);
    });
    acknowledge(user, send(user, REL_ENTITY_MOVE_LOOK, linear, false), REL_ENTITY_MOVE_LOOK);
    assertEquals(-8.5, entity.position.newPosX);
    entity.onUpdate();
    assertEquals(new Position(-10.5, 68, 4), entity.position.toPosition());
    entity.onUpdate();
    assertEquals(new Position(-10.125, 68, 7), entity.position.toPosition());
    entity.onUpdate();
    assertEquals(new Position(-8.53125, 68, 7), entity.position.toPosition());
    entity.onUpdate();
    assertEquals(new Position(-8.5, 68, 7), entity.position.toPosition());
    assertFalse(entity.isInterpolating());
    var corner = entity.positionHistory.back(2);
    assertEquals(0, corner.newPosRotationIncrements);
    assertEquals(4, corner.posZ);
    assertEquals(68, entity.historicalHitbox(corner, 0, true).minY);
  }

  @Test
  void oneZeroDurationStepIsDistinctFromLinearMovement() {
    User user = client(777);
    for (String name : new String[]{"Zombie", "Allay", "Mannequin", "Shulker"}) {
      var type = new EntityTypeData(name, HitboxSize.playerDefault(), 0, true, 1);
      Entity entity = tracker.processEntitySpawn(user, ID, type, new Position(0.5, 64, 0.5), false);
      var zeroDuration = roundTrip(CLIENTBOUND, REL_ENTITY_MOVE, 777, out -> {
        VARINT.encode(out, ID);
        out.writeByte(2).writeByte(0).writeShort(12288).writeZero(4);
      });
      send(user, REL_ENTITY_MOVE, zeroDuration, false);
      assertEquals(name.equals("Shulker") ? 3.5 : 0.5, entity.position.posX);
      entity.onUpdate();
      assertEquals(3.5, entity.position.posX);
      var linear = roundTrip(CLIENTBOUND, REL_ENTITY_MOVE, 777, out -> {
        VARINT.encode(out, ID);
        out.writeByte(0).writeShort(12288).writeZero(4);
      });
      send(user, REL_ENTITY_MOVE, linear, false);
      entity.onUpdate();
      double expectedX = name.equals("Shulker") ? 6.5 : name.equals("Zombie") ? 4.5 : 5;
      assertEquals(expectedX, entity.position.posX, 1e-6, name);
    }
  }

  @Test
  void snapWhileAPathIsPlayingMovesItsRemainingStepsOnlyWhenTheShiftedTargetIsClear() {
    for (boolean clear : new boolean[]{true, false}) {
      var interpolation = new SteppedEntityInterpolation(2);
      var start = new Position(0, 64, 0);
      var end = new Position(2, 64, 2);
      var path = new EntityPositionPath(true, List.of(
        new EntityPositionPath.Step(new Position(2, 64, 0), 2), new EntityPositionPath.Step(end, 2)));
      interpolation.enqueue(start, path, Rotation.zero());
      Position first = interpolation.tick(1);
      assertEquals(new Position(1, 64, 0), first);
      interpolation.snap(first, first.add(100, 0, 0), Rotation.zero(), shifted -> {
        assertEquals(end.add(100, 0, 0), shifted);
        return clear;
      });
      assertEquals(new Position(clear ? 102 : 2, 64, 0.5), interpolation.tick(1));
    }
  }

  @Test
  void tickRateAndFrozenStepsApplyOnAcknowledgement() {
    User user = client(777);
    Entity player = spawn(user);
    var zombieType = new EntityTypeData("Zombie", HitboxSize.playerDefault(), 154, true, 1);
    Entity zombie = tracker.processEntitySpawn(user, ID + 1, zombieType, new Position(-12.5, 64, 3), false);
    for (Entity target : new Entity[]{player, zombie}) {
      var move = roundTrip(CLIENTBOUND, REL_ENTITY_MOVE, 777, out -> {
        VARINT.encode(out, target.entityId());
        out.writeByte(4);
        out.writeByte(1).writeShort(4096).writeZero(4);
        out.writeByte(3).writeZero(4).writeShort(12288);
      });
      send(user, REL_ENTITY_MOVE, move, false);
    }
    var state = roundTrip(CLIENTBOUND, TICKING_STATE, 777, out -> out.writeFloat(40).writeBoolean(true));
    var stateSent = send(user, TICKING_STATE, state, false);
    assertEquals(1f, user.meta().connection().relativeEntityTickSpeed());
    acknowledge(user, stateSent, TICKING_STATE);
    assertEquals(2f, user.meta().connection().relativeEntityTickSpeed());
    user.meta().movement().setPast(TELEPORT, 5);
    Packet tick = WirePackets.createPlayPacket(CLIENT_TICK_END, 777);
    PacketEventBus.dispatch(new PacketReceiveEvent(user, tick));
    assertEquals(new Position(-11.5, 64, 3), player.position.toPosition());
    assertEquals(new Position(-12.5, 64, 3), zombie.position.toPosition());

    var step = roundTrip(CLIENTBOUND, TICKING_STEP_STATE, 777, out -> VARINT.encode(out, 1));
    acknowledge(user, send(user, TICKING_STEP_STATE, step, false), TICKING_STEP_STATE);
    PacketEventBus.dispatch(new PacketReceiveEvent(user, tick));
    assertEquals(new Position(-11.5, 64, 6), player.position.toPosition());
    assertEquals(new Position(-11.5, 64, 3), zombie.position.toPosition());
    PacketEventBus.dispatch(new PacketReceiveEvent(user, tick));
    assertEquals(new Position(-11.5, 64, 3), zombie.position.toPosition());
  }

  @Test
  void repeatedLookOnlyExtendsThePathWhenTheTargetRotationChanges() {
    User user = client(777);
    Entity entity = spawn(user);
    var move = roundTrip(CLIENTBOUND, REL_ENTITY_MOVE_LOOK, 777, out -> {
      VARINT.encode(out, ID);
      out.writeByte(0).writeShort(8192).writeZero(4).writeByte(50).writeByte(0);
    });
    send(user, REL_ENTITY_MOVE_LOOK, move, false);
    for (int yaw : new int[]{50, 60, 60}) {
      var look = roundTrip(CLIENTBOUND, ENTITY_LOOK, 777, out -> {
        VARINT.encode(out, ID);
        out.writeBoolean(true).writeByte(yaw).writeByte(0);
      });
      send(user, ENTITY_LOOK, look, false);
    }
    send(user, REL_ENTITY_MOVE_LOOK, move, false);
    entity.onUpdate();
    assertEquals(-11.5, entity.position.posX);
    entity.onUpdate();
    assertEquals(-10.5, entity.position.posX);
    entity.onUpdate();
    assertEquals(-9.5, entity.position.posX);
    entity.onUpdate();
    assertEquals(-8.5, entity.position.posX);
    assertFalse(entity.isInterpolating());
  }

  @Test
  void lateAckCannotRewindAnEntityAfterTracingStops() {
    User user = client(47);
    Entity entity = spawn(user);
    entity.setResponseTracingEnabled(true);
    var pending = send(user, ENTITY_TELEPORT, absolute(47, ENTITY_TELEPORT, -5), false);
    entity.setResponseTracingEnabled(false);
    var moved = send(user, REL_ENTITY_MOVE, move(47, REL_ENTITY_MOVE, ID, 32), false);
    assertEquals(1, moved.size());
    acknowledge(user, pending, ENTITY_TELEPORT);
    assertEquals(-4, entity.position.newPosX);
    assertFalse(entity.clientSynchronized);
    assertEquals(0, entity.pendingFeedbackPackets());
  }

  @Test
  void lookOnlyPacketsKeepTheirFeedbackAcrossTheFieldOrderChange() {
    for (int protocol : new int[]{47, 776, 777, 778}) {
      User user = client(protocol);
      Entity entity = spawn(user);
      entity.setResponseTracingEnabled(true);
      var look = roundTrip(CLIENTBOUND, ENTITY_LOOK, protocol, out -> {
        VARINT.encode(out, ID);
        if (protocol >= 777) out.writeBoolean(true);
        out.writeByte(-37).writeByte(64);
        if (protocol < 777) out.writeBoolean(true);
      });
      var packets = send(user, ENTITY_LOOK, look, false);
      assertEquals(0, entity.position.newPosRotationIncrements);
      acknowledge(user, packets, ENTITY_LOOK);
      assertEquals(-12.5, entity.position.newPosX);
      assertTrue(entity.isInterpolating());
      if (protocol < 777) assertEquals(3, entity.position.newPosRotationIncrements);
      assertEquals(Rotation.zero(), entity.rotation());
      int ticks = protocol == 777 ? 2 : 3;
      for (int tick = 1; tick <= ticks; tick++) {
        entity.onUpdate();
        assertEquals(-37 * 360f / 256 * tick / ticks, entity.rotation().yaw(), 1e-5);
        assertEquals(90f * tick / ticks, entity.rotation().pitch(), 1e-5);
      }
    }
  }

  @Test
  void cancelledAndUnknownMovesAreIgnoredAndUntracedMovesApplyImmediately() {
    User user = client(776);
    Entity entity = spawn(user);
    entity.setResponseTracingEnabled(true);
    assertTrue(send(user, ENTITY_TELEPORT, absolute(776, ENTITY_TELEPORT, 80), true).isEmpty());
    var movement = move(776, REL_ENTITY_MOVE, ID, 4096);
    assertTrue(send(user, REL_ENTITY_MOVE, movement, true).isEmpty());
    assertEquals(1, send(user, REL_ENTITY_MOVE, move(776, REL_ENTITY_MOVE, ID + 1, 4096), false).size());
    assertEquals(-12.5, entity.immediateServerPosition.getX());
    assertEquals(0, entity.pendingFeedbackPackets());
    entity.setResponseTracingEnabled(false);
    assertEquals(1, send(user, REL_ENTITY_MOVE, movement, false).size());
    assertEquals(-11.5, entity.position.newPosX);
    assertEquals(-11.5, entity.immediateServerPosition.getX());
    assertFalse(entity.clientSynchronized);
  }

  @Test
  void weighted264InterpolationUsesPlayerThreeTickWindowAndStartImmediatelyCancelsQueuedSteps() {
    User user = client(778);
    Entity player = spawn(user);
    var linear = roundTrip(CLIENTBOUND, REL_ENTITY_MOVE, 778, out -> {
      VARINT.encode(out, ID);
      out.writeByte(1).writeShort(12288).writeZero(4);
    });
    send(user, REL_ENTITY_MOVE, linear, false);
    player.onUpdate();
    assertEquals(-11.5, player.position.posX, 1e-6);
    player.onUpdate();
    assertEquals(-10.5, player.position.posX, 1e-6);
    player.onUpdate();
    assertEquals(-9.5, player.position.posX, 1e-6);
    assertFalse(player.isInterpolating());

    // Start another 3-block linear move, advance 1 tick to -8.5, then interrupt via startImmediately=true.
    send(user, REL_ENTITY_MOVE, linear, false);
    player.onUpdate();
    assertEquals(-8.5, player.position.posX, 1e-6);
    var interrupt = roundTrip(CLIENTBOUND, REL_ENTITY_MOVE_LOOK, 778, out -> {
      VARINT.encode(out, ID);
      out.writeByte(2).writeBoolean(true);
      out.writeByte(1).writeShort(12288).writeZero(4);
      out.writeByte(64).writeByte(0);
    });
    send(user, REL_ENTITY_MOVE_LOOK, interrupt, false);
    player.onUpdate();
    assertEquals(-8.5 + 5.0 / 3.0, player.position.posX, 1e-5);
    player.onUpdate();
    assertEquals(-8.5 + 10.0 / 3.0, player.position.posX, 1e-5);
    player.onUpdate();
    assertEquals(-3.5, player.position.posX, 1e-5);
    assertFalse(player.isInterpolating());

    // Also verify ENTITY_POSITION_SYNC stepped startImmediately=true on protocol 778.
    send(user, REL_ENTITY_MOVE, linear, false);
    player.onUpdate();
    assertEquals(-2.5, player.position.posX, 1e-6);
    var sync = roundTrip(CLIENTBOUND, ENTITY_POSITION_SYNC, 778, out -> {
      VARINT.encode(out, ID);
      out.writeByte(1).writeByte(1);
      out.writeDouble(0.5).writeDouble(64).writeDouble(3).writeByte(2);
      out.writeBoolean(true);
      out.writeFloat(0).writeFloat(0).writeFloat(0).writeBoolean(true);
    });
    send(user, ENTITY_POSITION_SYNC, sync, false);
    player.onUpdate();
    assertEquals(-1.5, player.position.posX, 1e-5);
    player.onUpdate();
    assertEquals(-0.5, player.position.posX, 1e-5);
    player.onUpdate();
    assertEquals(0.5, player.position.posX, 1e-5);
    assertFalse(player.isInterpolating());
  }

  @Test
  void weightedInterpolationDistributesUnequalStepWeightsAcrossInterpolationTicks() {
    var interpolation = new SteppedEntityInterpolation(2, 3, true);
    var path = new EntityPositionPath(true, List.of(
      new EntityPositionPath.Step(new Position(1, 64, 0), 1),
      new EntityPositionPath.Step(new Position(3, 64, 0), 2)));
    interpolation.enqueue(new Position(0, 64, 0), path, Rotation.zero());
    assertEquals(1.0, interpolation.tick(1).getX(), 1e-5);
    assertTrue(interpolation.active());
    assertEquals(2.0, interpolation.tick(1).getX(), 1e-5);
    assertTrue(interpolation.active());
    assertEquals(3.0, interpolation.tick(1).getX(), 1e-5);
    assertFalse(interpolation.active());
  }

  private User client(int protocol) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    UUID uuid = UUID.randomUUID();
    Player player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      case "getUniqueId" -> uuid;
      default -> null;
    });
    User user = UserFactory.createTestUserFor(player, protocol);
    UserRepository.manuallyRegisterUser(player, user);
    players.add(player);
    return user;
  }

  private Entity spawn(User user) {
    var type = new EntityTypeData("Player", HitboxSize.playerDefault(), 105, true, 1);
    return tracker.processEntitySpawn(user, ID, type, new Position(-12.5, 64, 3), true);
  }

  private Packet move(int protocol, Server type, int id, int dx) {
    return roundTrip(CLIENTBOUND, type, protocol, out -> {
      VARINT.encode(out, id);
      if (protocol == 47) out.writeByte(dx).writeZero(2);
      else out.writeShort(dx).writeZero(4);
      if (type == REL_ENTITY_MOVE_LOOK) out.writeByte(7).writeByte(12);
      out.writeBoolean(false);
    });
  }

  private Packet absolute(int protocol, Server type, double x) {
    var packet = (Packet & MutableEntityPositionUpdate) WirePackets.createPlayPacket(type, protocol);
    packet.setEntityId(ID);
    packet.setPosition(new Position(x, 64, 3));
    return packet;
  }

  private List<Packet> send(User user, Server type, Packet packet, boolean cancelled) {
    assertSame(type, packet.type());
    var event = new PacketSendEvent(user, packet, cancelled);
    return PacketEventBus.dispatch(event);
  }

  private void acknowledge(User user, List<Packet> sent, Server type) {
    assertEquals(2, sent.size());
    assertEquals(type, sent.get(0).type());
    var reply = NativeFeedbackTestSupport.acknowledgement(user, sent.get(1));
    PacketEventBus.dispatch(reply);
    assertTrue(reply.isCancelled());
  }
}

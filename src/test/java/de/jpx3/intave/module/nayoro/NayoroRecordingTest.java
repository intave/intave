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

package de.jpx3.intave.module.nayoro;

import ac.intave.samples.event.AttackEvent;
import ac.intave.samples.event.ClickEvent;
import ac.intave.samples.event.EntityInteractEvent;
import ac.intave.samples.event.EntitySpawnEvent;
import ac.intave.samples.event.Event;
import ac.intave.samples.event.FlyStateUpdateEvent;
import ac.intave.samples.event.HeaderEvent;
import ac.intave.samples.event.ItemActionEvent;
import ac.intave.samples.event.MarkerEvent;
import ac.intave.samples.event.PlayerFlyToggleEvent;
import ac.intave.samples.event.PlayerMoveEvent;
import ac.intave.samples.event.TotemPopEvent;
import ac.intave.samples.serial.JsonReader;
import ac.intave.samples.serial.JsonWriter;
import ac.intave.samples.share.Classifier;
import ac.intave.samples.share.Hand;
import ac.intave.samples.share.Item;
import ac.intave.samples.share.Position;
import ac.intave.samples.share.Rotation;
import ac.intave.samples.share.Vector3d;
import com.github.luben.zstd.Zstd;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.nayoro.NayoroEventSubscriptionLinker;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.player.PlayerScoreboardRecorder;
import de.jpx3.intave.module.tracker.player.PlayerVitalsTracker;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.UserFactory;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class NayoroRecordingTest {
  @Test
  void recordingFlagFollowsSinkAttachmentAcrossRestarts() throws Exception {
    var server = Bukkit.class.getDeclaredField("server");
    server.setAccessible(true);
    Server previous = Bukkit.getServer();
    try (NativeFeedbackTestSupport modules = new NativeFeedbackTestSupport()) {
      server.set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
        (proxy, method, args) -> method.getName().equals("isPrimaryThread") ? true : null));
      var nayoro = new Nayoro();
      modules.register(nayoro);
      modules.register(new NayoroEventSubscriptionLinker(null));
      modules.register(new PlayerScoreboardRecorder());
      modules.register(new PlayerVitalsTracker());
      var world = FakeWorldFactory.createWorld(-64, 320);
      var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, 0, 64, 0);
        default -> null;
      });
      var user = UserFactory.createTestUserFor(player, 47);
      assertFalse(nayoro.recordingActiveFor(user));
      for (int i = 0; i < 2; i++) {
        nayoro.enableRecordingFor(user, Classifier.LEGIT, OperationalMode.DISABLE, UUID.randomUUID());
        assertTrue(nayoro.recordingActiveFor(user));
        assertTrue(nayoro.hasRecordSink(user));
        nayoro.disableRecordingFor(user);
        assertFalse(nayoro.recordingActiveFor(user));
        assertFalse(nayoro.hasRecordSink(user));
      }
    } finally {
      server.set(null, previous);
    }
  }

  @Test
  void initialSnapshotIncludesOnlyCrystalsStillPresentInTheOutgoingStream() throws Exception {
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    try (NativeFeedbackTestSupport modules = new NativeFeedbackTestSupport()) {
      modules.register(new NayoroEventSubscriptionLinker(null));
      var world = FakeWorldFactory.createWorld(-64, 320);
      var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, 0, 64, 0);
        default -> null;
      });
      var user = UserFactory.createTestUserFor(player, 47);
      var connection = user.meta().connection();
      var crystal = EntitySpawnWirePacket.typeByName(47, "ender_crystal", false);
      connection.enterServerEntity(Entity.create(11, crystal, false, 47));
      connection.enterClientEntity(Entity.create(12, crystal, false, 47));
      var boat = EntitySpawnWirePacket.typeByName(47, "boat", false);
      connection.enterEntity(Entity.create(13, boat, false, 47));
      try (RecordEventSink sink = new RecordEventSink(new LiveEnvironment(user), output)) {
        sink.setupIfNeeded();
        sink.visit(new AttackEvent(user.entityId(), 11));
      }
    }

    try (JsonReader reader = new JsonReader(new ByteArrayInputStream(output.toByteArray()))) {
      int spawns = 0;
      int attacks = 0;
      Event event;
      while ((event = reader.nextEvent()) != null) {
        if (event instanceof EntitySpawnEvent spawn) {
          assertEquals(11, spawn.id());
          assertEquals(Boolean.TRUE, spawn.initialSnapshot());
          spawns++;
        } else if (event instanceof AttackEvent attack) {
          assertEquals(11, attack.target());
          attacks++;
        }
      }
      assertEquals(1, spawns);
      assertEquals(1, attacks);
    }
  }

  @Test
  void recordingHeaderIdentifiesTheRunningIntaveBuild() throws Exception {
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    try (NativeFeedbackTestSupport modules = new NativeFeedbackTestSupport()) {
      modules.register(new NayoroEventSubscriptionLinker(null));
      var world = FakeWorldFactory.createWorld(-64, 320);
      var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, 0, 64, 0);
        default -> null;
      });
      LiveEnvironment live = new LiveEnvironment(UserFactory.createTestUserFor(player, 776));
      try (RecordEventSink sink = new RecordEventSink(live, output, Classifier.LEGIT)) {
        sink.setupIfNeeded();
      }
    }

    try (JsonReader reader = new JsonReader(new ByteArrayInputStream(output.toByteArray()))) {
      HeaderEvent header = assertInstanceOf(HeaderEvent.class, reader.nextEvent());
      assertEquals(Classifier.LEGIT, header.classifier());
      assertEquals(IntavePlugin.fullVersion(), header.intaveVersion());
      String jar = System.getProperty("intave.test.shadedJar");
      if (jar == null) {
        assertNull(header.intaveJarHash());
      } else {
        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
        try (var input = new DigestInputStream(Resources.resourceFromFile(new File(jar)).read(), sha256)) {
          assertTrue(input.transferTo(OutputStream.nullOutputStream()) > 0);
        }
        assertEquals(HexFormat.of().formatHex(sha256.digest()), header.intaveJarHash());
      }
    }
  }

  @Test
  void liveRecordingWriterRoundTripsNayoroEvents() throws Exception {
    UUID recordingId = UUID.randomUUID();
    HeaderEvent header = new HeaderEvent(
      recordingId, "test", Classifier.LEGIT, 1_786_320_000_000L
    );
    AttackEvent attack = new AttackEvent(8, 13, 0.75F);
    attack.withOffset(20);
    ClickEvent click = new ClickEvent(Hand.OFF_HAND);
    click.withOffset(5);
    EntityInteractEvent interaction = new EntityInteractEvent(
      8, 21, EntityInteractEvent.Action.INTERACT_AT,
      Hand.MAIN_HAND, new Vector3d(0.25, 0.5, 0.75)
    );
    interaction.withOffset(7);
    PlayerMoveEvent movement = PlayerMoveEvent.create(
      1, -1,
      new Position(12.5, 64, -3.25), new Rotation(90, 10),
      true, true, false, false, false, true, false, true,
      true, false, "CROUCHING"
    );
    movement.withOffset(50);
    PlayerFlyToggleEvent flyToggle = new PlayerFlyToggleEvent(true);
    flyToggle.withOffset(10);
    FlyStateUpdateEvent flightState = new FlyStateUpdateEvent(false, 0.05F, "SURVIVAL", true, false);
    flightState.withOffset(2);
    TotemPopEvent totemPop = new TotemPopEvent(21);
    totemPop.withOffset(4);
    UUID markerId = UUID.randomUUID();
    MarkerEvent marker = new MarkerEvent(markerId);
    marker.withOffset(60_000);
    ItemActionEvent itemAction = new ItemActionEvent(
      ItemActionEvent.Action.STAB, Hand.MAIN_HAND, Item.air(), 0.5F
    );
    itemAction.withOffset(3);

    ByteArrayOutputStream output = new ByteArrayOutputStream();
    try (JsonWriter writer = RecordEventSink.openWriter(output)) {
      header.accept(writer);
      attack.accept(writer);
      click.accept(writer);
      interaction.accept(writer);
      movement.accept(writer);
      writer.flush();
      flyToggle.accept(writer);
      flightState.accept(writer);
      totemPop.accept(writer);
      marker.accept(writer);
      itemAction.accept(writer);
    }

    byte[] recording = output.toByteArray();
    assertTrue(recording.length > 4);
    assertEquals(0x28, recording[0] & 0xff);
    assertEquals(0xb5, recording[1] & 0xff);
    assertEquals(0x2f, recording[2] & 0xff);
    assertEquals(0xfd, recording[3] & 0xff);
    assertEquals(recording.length, Zstd.findFrameCompressedSize(recording), "Flush must keep the Zstd frame open");

    try (JsonReader reader = new JsonReader(new ByteArrayInputStream(recording))) {
      HeaderEvent decodedHeader = assertInstanceOf(HeaderEvent.class, reader.nextEvent());
      assertEquals(recordingId, decodedHeader.id());
      assertEquals("test", decodedHeader.licenseName());
      assertEquals(Classifier.LEGIT, decodedHeader.classifier());

      AttackEvent decodedAttack = assertInstanceOf(AttackEvent.class, reader.nextEvent());
      assertEquals(8, decodedAttack.source());
      assertEquals(13, decodedAttack.target());
      assertEquals(0.75F, decodedAttack.attackStrength());
      assertEquals(20, decodedAttack.offset());

      ClickEvent decodedClick = assertInstanceOf(ClickEvent.class, reader.nextEvent());
      assertEquals(Hand.OFF_HAND, decodedClick.hand());
      assertEquals(5, decodedClick.offset());

      EntityInteractEvent decodedInteraction = assertInstanceOf(
        EntityInteractEvent.class, reader.nextEvent()
      );
      assertEquals(8, decodedInteraction.source());
      assertEquals(21, decodedInteraction.target());
      assertEquals(EntityInteractEvent.Action.INTERACT_AT, decodedInteraction.action());
      assertEquals(Hand.MAIN_HAND, decodedInteraction.hand());
      assertEquals(new Vector3d(0.25, 0.5, 0.75), decodedInteraction.hitPosition());
      assertEquals(7, decodedInteraction.offset());

      Event decodedMovement = reader.nextEvent();
      assertEquals(movement, decodedMovement);
      assertEquals(50, decodedMovement.offset());
      PlayerFlyToggleEvent decodedFlyToggle = assertInstanceOf(
        PlayerFlyToggleEvent.class, reader.nextEvent()
      );
      assertTrue(decodedFlyToggle.isFlying());
      assertEquals(10, decodedFlyToggle.offset());
      FlyStateUpdateEvent decodedFlightState = assertInstanceOf(
        FlyStateUpdateEvent.class, reader.nextEvent()
      );
      assertFalse(decodedFlightState.allowFlight());
      assertEquals(0.05F, decodedFlightState.flySpeed());
      assertEquals("SURVIVAL", decodedFlightState.gameMode());
      assertTrue(decodedFlightState.clientFlying());
      assertFalse(decodedFlightState.serverFlying());
      assertEquals(2, decodedFlightState.offset());
      TotemPopEvent decodedTotemPop = assertInstanceOf(
        TotemPopEvent.class, reader.nextEvent()
      );
      assertEquals(21, decodedTotemPop.entityId());
      assertEquals(4, decodedTotemPop.offset());
      MarkerEvent decodedMarker = assertInstanceOf(MarkerEvent.class, reader.nextEvent());
      assertEquals(markerId, decodedMarker.uuid());
      assertEquals(60_000, decodedMarker.offset());
      ItemActionEvent decodedItemAction = assertInstanceOf(
        ItemActionEvent.class, reader.nextEvent()
      );
      assertEquals(ItemActionEvent.Action.STAB, decodedItemAction.action());
      assertEquals(Hand.MAIN_HAND, decodedItemAction.hand());
      assertEquals("AIR", decodedItemAction.item().type());
      assertEquals(0.5F, decodedItemAction.attackStrength());
      assertEquals(3, decodedItemAction.offset());
      assertNull(reader.nextEvent());
    }
  }
}

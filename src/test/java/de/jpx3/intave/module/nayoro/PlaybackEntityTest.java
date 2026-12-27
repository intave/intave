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

package de.jpx3.intave.module.nayoro;

import ac.intave.samples.event.*;
import ac.intave.samples.event.EntityEquipmentEvent.Slot;
import ac.intave.samples.share.Hand;
import ac.intave.samples.share.HitboxSize;
import ac.intave.samples.share.Item;
import ac.intave.samples.share.ItemCategory;
import ac.intave.samples.share.Position;
import ac.intave.samples.share.Rotation;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.nayoro.NayoroEventSubscriptionLinker;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.*;

final class PlaybackEntityTest {
  @Test
  void preservesInitialEntityStateThenResetsItOnRemovalAndWorldChange() throws Exception {
    try (NativeFeedbackTestSupport modules = new NativeFeedbackTestSupport()) {
      modules.register(new NayoroEventSubscriptionLinker(null));
      var world = FakeWorldFactory.createWorld((name, args) -> null);
      var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, 0, 64, 0);
        default -> null;
      });
      User user = UserFactory.createTestUserFor(player, 776);
      HitboxSize crouching = HitboxSize.of(0.6F, 1.5F);
      EntityTypeData type = new EntityTypeData("Player", SampleTypes.hitboxSize(crouching), 1, true, 0);
      Entity target = new Entity(7, type, true) {
        @Override
        public String playerName() {
          return "Remote";
        }

        @Override
        public de.jpx3.intave.share.Rotation rotation() {
          return new de.jpx3.intave.share.Rotation(-90, 15);
        }

        @Override
        public PlayerHand blockingHand() {
          return PlayerHand.OFF_HAND;
        }
      };
      target.position.posY = 64;
      user.meta().connection().enterEntity(target);
      user.meta().connection().tracedEntities().add(target);

      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      LiveEnvironment live = new LiveEnvironment(user);
      Item sword = new Item("IRON_SWORD", 1, ItemCategory.SWORD, false, 6, 0, 0.5F);
      assertEquals(target.rotation(), live.rotationOf(7));
      try (RecordEventSink sink = new RecordEventSink(live, bytes)) {
        sink.setupIfNeeded();
        new EntityEquipmentEvent(8, Slot.MAIN_HAND, sword).accept(sink);
        new EntitySwingEvent(8, Hand.MAIN_HAND).accept(sink);
        new EntityShieldBlockingEvent(8, Hand.MAIN_HAND).accept(sink);
        new EntitySizeChangeEvent(8, crouching).accept(sink);
        new EntityEquipmentEvent(7, Slot.MAIN_HAND, sword).accept(sink);
        new EntitySwingEvent(7, Hand.MAIN_HAND).accept(sink);
        new EntityEquipmentEvent(7, Slot.MAIN_HAND, null).accept(sink);
        new EntityEquipmentEvent(7, Slot.OFF_HAND, sword).accept(sink);
        new EntitySizeChangeEvent(7, HitboxSize.playerDefault()).accept(sink);
        new EntityMoveEvent(7, 1, new Position(0.25, 0, 0), Rotation.ZERO, true).accept(sink);
        new EntityMoveEvent(7, 8, Position.ZERO, new Rotation(30, 0), true).accept(sink);
        new EntityMoveEvent(7, 16, Position.ZERO, new Rotation(0, -45), true).accept(sink);
        new EntityShieldBlockingEvent(7, null).accept(sink);
        new EntityShieldBlockingEvent(7, Hand.MAIN_HAND).accept(sink);
        new EntityRemoveEvent(7).accept(sink);
        new EntitySwingEvent(7, Hand.OFF_HAND).accept(sink);
        new EntityEquipmentEvent(7, Slot.OFF_HAND, null).accept(sink);
        new EntitySizeChangeEvent(7, crouching).accept(sink);
        new EntityShieldBlockingEvent(7, Hand.OFF_HAND).accept(sink);
        new EntitySpawnEvent(null, 7, "Player", HitboxSize.playerDefault(), null, Position.ZERO).accept(sink);
        new WorldChangeEvent("world", "nether").accept(sink);
        new EntityEquipmentEvent(7, Slot.MAIN_HAND, sword).accept(sink);
        new EntitySwingEvent(7, Hand.MAIN_HAND).accept(sink);
        new EntityShieldBlockingEvent(7, Hand.MAIN_HAND).accept(sink);
      }

      Playback playback = new InstantPlayback(new ByteArrayInputStream(bytes.toByteArray()), Runnable::run);
      try {
        step(playback, PlayerInitEvent.class);
        step(playback, PropertiesEvent.class);
        assertEquals("Remote", step(playback, EntitySpawnEvent.class).playerName());
        assertTrue(playback.entities().contains(7));
        assertEquals(1.5F, playback.hitboxSizeOf(7).height());
        EntityMoveEvent initial = step(playback, EntityMoveEvent.class);
        assertTrue(initial.applyYaw() && initial.applyPitch());
        assertFalse(initial.applyX() || initial.applyY() || initial.applyZ());
        assertEquals(new Rotation(-90, 15), initial.rotation());
        assertEquals(target.rotation(), playback.rotationOf(7));
        assertFalse(playback.entityMoved(7, 0.01));
        step(playback, EntityShieldBlockingEvent.class);
        assertEquals(PlayerHand.OFF_HAND, playback.blockingHand(7));
        step(playback, EntityEquipmentEvent.class);
        assertEquals("IRON_SWORD", playback.equipment(7, Slot.MAIN_HAND).type());
        assertEquals(Hand.MAIN_HAND, step(playback, EntitySwingEvent.class).hand());
        assertEquals(0.5F, playback.equipment(7, Slot.MAIN_HAND).durabilityFraction());
        step(playback, EntityEquipmentEvent.class);
        assertNull(playback.equipment(7, Slot.MAIN_HAND));
        step(playback, EntityEquipmentEvent.class);
        assertEquals("IRON_SWORD", playback.equipment(7, Slot.OFF_HAND).type());
        step(playback, EntitySizeChangeEvent.class);
        assertEquals(1.8F, playback.hitboxSizeOf(7).height());
        assertTrue(playback.isShieldRaised(7));
        assertEquals(initial.rotation(), step(playback, EntityMoveEvent.class).rotation());
        assertEquals(64, playback.positionOf(7).getY());
        assertTrue(playback.inSight(7));
        assertTrue(playback.entityMoved(7, 0.25));
        assertEquals(new Rotation(30, 15), step(playback, EntityMoveEvent.class).rotation());
        assertEquals(new Rotation(30, -45), step(playback, EntityMoveEvent.class).rotation());
        assertEquals(new Rotation(30, -45), SampleTypes.rotation(playback.rotationOf(7)));
        step(playback, EntityShieldBlockingEvent.class);
        assertFalse(playback.isShieldRaised(7));
        step(playback, EntityShieldBlockingEvent.class);
        assertEquals(PlayerHand.MAIN_HAND, playback.blockingHand(7));
        step(playback, EntityRemoveEvent.class);
        assertNull(playback.equipment(7, Slot.OFF_HAND));
        assertNull(playback.positionOf(7));
        assertNull(playback.rotationOf(7));
        assertNull(playback.hitboxSizeOf(7));
        assertFalse(playback.isShieldRaised(7));
        assertNull(step(playback, EntitySpawnEvent.class).playerName());
        assertNull(playback.equipment(7, Slot.OFF_HAND));
        assertEquals(Rotation.ZERO, SampleTypes.rotation(playback.rotationOf(7)));
        assertFalse(playback.isShieldRaised(7));
        assertFalse(playback.inSight(7));
        assertFalse(playback.entityMoved(7, 0.25));
        step(playback, WorldChangeEvent.class);
        assertTrue(playback.entities().isEmpty());
        assertNull(playback.rotationOf(7));
        assertNull(playback.hitboxSizeOf(7));
        assertNull(playback.nextEvent());
      } finally {
        playback.closeRecording();
      }
    }
  }

  private static <T extends Event> T step(Playback playback, Class<T> type) {
    T event = assertInstanceOf(type, playback.nextEvent());
    playback.visitSelect(event);
    return event;
  }
}

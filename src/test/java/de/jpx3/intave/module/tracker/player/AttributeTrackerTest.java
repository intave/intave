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

package de.jpx3.intave.module.tracker.player;

import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.mutable.MutableEntityAttributesPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.module.feedback.NativeFeedbackTestSupport.acknowledgement;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.UPDATE_ATTRIBUTES;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.player.attribute.AttributeType.*;
import static org.junit.jupiter.api.Assertions.*;

final class AttributeTrackerTest {
  @Test
  void appliesOnlyThePlayersAcknowledgedSnapshotsAcrossClientAndServerVersions() throws Exception {
    try (NativeFeedbackTestSupport feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new AttributeTracker());
      for (MinecraftVersion server : List.of(MinecraftVersions.VER1_8_0, MinecraftVersions.VER1_16_0, MinecraftVersions.VER26_3)) {
        MinecraftVersion.setCurrent(server);
        for (int protocol : new int[]{5, 47, 107, 108, 735, 755, 765, 766, 767, 776, 777}) {
          var world = FakeWorldFactory.createWorld((name, args) -> null);
          UUID id = UUID.randomUUID();
          var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
            case "getWorld" -> world;
            case "getLocation" -> new Location(world, 0, 64, 0);
            case "getUniqueId" -> id;
            case "getEntityId" -> 12;
            default -> null;
          });
          User user = UserFactory.createTestUserFor(player, protocol);
          UserRepository.manuallyRegisterUser(player, user);
          try {
            verifyUpdates(user, protocol);
          } finally {
            UserRepository.unregisterUser(player);
          }
        }
      }
    }
  }

  private static void verifyUpdates(User user, int protocol) {
    var abilities = user.meta().abilities();
    var movement = user.meta().movement();
    for (AttributeType type : List.of(MOVEMENT_SPEED, MAX_HEALTH, KNOCKBACK_RESISTANCE, ATTACK_DAMAGE)) {
      assertTrue(abilities.hasAttribute(type), type.name());
    }
    assertEquals(protocol >= 107, abilities.hasAttribute(ATTACK_SPEED));
    assertEquals(protocol >= 107, abilities.hasAttribute(ARMOR));
    assertEquals(protocol >= 108, abilities.hasAttribute(ARMOR_TOUGHNESS));
    for (AttributeType type : List.of(SCALE, GRAVITY, STEP_HEIGHT, JUMP_STRENGTH, BLOCK_INTERACTION_RANGE, ENTITY_INTERACTION_RANGE)) {
      assertEquals(protocol >= 766, abilities.hasAttribute(type), type.name());
    }
    for (AttributeType type : List.of(SNEAKING_SPEED, MOVEMENT_EFFICIENCY, WATER_MOVEMENT_EFFICIENCY)) {
      assertEquals(protocol >= 767, abilities.hasAttribute(type), type.name());
    }
    for (AttributeType type : List.of(AIR_DRAG_MODIFIER, BOUNCINESS, FRICTION_MODIFIER)) {
      assertEquals(protocol >= 776, abilities.hasAttribute(type), type.name());
    }
    assertNull(abilities.findWireAttribute("plugin:movement_speed"));
    assertEquals(protocol < 735, abilities.findWireAttribute("GENERIC.MOVEMENTSPEED") != null);
    assertEquals(protocol >= 735 && protocol < 768, abilities.findWireAttribute("minecraft:generic.movement_speed") != null);
    assertEquals(protocol >= 768, abilities.findWireAttribute("minecraft:movement_speed") != null);
    double initialSpeed = abilities.attributeValue(MOVEMENT_SPEED);
    MutableEntityAttributesPacket boost = movementSpeed(protocol, true, 0.25);
    boost.setEntityId(15);
    assertEquals(1, dispatch(user, boost, false).size());
    boost.setEntityId(user.entityId());
    assertTrue(dispatch(user, boost, true).isEmpty());
    assertEquals(0, user.meta().connection().feedbackQueue().size());

    List<Packet> first = dispatch(user, boost, false);
    // A later packet edit cannot change what the tracker already queued.
    boost.setAttributes(Collections.emptyList());
    List<Packet> second = dispatch(user, movementSpeed(protocol, false, 0.4), false);
    assertEquals(2, first.size());
    assertEquals(2, second.size());
    assertEquals(initialSpeed, abilities.attributeValue(MOVEMENT_SPEED));
    assertFalse(movement.hasSprintSpeed);

    PacketEventBus.dispatch(acknowledgement(user, first.get(1)));
    assertEquals(0.325, abilities.attributeValue(MOVEMENT_SPEED), 1e-12);
    assertTrue(movement.hasSprintSpeed);
    PacketEventBus.dispatch(acknowledgement(user, second.get(1)));
    assertEquals(0.4, abilities.attributeValue(MOVEMENT_SPEED));
    assertFalse(movement.hasSprintSpeed);
    assertEquals(0, user.meta().connection().feedbackQueue().size());

    if (protocol == 755) {
      MutableEntityAttributesPacket health = roundTrip(CLIENTBOUND, UPDATE_ATTRIBUTES, protocol, out -> {
        VARINT.encode(out, 12);
        VARINT.encode(out, 2);
        VARINT_STRING.encode(out, "plugin:movement_speed");
        out.writeDouble(100).writeByte(0);
        VARINT_STRING.encode(out, "minecraft:generic.max_health");
        out.writeDouble(30).writeByte(0);
      });
      var sent = dispatch(user, health, false);
      assertEquals(20, abilities.maxHealth());
      PacketEventBus.dispatch(acknowledgement(user, sent.get(1)));
      assertEquals(30, abilities.maxHealth());
      assertEquals(0.4, abilities.attributeValue(MOVEMENT_SPEED));
    }
    if (protocol >= 766) {
      MutableEntityAttributesPacket scale = roundTrip(CLIENTBOUND, UPDATE_ATTRIBUTES, protocol, out -> {
        VARINT.encode(out, 12);
        VARINT.encode(out, 1);
        int scaleId = protocol == 766 ? 19 : protocol == 767 ? 24 : 30;
        VARINT.encode(out, scaleId);
        out.writeDouble(1.5).writeByte(0);
      });
      var sent = dispatch(user, scale, false);
      assertEquals(1.0, abilities.scale());
      assertEquals(0.6F, movement.boundingBox().width());
      PacketEventBus.dispatch(acknowledgement(user, sent.get(1)));
      assertEquals(1.5, abilities.scale());
      assertEquals(0.6F * 1.5F, movement.boundingBox().width());
      assertEquals(1.8F * 1.5F, movement.height());
      assertEquals(1.62F * 1.5F, movement.eyeHeight());
    }
  }

  private static List<Packet> dispatch(User user, MutableEntityAttributesPacket packet, boolean cancelled) {
    PacketSendEvent event = new PacketSendEvent(user, packet, cancelled);
    return PacketEventBus.dispatch(event);
  }

  private static MutableEntityAttributesPacket movementSpeed(int protocol, boolean sprint, double base) {
    return roundTrip(CLIENTBOUND, UPDATE_ATTRIBUTES, protocol, out -> {
      if (protocol == 5) out.writeInt(12);
      else VARINT.encode(out, 12);
      if (protocol < 755) out.writeInt(1);
      else VARINT.encode(out, 1);
      if (protocol < 735) VARINT_STRING.encode(out, "generic.movementSpeed");
      else if (protocol < 766) VARINT_STRING.encode(out, "minecraft:generic.movement_speed");
      else VARINT.encode(out, protocol == 766 ? 17 : protocol == 767 ? 21 : 26);
      out.writeDouble(base);
      if (protocol == 5) out.writeShort(sprint ? 1 : 0);
      else VARINT.encode(out, sprint ? 1 : 0);
      if (sprint) {
        if (protocol < 767) out.writeLong(0x662a6b8dda3e4c1cL).writeLong(0x881396ea6097278dL);
        else VARINT_STRING.encode(out, "minecraft:sprinting");
        out.writeDouble(0.3).writeByte(2);
      }
    });
  }
}

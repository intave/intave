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

import de.jpx3.intave.check.interaction.InteractionTestSupport;
import de.jpx3.intave.check.interaction.interaction.EntityInteractionCheck;
import de.jpx3.intave.check.interaction.interaction.FastStab;
import de.jpx3.intave.entity.size.HitboxSize;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.item.ItemComponentPatch;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.dispatch.AttackDispatcher;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.EntityTracker;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityAttributesPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityUsePacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerActionPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInputPacket;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.player.attribute.Attribute;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import org.bukkit.configuration.MemoryConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.UPDATE_ATTRIBUTES;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.share.PlayerHand.*;
import static org.junit.jupiter.api.Assertions.*;

/** Exercise the gameplay checks alongside the independently enforced packet order. */
final class ClientActionPacketTest extends ProtocolPacketTestBase {
  @Test
  void glideCannotAccumulatePointsTowardsTheConstraintsThreshold() {
    var user = user(779);
    var commands = new MemoryConfiguration();
    commands.set("10", "ban test");
    check.configuration().setSettings(Map.of("thresholds", commands));
    var report = new ElytraInput(user, check).buildViolation(user, true, true);
    assertEquals("applicable-thresholds.elytra-input", report.threshold());
    assertTrue(check.configuration().settings().thresholdsBy(report.threshold()).isEmpty());
    assertTrue(check.configuration().settings().thresholdsBy("thresholds").containsKey(10));
  }

  @Test
  void glideRequiresAJumpEdgeOnlyOnceInputHistoryIsKnown() {
    for (int protocol = 768; protocol <= 779; protocol++) {
      var user = user(protocol);
      var glide = new ElytraInput(user, check);
      var order = new Constraints(user, check);
      linker.linkSubscriptionsIn(order);
      linker.linkSubscriptionsIn(glide);
      int before = reports;
      receive(user, CLIENT_TICK_END);
      requestGlide(user);
      receive(user, CLIENT_TICK_END);
      input(user, false);
      receive(user, CLIENT_TICK_END);
      requestGlide(user);
      input(user, true);
      receive(user, CLIENT_TICK_END);
      assertEquals(before, reports, "unknown history or fresh jump on " + protocol);

      requestGlide(user);
      receive(user, CLIENT_TICK_END);
      assertEquals(before + 1, reports, "held jump on " + protocol);
      input(user, false);
      receive(user, CLIENT_TICK_END);
      requestGlide(user);
      receive(user, CLIENT_TICK_END);
      assertEquals(before + 2, reports, "no jump on " + protocol);
      if (protocol >= 769) {
        receive(user, PLAYER_LOADED);
        receive(user, CLIENT_TICK_END);
        requestGlide(user);
        receive(user, CLIENT_TICK_END);
        assertEquals(before + 2, reports, "load discarded the previous input");
      }
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      linker.removeSubscriptionsOf(glide);
      linker.removeSubscriptionsOf(order);
    }
  }

  @Test
  void entityCursorUsesTheClientPickBoxAndExplicitTickBoundaries() throws Exception {
    var interaction = new InteractionTestSupport().interaction;
    for (int protocol : new int[]{47, 107, 767, 768, 774, 775, 779}) {
      var user = user(protocol);
      var cursor = new EntityInteractionCheck(user, interaction);
      var order = new Constraints(user, check);
      linker.linkSubscriptionsIn(cursor);
      linker.linkSubscriptionsIn(order);
      setHotbarItem(user, 0, null);
      user.meta().inventory().pastSlotSwitch = 1;
      var target = new Entity(42, new EntityTypeData("Player", HitboxSize.playerDefault(), 0, true, 11), true);
      target.health = 20;
      user.meta().connection().enterEntity(target);
      int before = reports;
      if (protocol >= 768) receive(user, CLIENT_TICK_END);
      double edge = protocol == 47 ? 0.4 : 0.3;
      var point = new RawVector3d(-edge, protocol == 47 ? 1.9 : 1.8, edge);
      assertFalse(interact(user, point, MAIN_HAND), "main hand edge on " + protocol);
      if (protocol >= 107) assertFalse(interact(user, point, OFF_HAND), "offhand edge on " + protocol);
      assertEquals(protocol >= 768, interact(user, RawVector3d.ZERO, MAIN_HAND), "changed cursor on " + protocol);
      if (protocol >= 768) receive(user, CLIENT_TICK_END);
      assertFalse(interact(user, RawVector3d.ZERO, MAIN_HAND));
      assertTrue(interact(user, new RawVector3d(edge + 0.01, 0, 0), MAIN_HAND), "wide cursor on " + protocol);
      assertTrue(interact(user, new RawVector3d(0, -0.11, 0), MAIN_HAND), "low cursor on " + protocol);
      if (protocol >= 768) receive(user, CLIENT_TICK_END);
      assertEquals(before + (protocol >= 768 ? 3 : 2), reports);
      if (protocol <= 774) {
        assertTrue(interact(user, new RawVector3d(Double.NaN, 0, 0), MAIN_HAND), "NaN on " + protocol);
      } else {
        setHotbarItem(user, 0, "iron_spear");
        assertFalse(interact(user, new RawVector3d(0.5, 0, 0), MAIN_HAND), "extended pick range on " + protocol);
      }
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      linker.removeSubscriptionsOf(cursor);
      linker.removeSubscriptionsOf(order);
    }
  }

  @Test
  void packedPlayerCursorAcceptsRoundingAtMaximumScale() throws Exception {
    var user = user(779);
    linker.linkSubscriptionsIn(new EntityInteractionCheck(user, new InteractionTestSupport().interaction));
    setHotbarItem(user, 0, null);
    user.meta().inventory().pastSlotSwitch = 1;
    var target = new Entity(42, new EntityTypeData("Player", HitboxSize.playerDefault(), 0, true, 11), true);
    target.health = 20;
    user.meta().connection().enterEntity(target);
    MutableEntityAttributesPacket scale = WirePackets.createPlayPacket(UPDATE_ATTRIBUTES, 779);
    scale.setEntityId(42);
    scale.setAttributes(List.of(Attribute.newBuilder().withAttributeKey("scale").withBaseValue(16).build()));
    new EntityTracker().sendEntityScale(user, scale, new PacketSendEvent(user, scale));
    assertEquals(16, target.interactionScale());
    // At this height the wire codec rounds 4.8 outwards by about 0.000586.
    assertFalse(interact(user, new RawVector3d(4.8, 28.8, 0), MAIN_HAND));
    assertTrue(interact(user, new RawVector3d(4.81, 28.8, 0), MAIN_HAND));
    assertEquals(1, reports);
  }

  @Test
  void stabUsesFullTicksBeforeResetAndNeverRaisesAnOrderConflict() throws Exception {
    linker.linkSubscriptionsIn(new AttackDispatcher());
    linker.linkSubscriptionsIn(new FastStab(new InteractionTestSupport().interaction));
    for (int protocol = 774; protocol <= 779; protocol++) {
      var user = user(protocol);
      var order = new Constraints(user, check);
      linker.linkSubscriptionsIn(order);
      user.meta().abilities().modifyBaseValue(AttributeType.ATTACK_SPEED, 4.0);
      setHotbarItem(user, 0, "iron_spear");
      user.meta().inventory().pastSlotSwitch = 1;
      receive(user, CLIENT_TICK_END);
      int before = reports;
      assertFalse(stab(user), "unknown initial charge");
      for (int tick = 0; tick < 4; tick++) receive(user, CLIENT_TICK_END);
      assertTrue(stab(user), "one tick early on " + protocol);
      assertEquals(0, user.meta().attack().attackCooldown().minimumTicksSinceLastAttack());
      for (int tick = 0; tick < 5; tick++) receive(user, CLIENT_TICK_END);
      assertFalse(stab(user), "fully charged on " + protocol);
      receive(user, CLIENT_TICK_END);
      assertEquals(before + 1, reports);
      assertTrue(diagnostics.isEmpty(), diagnostics::toString);
      linker.removeSubscriptionsOf(order);
    }
  }

  @Test
  void stabRespectsCustomMinimumAndSkipsUnknownState() throws Exception {
    linker.linkSubscriptionsIn(new AttackDispatcher());
    linker.linkSubscriptionsIn(new FastStab(new InteractionTestSupport().interaction));
    var user = user(779);
    user.meta().abilities().modifyBaseValue(AttributeType.ATTACK_SPEED, 4.0);
    var inventory = user.meta().inventory();
    var slots = inventory.playerInventory();
    var item = new ItemStack(MinecraftKey.withDefaultNamespace("iron_spear"), 1, 779);
    item.setComponents(ItemComponentPatch.EMPTY.with(MinecraftKey.withDefaultNamespace("minimum_attack_charge"),
      ItemComponentValue.of(0.5F)));
    slots.update(779, 0, false, Map.of(36, item), false, null).run();
    inventory.pastSlotSwitch = 1;
    receive(user, CLIENT_TICK_END);
    assertFalse(stab(user));
    receive(user, CLIENT_TICK_END);
    receive(user, CLIENT_TICK_END);
    assertTrue(stab(user), "two ticks are 40%, not the damage calculation's 50%");
    for (int tick = 0; tick < 3; tick++) receive(user, CLIENT_TICK_END);
    assertFalse(stab(user));
    inventory.pastSlotSwitch = 0;
    assertFalse(stab(user));
    inventory.pastSlotSwitch = 1;
    var speed = user.meta().attack().attackCooldown().attackSpeedUpdates();
    speed.sent(null);
    assertFalse(stab(user));
    speed.received(null);
    var replacement = new ItemStack(MinecraftKey.withDefaultNamespace("stone"), 1, 779);
    var earlier = slots.updateHandEquipment(MAIN_HAND, item);
    var later = slots.updateHandEquipment(MAIN_HAND, replacement);
    earlier.getAsBoolean();
    assertFalse(stab(user), "the latest equipment packet is still in flight");
    later.getAsBoolean();
    assertTrue(slots.hasStandardAttackRange());
    var restore = slots.updateHandEquipment(MAIN_HAND, item);
    assertFalse(slots.hasStandardAttackRange());
    restore.getAsBoolean();
    assertEquals(0.5F, slots.minimumStabCharge());
    var acknowledge = slots.update(779, 0, false, Map.of(36, replacement), false, null);
    assertFalse(stab(user));
    acknowledge.run();
    assertFalse(stab(user));
    assertEquals(1, reports);
  }

  private void requestGlide(User user) {
    MutablePlayerActionPacket command = packet(user, ENTITY_ACTION_IN);
    command.setPlayerAction(PlayerAction.START_FALL_FLYING);
    receive(user, ENTITY_ACTION_IN, command);
  }

  private void input(User user, boolean jump) {
    MutablePlayerInputPacket input = packet(user, PLAYER_INPUT);
    input.setJumping(jump);
    receive(user, PLAYER_INPUT, input);
  }

  private boolean interact(User user, RawVector3d hit, PlayerHand hand) {
    MutableEntityUsePacket packet = packet(user, USE_ENTITY);
    packet.setAction(EntityUseAction.INTERACT_AT);
    packet.setEntityId(42);
    if (user.protocolVersion() >= 107) packet.setHand(hand);
    packet.setHitPosition(hit);
    boolean cancelled = receive(user, USE_ENTITY, packet).isCancelled();
    // Through 1.21.11 a player target passes interactAt to the same-hand fallback.
    if (user.protocolVersion() <= 774) {
      packet.setAction(EntityUseAction.INTERACT);
      receive(user, USE_ENTITY, packet);
    }
    return cancelled;
  }

  private boolean stab(User user) {
    MutableBlockDigPacket dig = packet(user, BLOCK_DIG);
    dig.setAction(PlayerDigAction.STAB);
    boolean cancelled = receive(user, BLOCK_DIG, dig).isCancelled();
    if (user.protocolVersion() < 777) receive(user, ARM_ANIMATION);
    return cancelled;
  }
}

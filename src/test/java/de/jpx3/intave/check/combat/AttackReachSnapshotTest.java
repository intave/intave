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

import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.item.ItemComponentPatch;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.tracker.player.PlayerHandTracker;
import de.jpx3.intave.packet.wire.client.ClientTickEndWirePacket;
import de.jpx3.intave.packet.wire.item.HeldItemSlotWirePacket;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import io.netty.buffer.Unpooled;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.check.combat.HitboxTestSupport.RANGE;
import static de.jpx3.intave.check.combat.HitboxTestSupport.equip;
import static de.jpx3.intave.check.combat.HitboxTestSupport.range;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setOffhandItem;
import static org.junit.jupiter.api.Assertions.*;

class AttackReachSnapshotTest {
  @Test
  void keepsPacketTimeReachWhenProcessingIsDelayed() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
    User user = UserFactory.createTestUserFor(
      FakePlayerFactory.createPlayer((methodName, arguments) ->
        methodName.equals("getLocation") ? new Location(null, 0, 0, 0) : null
      ), ProtocolVersions.VER_1_21_4
    );
    user.meta().abilities().modifyBaseValue(AttributeType.ENTITY_INTERACTION_RANGE, 6.0D);

    Hitbox.Attack pending = new Hitbox.Attack(1, 0, Pose.STANDING, user);
    user.meta().abilities().modifyBaseValue(AttributeType.ENTITY_INTERACTION_RANGE, 3.0D);
    Hitbox.Attack next = new Hitbox.Attack(1, 0, Pose.STANDING, user);

    assertEquals(6.0D, pending.maximumReach());
    assertEquals(3.0D, next.maximumReach());
    assertEquals(0.0D, pending.hitboxMargin());
  }

  @Test
  void spearDefaultsFollowClientProtocolAndGameMode() {
    User older = player(773);
    setHotbarItem(older, 0, "iron_spear");
    assertEquals(3.0, attack(older).maximumReach());

    for (int protocol = ProtocolVersions.VER_1_21_11; protocol <= ProtocolVersions.VER_26_4_1; protocol++) {
      User user = player(protocol);
      user.meta().abilities().modifyBaseValue(AttributeType.ENTITY_INTERACTION_RANGE, 9);
      for (String material : new String[]{"wooden", "stone", "copper", "iron", "golden", "diamond", "netherite"}) {
        setHotbarItem(user, 0, material + "_spear");
        user.meta().abilities().setGameMode(GameMode.SURVIVAL);
        var survival = attack(user);
        user.meta().abilities().setGameMode(GameMode.ADVENTURE);
        assertEquals(4.625, attack(user).maximumReach());
        user.meta().abilities().setGameMode(GameMode.CREATIVE);
        assertEquals(6.625, attack(user).maximumReach());
        assertEquals(4.625, survival.maximumReach());
        assertEquals(0.125, survival.hitboxMargin());
      }
    }
  }

  @Test
  void wireRangeKeepsModeSpecificMinimaAndFloatArithmetic() {
    for (int protocol = ProtocolVersions.VER_1_21_11; protocol <= ProtocolVersions.VER_26_4_1; protocol++) {
      var stack = new ItemStack(MinecraftKey.withDefaultNamespace("iron_spear"), 1, protocol);
      stack.setComponents(range(1.5F, 4.1F, 2.5F, 6.1F, 0.1F));
      var codec = ItemStack.codecFor(protocol);
      var buffer = Unpooled.buffer();
      try {
        codec.encode(buffer, stack);
        var decoded = codec.decode(buffer).attackRange();
        assertEquals(0, buffer.readableBytes());
        assertEquals(1.5, decoded.minimum(false));
        assertEquals(2.5, decoded.minimum(true));
        assertTrue(decoded.allowsHit(1.5F - 0.1F, false));
        assertFalse(decoded.allowsHit(1.5, true));
        assertEquals(4.1F + 0.1F, decoded.maximumReach(3, false));
        assertEquals(6.1F + 0.1F, decoded.maximumReach(3, true));
        assertFalse(decoded.allowsHit(Math.nextUp((double) (6.1F + 0.1F)), true));
      } finally {
        buffer.release();
      }
    }
  }

  @Test
  void neitherAnOffhandSpearNorARemovedRangeExtendsReach() {
    User user = player(779);
    setHotbarItem(user, 0, "stone");
    setOffhandItem(user, "iron_spear");
    assertEquals(3, attack(user).maximumReach());
    equip(user, 0, "iron_spear", ItemComponentPatch.EMPTY.without(RANGE));
    setHotbarItem(user, 1, "diamond_sword");
    new PlayerHandTracker().receiveSlotSwitch(user, new HeldItemSlotWirePacket(1));
    assertFalse(attack(user).usedPreviousSpearReach());
    assertEquals(3, attack(user).maximumReach());
  }

  @Test
  void considersBothGameModesUntilTheChangeIsAcknowledged() {
    User user = player(779);
    setHotbarItem(user, 0, "iron_spear");
    var creative = user.meta().abilities().recordGameMode(GameMode.CREATIVE);
    var pending = attack(user);
    assertEquals(6.625, pending.maximumReach());
    creative.run();
    var survival = user.meta().abilities().recordGameMode(GameMode.SURVIVAL);
    assertEquals(6.625, attack(user).maximumReach());
    survival.run();
    assertEquals(4.625, attack(user).maximumReach());
    assertEquals(6.625, pending.maximumReach());
  }

  @Test
  void bothRangeProfilesRemainPossibleAcrossMultipleUnacknowledgedChanges() {
    User user = player(779);
    equip(user, 0, "iron_spear", range(6, 3, 0.125F));
    var abilities = user.meta().abilities();
    abilities.recordGameMode(GameMode.CREATIVE).run();
    assertEquals(3.125, attack(user).maximumReach());
    var adventure = abilities.recordGameMode(GameMode.ADVENTURE);
    var creative = abilities.recordGameMode(GameMode.CREATIVE);
    assertEquals(6.125, attack(user).maximumReach());
    adventure.run();
    assertEquals(6.125, attack(user).maximumReach());
    creative.run();
    assertEquals(3.125, attack(user).maximumReach());
  }

  @Test
  void anUnknownNewSlotCannotBeBoundedByTheOldSpear() {
    User user = player(779);
    setHotbarItem(user, 0, "iron_spear");
    new PlayerHandTracker().receiveSlotSwitch(user, new HeldItemSlotWirePacket(1));
    assertFalse(attack(user).reachKnown());
  }

  @Test
  void theNewItemsRangeStillAppliesToATargetPickedWithASpear() {
    User user = player(779);
    setHotbarItem(user, 0, "iron_spear");
    equip(user, 1, "stick", range(2, 3, 0.25F));
    new PlayerHandTracker().receiveSlotSwitch(user, new HeldItemSlotWirePacket(1));
    assertEquals(2.25, attack(user).maximumReach());
  }

  @Test
  void packetOverridesAndRemovalsApplyOnlyToSubsequentAttacks() {
    User user = player(774);
    user.meta().abilities().modifyBaseValue(AttributeType.ENTITY_INTERACTION_RANGE, 4);
    equip(user, 0, "diamond_sword", range(5.25F, 7.5F, 0.25F));
    var pending = attack(user);
    user.meta().abilities().setGameMode(GameMode.CREATIVE);
    assertEquals(7.75, attack(user).maximumReach());
    equip(user, 0, "iron_spear", ItemComponentPatch.EMPTY.without(RANGE));
    assertEquals(4, attack(user).maximumReach());
    assertEquals(0, attack(user).hitboxMargin());
    assertEquals(5.5, pending.maximumReach());
    assertEquals(0.25, pending.hitboxMargin());
  }

  @Test
  void invalidRangesStayUnknownAndValidFieldsAreBounded() {
    User user = player(777);
    for (ItemComponentPatch invalid : new ItemComponentPatch[]{
      range(Float.NaN, 5, 0), range(3, 5, Float.POSITIVE_INFINITY), range(0, 3, Float.NaN, 5, 0),
      ItemComponentPatch.EMPTY.with(RANGE, ItemComponentValue.EMPTY),
      ItemComponentPatch.EMPTY.with(RANGE, ItemComponentValue.of(1))
    }) {
      equip(user, 0, "iron_spear", invalid);
      assertFalse(attack(user).reachKnown());
    }

    equip(user, 0, "stick", range(80, -1, 2));
    assertEquals(65, attack(user).maximumReach());
    assertEquals(1, attack(user).hitboxMargin());
    user.meta().abilities().setGameMode(GameMode.CREATIVE);
    assertEquals(1, attack(user).maximumReach());
  }

  @Test
  void remembersOnlyTheLastDisplacedSpearUntilClientTickEnd() {
    User user = player(777);
    var tracker = new PlayerHandTracker();
    equip(user, 0, "iron_spear", range(5, 6, 0.25F));
    setHotbarItem(user, 1, null);
    setHotbarItem(user, 2, "stone");
    tracker.receiveSlotSwitch(user, new HeldItemSlotWirePacket(1));
    var pending = attack(user);
    assertTrue(pending.usedPreviousSpearReach());
    assertEquals(5.25, pending.maximumReach());
    assertEquals(0.25, pending.hitboxMargin());
    tracker.receiveSlotSwitch(user, new HeldItemSlotWirePacket(2));
    assertFalse(attack(user).usedPreviousSpearReach());
    assertEquals(3, attack(user).maximumReach());

    tracker.receiveSlotSwitch(user, new HeldItemSlotWirePacket(0));
    tracker.receiveSlotSwitch(user, new HeldItemSlotWirePacket(1));
    setHotbarItem(user, 0, "stone");
    assertEquals(5.25, attack(user).maximumReach());
    tracker.receiveClientTickEnd(user, new ClientTickEndWirePacket());
    assertEquals(3, attack(user).maximumReach());
    assertEquals(5.25, pending.maximumReach());
  }

  @Test
  void keepsTheLongerCurrentItemAndItsMargin() {
    User user = player(777);
    setHotbarItem(user, 0, "iron_spear");
    equip(user, 1, "stick", range(6, 7, 0.5F));
    new PlayerHandTracker().receiveSlotSwitch(user, new HeldItemSlotWirePacket(1));
    var attack = attack(user);
    assertFalse(attack.usedPreviousSpearReach());
    assertEquals(6.5, attack.maximumReach());
    assertEquals(0.5, attack.hitboxMargin());
  }

  private static User player(int protocol) {
    MinecraftVersion.setCurrent(new MinecraftVersion("26.3"));
    User user = UserFactory.createTestUserFor(FakePlayerFactory.createPlayer((name, args) ->
      name.equals("getLocation") ? new Location(null, 0, 0, 0) : null
    ), protocol);
    user.meta().abilities().setGameMode(GameMode.SURVIVAL);
    return user;
  }

  private static Hitbox.Attack attack(User user) {
    return new Hitbox.Attack(1, 0, Pose.STANDING, user);
  }
}

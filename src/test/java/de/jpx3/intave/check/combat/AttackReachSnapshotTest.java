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

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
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
import de.jpx3.intave.user.meta.ProtocolMetadata;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static org.junit.jupiter.api.Assertions.*;

class AttackReachSnapshotTest {
  private static final MinecraftKey RANGE = MinecraftKey.withDefaultNamespace("attack_range");

  @Test
  void keepsPacketTimeReachWhenProcessingIsDelayed() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
    User user = UserFactory.createTestUserFor(
      FakePlayerFactory.createPlayer((methodName, arguments) ->
        methodName.equals("getLocation") ? new Location(null, 0, 0, 0) : null
      ), ProtocolMetadata.VER_1_21_4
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

    for (int protocol : new int[]{774, 777, 778}) {
      User user = player(protocol);
      setHotbarItem(user, 0, "iron_spear");
      var survival = attack(user);
      user.meta().abilities().setGameMode(GameMode.CREATIVE);
      assertEquals(6.625, attack(user).maximumReach());
      assertEquals(4.625, survival.maximumReach());
      assertEquals(0.125, survival.hitboxMargin());
    }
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
      range(Float.NaN, 5, 0), range(3, 5, Float.POSITIVE_INFINITY),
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

  private static void equip(User user, int slot, String type, ItemComponentPatch patch) {
    int protocol = user.protocolVersion();
    ItemStack stack = new ItemStack(MinecraftKey.withDefaultNamespace(type), 1, protocol);
    stack.setComponents(patch);
    user.meta().inventory().playerInventory().update(protocol, 0, false, Map.of(36 + slot, stack), false, null).run();
  }

  private static ItemComponentPatch range(float maximum, float creative, float margin) {
    return ItemComponentPatch.EMPTY.with(RANGE, ItemComponentValue.fields(Map.of(
      "min_reach", ItemComponentValue.of(0F), "max_reach", ItemComponentValue.of(maximum),
      "min_creative_reach", ItemComponentValue.of(0F), "max_creative_reach", ItemComponentValue.of(creative),
      "hitbox_margin", ItemComponentValue.of(margin), "mob_factor", ItemComponentValue.of(1F)
    )));
  }
}

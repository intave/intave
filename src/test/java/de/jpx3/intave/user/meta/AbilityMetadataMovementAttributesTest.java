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

package de.jpx3.intave.user.meta;

import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.item.ItemEnchantments;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.player.attribute.Attribute;
import de.jpx3.intave.player.attribute.AttributeModifier;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class AbilityMetadataMovementAttributesTest {
  private static final UUID LEGACY_SPRINT_MODIFIER_ID = UUID.fromString("662A6B8D-DA3E-4C1C-8813-96EA6097278D");

  @BeforeEach
  void setUp() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
  }

  @AfterEach
  void tearDown() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
  }

  @Test
  void registersStepHeightAt1205() {
    AbilityMetadata abilities = abilities(ProtocolVersions.VER_1_20_5);

    assertEquals(0.6D, abilities.stepHeight());
    assertTrue(abilities.hasAttribute(AttributeType.STEP_HEIGHT));
    assertFalse(abilities.hasAttribute(AttributeType.MOVEMENT_EFFICIENCY));
    assertFalse(abilities.hasAttribute(AttributeType.WATER_MOVEMENT_EFFICIENCY));
  }

  @Test
  void doesNotRegisterStepHeightBefore1205() {
    AbilityMetadata abilities = abilities(ProtocolVersions.VER_1_20_3);

    assertFalse(abilities.hasAttribute(AttributeType.STEP_HEIGHT));
    assertEquals(0.6D, abilities.stepHeight());
  }

  @Test
  void registersEfficiencyAttributesAt121() {
    AbilityMetadata abilities = abilities(ProtocolVersions.VER_1_21);

    assertTrue(abilities.hasAttribute(AttributeType.MOVEMENT_EFFICIENCY));
    assertTrue(abilities.hasAttribute(AttributeType.WATER_MOVEMENT_EFFICIENCY));
    assertEquals(0.0D, abilities.movementEfficiency());
    assertEquals(0.0D, abilities.waterMovementEfficiency());
  }

  @Test
  void remapsMovementAttributesAt1212() {
    AbilityMetadata abilities = abilities(ProtocolVersions.VER_1_21_2);
    Attribute stepHeight = abilities.findAttribute(AttributeType.STEP_HEIGHT);
    Attribute movementEfficiency = abilities.findAttribute(AttributeType.MOVEMENT_EFFICIENCY);
    Attribute waterMovementEfficiency = abilities.findAttribute(AttributeType.WATER_MOVEMENT_EFFICIENCY);

    assertEquals("step_height", stepHeight.attributeKey());
    assertEquals("movement_efficiency", movementEfficiency.attributeKey());
    assertEquals("water_movement_efficiency", waterMovementEfficiency.attributeKey());
    assertSame(stepHeight, abilities.findWireAttribute("step_height"));
    assertSame(movementEfficiency, abilities.findWireAttribute("movement_efficiency"));
    assertSame(waterMovementEfficiency, abilities.findWireAttribute("water_movement_efficiency"));
  }

  @Test
  void exposesMovementAttributesWithClientBounds() {
    AbilityMetadata abilities = abilities(ProtocolVersions.VER_1_21_4);

    abilities.modifyBaseValue(AttributeType.STEP_HEIGHT, 20.0D);
    abilities.modifyBaseValue(AttributeType.MOVEMENT_EFFICIENCY, -1.0D);
    abilities.modifyBaseValue(AttributeType.WATER_MOVEMENT_EFFICIENCY, 2.0D);
    assertEquals(10.0D, abilities.stepHeight());
    assertEquals(0.0D, abilities.movementEfficiency());
    assertEquals(1.0D, abilities.waterMovementEfficiency());

    abilities.modifyBaseValue(AttributeType.STEP_HEIGHT, Double.NaN);
    abilities.modifyBaseValue(AttributeType.MOVEMENT_EFFICIENCY, Double.NaN);
    abilities.modifyBaseValue(AttributeType.WATER_MOVEMENT_EFFICIENCY, Double.NaN);
    assertEquals(0.0D, abilities.stepHeight());
    assertEquals(0.0D, abilities.movementEfficiency());
    assertEquals(0.0D, abilities.waterMovementEfficiency());
  }

  @Test
  void registers262MovementAttributesUnderTheirModernKeys() {
    AbilityMetadata abilities = abilities(ProtocolVersions.VER_26_2);
    Attribute airDrag = abilities.findAttribute(AttributeType.AIR_DRAG_MODIFIER);
    Attribute bounciness = abilities.findAttribute(AttributeType.BOUNCINESS);
    Attribute friction = abilities.findAttribute(AttributeType.FRICTION_MODIFIER);

    assertEquals("air_drag_modifier", airDrag.attributeKey());
    assertEquals("bounciness", bounciness.attributeKey());
    assertEquals("friction_modifier", friction.attributeKey());
    assertSame(airDrag, abilities.findWireAttribute("air_drag_modifier"));
    assertSame(bounciness, abilities.findWireAttribute("bounciness"));
    assertSame(friction, abilities.findWireAttribute("friction_modifier"));
    assertEquals(1.0D, abilities.airDragModifier());
    assertEquals(0.0D, abilities.bounciness());
    assertEquals(1.0D, abilities.frictionModifier());
  }

  @Test
  void keeps262MovementAttributeDefaultsWhenTheyAreUnavailable() {
    AbilityMetadata abilities = abilities(ProtocolVersions.VER_26_1_1);

    assertFalse(abilities.hasAttribute(AttributeType.AIR_DRAG_MODIFIER));
    assertFalse(abilities.hasAttribute(AttributeType.BOUNCINESS));
    assertFalse(abilities.hasAttribute(AttributeType.FRICTION_MODIFIER));
    assertEquals(1.0D, abilities.airDragModifier());
    assertEquals(0.0D, abilities.bounciness());
    assertEquals(1.0D, abilities.frictionModifier());
  }

  @Test
  void exposes262MovementAttributesWithClientBounds() {
    AbilityMetadata abilities = abilities(ProtocolVersions.VER_26_2);

    abilities.modifyBaseValue(AttributeType.AIR_DRAG_MODIFIER, 4096.0D);
    abilities.modifyBaseValue(AttributeType.BOUNCINESS, 2.0D);
    abilities.modifyBaseValue(AttributeType.FRICTION_MODIFIER, -1.0D);
    assertEquals(2048.0D, abilities.airDragModifier());
    assertEquals(1.0D, abilities.bounciness());
    assertEquals(0.0D, abilities.frictionModifier());

    abilities.modifyBaseValue(AttributeType.AIR_DRAG_MODIFIER, Double.NaN);
    abilities.modifyBaseValue(AttributeType.BOUNCINESS, Double.NaN);
    abilities.modifyBaseValue(AttributeType.FRICTION_MODIFIER, Double.NaN);
    assertEquals(0.0D, abilities.airDragModifier());
    assertEquals(0.0D, abilities.bounciness());
    assertEquals(0.0D, abilities.frictionModifier());
  }

  @Test
  void oldRecordingSnapshotsRetain262IdentityDefaults() {
    AbilityMetadata abilities = abilities(ProtocolVersions.VER_26_2);

    abilities.replaceAttributeSnapshot(Collections.emptyMap());

    assertEquals(1.0D, abilities.airDragModifier());
    assertEquals(0.0D, abilities.bounciness());
    assertEquals(1.0D, abilities.frictionModifier());
  }

  @Test
  void scaleBoundsApplyAfterModifiersAndPreserveTheWireValue() {
    AbilityMetadata abilities = abilities(ProtocolVersions.VER_1_20_5);
    Attribute scale = abilities.findAttribute(AttributeType.SCALE);
    AttributeModifier growth = AttributeModifier.newBuilder(UUID.randomUUID())
      .withName("growth").withOperation(AttributeModifier.Operation.ADD_NUMBER).withAmount(0.5D).build();
    abilities.updateAttribute(scale, 0.0D, List.of(growth));
    assertEquals(0.5D, abilities.scale());
    assertEquals(0.0D, abilities.attributeSnapshot().get(scale.attributeKey()).baseValue());
    abilities.modifyBaseValue(AttributeType.SCALE, 15.75D);
    assertEquals(16.0D, abilities.scale());
    abilities.modifyBaseValue(AttributeType.SCALE, Double.NaN);
    assertEquals(0.0625D, abilities.scale());
  }

  @Test
  void scaleFollowsPoseAndKeepsSleepingDimensionsFixed() {
    User player = user(ProtocolVersions.VER_26_3);
    var movement = player.meta().movement();
    player.meta().abilities().modifyBaseValue(AttributeType.SCALE, 0.0D);
    movement.setPose(Pose.STANDING);
    assertEquals(0.6F / 16, movement.boundingBox().width());
    assertEquals(1.8F / 16, movement.boundingBox().height());
    movement.setPose(Pose.SLEEPING);
    assertEquals(0.2F, movement.boundingBox().width());
    assertEquals(0.2F, movement.boundingBox().height());
    assertEquals(0.2F, movement.eyeHeight());
    movement.setPose(Pose.SWIMMING);
    assertEquals(0.6F / 16, movement.boundingBox().height());
    assertEquals(0.4F / 16, movement.eyeHeight());
  }

  @Test
  void retainedModifierListAndReplacementUpdateCachedValues() {
    AbilityMetadata abilities = abilities(ProtocolVersions.VER_26_3);
    Attribute scale = abilities.findAttribute(AttributeType.SCALE);
    AttributeModifier growth = AttributeModifier.newBuilder(UUID.randomUUID())
      .withName("test-growth").withOperation(AttributeModifier.Operation.ADD_NUMBER).withAmount(0.5D).build();

    assertEquals(1.0D, abilities.scale());
    List<AttributeModifier> modifiers = abilities.modifiersOf(scale);
    modifiers.add(growth);
    assertEquals(1.5D, abilities.scale());
    modifiers.clear();
    assertEquals(1.0D, abilities.scale());

    abilities.updateAttribute(scale, 2.0D, List.of(growth));
    modifiers.add(growth);
    assertEquals(2.5D, abilities.scale());
    abilities.replaceAttributeSnapshot(Map.of());
    assertEquals(1.0D, abilities.scale());
  }

  @Test
  void protocolFiveUsesLegacySpeedForWalkingAndSprintingOnStone() {
    User player = user(ProtocolVersions.VER_1_7_10);
    ((MockFullBlockStaticPlane) player.blockCache()).horizontalFill(63);
    var movement = player.meta().movement();
    movement.setVerifiedLastPosition(new Position(0, 64, 0), "grounded start");
    movement.setLastOnGround(true);
    movement.updateMovement(0, 64, 0.098, 0, 0, true, true);
    assertEquals(0.098F, movement.friction(false) * 0.98F, 1e-6F);
    assertEquals(0.1274F, movement.friction(true) * 0.98F, 1e-6F);

    AbilityMetadata abilities = player.meta().abilities();
    Attribute speed = abilities.findWireAttribute("generic.movementSpeed");
    assertNotNull(speed);
    abilities.updateAttribute(speed, 0.2D, List.of(MovementMetadata.SPRINTING_MODIFIER));
    movement.updateMovement(0, 64, 0.196, 0, 0, true, false);
    assertEquals(0.2F, movement.friction(false), 1e-6F);
    assertEquals(0.26F, movement.friction(true), 1e-6F);
    assertFalse(abilities.hasAttribute(AttributeType.ATTACK_SPEED));
  }

  @Test
  void movementSpeedIsClampedAfterAllModifiersIncludingSprint() {
    for (int protocol : new int[]{ProtocolVersions.VER_1_8, ProtocolVersions.VER_26_4}) {
      User player = user(protocol);
      var movement = player.meta().movement();
      var abilities = player.meta().abilities();
      var speed = abilities.findAttribute(AttributeType.MOVEMENT_SPEED);
      var sprint = MovementMetadata.SPRINTING_MODIFIER;
      var slow = AttributeModifier.newBuilder(UUID.randomUUID())
        .withName("slow").withOperation(AttributeModifier.Operation.ADD_PERCENTAGE).withAmount(-1.05D).build();
      abilities.updateAttribute(speed, 0.1D, List.of(slow, sprint));
      movement.updateMovement(0, 64, 0, 0, 0, true, false);
      assertEquals(0.0D, abilities.movementSpeed());
      assertEquals(0.0D, abilities.movementSpeedWithoutSprinting());
      assertEquals(0.0F, movement.aiMoveSpeed(false));
      assertEquals(0.0F, movement.aiMoveSpeed(true));

      abilities.updateAttribute(speed, 900.0D, List.of(sprint));
      movement.updateMovement(0, 64, 0, 0, 0, true, false);
      assertEquals(900.0F, movement.aiMoveSpeed(false));
      assertEquals(1024.0F, movement.aiMoveSpeed(true));
      assertEquals(1024.0D, abilities.movementSpeed());

      var half = AttributeModifier.newBuilder(UUID.randomUUID())
        .withName("half").withOperation(AttributeModifier.Operation.ADD_PERCENTAGE).withAmount(-0.5D).build();
      abilities.updateAttribute(speed, 1500.0D, List.of(half));
      assertEquals(750.0D, abilities.movementSpeedWithoutSprinting());
      assertEquals(750.0D, abilities.movementSpeed());

      abilities.updateAttribute(speed, Double.NaN, List.of());
      assertEquals(0.0D, abilities.movementSpeed());
      assertEquals(0.0D, abilities.movementSpeedWithoutSprinting());
    }
  }

  @Test
  void sprintSpeedUsesTheFullModifierBeforeConversionToFloat() {
    User player = user(ProtocolVersions.VER_26_4);
    player.meta().abilities().modifyBaseValue(AttributeType.MOVEMENT_SPEED, 0.1F);
    var movement = player.meta().movement();
    movement.updateMovement(0, 64, 0, 0, 0, true, false);
    assertEquals((float) (0.1F * (1.0D + 0.3F)), movement.aiMoveSpeed(true));
  }

  @Test
  void movementSpeedAccessorCanExcludeOnlySprinting() {
    AbilityMetadata abilities = abilities(ProtocolVersions.VER_26_3);
    AttributeModifier sprint = MovementMetadata.SPRINTING_MODIFIER;
    AttributeModifier boost = AttributeModifier.newBuilder(UUID.randomUUID())
      .withName("test-boost").withOperation(AttributeModifier.Operation.ADD_NUMBER).withAmount(0.1D).build();
    abilities.updateAttribute(abilities.findAttribute(AttributeType.MOVEMENT_SPEED), 0.2D, List.of(boost, sprint));
    assertEquals(0.3D * (1.0D + sprint.amount()), abilities.movementSpeed(), 1.0E-12D);
    assertEquals(0.3D, abilities.movementSpeedWithoutSprinting(), 1.0E-12D);
    assertEquals(0.3D * (1.0D + sprint.amount()), abilities.movementSpeed(), 1.0E-12D);
    abilities.setModifierEnabled(AttributeType.MOVEMENT_SPEED, sprint, false);
    assertEquals(0.3D, abilities.movementSpeed(), 1.0E-12D);
    abilities.setModifierEnabled(AttributeType.MOVEMENT_SPEED, sprint, true);
    abilities.setModifierEnabled(AttributeType.MOVEMENT_SPEED, sprint, true);
    assertEquals(0.3D * (1.0D + sprint.amount()), abilities.movementSpeed(), 1.0E-12D);
  }

  @Test
  void detectsLegacySprintModifierByIdentity() {
    AttributeModifier sprinting = new AttributeModifier(
      new MinecraftKey("intave", "custom_modifier"),
      LEGACY_SPRINT_MODIFIER_ID,
      "Sprinting speed boost",
      AttributeModifier.Operation.ADD_PERCENTAGE,
      0.30000001192092896D
    );

	  assertNotEquals(sprinting, MovementMetadata.SPRINTING_MODIFIER);
    assertTrue(AbilityMetadata.hasSprintModifier(List.of(sprinting)));
  }

  @Test
  void restoresOldHostKeysAndModifiersUsingTheRecordedClientProtocol() {
    AttributeModifier modifier = MovementMetadata.SPRINTING_MODIFIER;
    Attribute speed = Attribute.newBuilder().withAttributeKey("generic.movementSpeed")
      .withBaseValue(0.2D).withAttributeModifiers(Collections.singleton(modifier)).build();
    Attribute sneak = Attribute.newBuilder().withAttributeKey("sneaking_speed").withBaseValue(0.8D).build();
    Map<String, Attribute> recorded = Map.of(speed.attributeKey(), speed, sneak.attributeKey(), sneak);

    AbilityMetadata abilities = abilities(ProtocolVersions.VER_1_20_5);
    abilities.replaceAttributeSnapshot(recorded);

    Attribute restored = abilities.findWireAttribute("minecraft:generic.movement_speed");
    assertEquals("generic.movement_speed", restored.attributeKey());
    assertEquals(0.2D, restored.baseValue());
    assertEquals(List.of(modifier), abilities.modifiersOf(restored));
    assertEquals(1.0D, abilities.scale());
    assertFalse(abilities.hasAttribute(AttributeType.SNEAKING_SPEED));

    abilities.applyClientProtocol(ProtocolVersions.VER_26_3);
    assertEquals(0.3F, abilities.sneakingSpeed(new PlayerInventory()));
    assertEquals(0.2D, abilities.attributeSnapshot().get("movement_speed").baseValue());
    assertTrue(abilities.attributeSnapshot().get("movement_speed").modifiers().contains(modifier));
    abilities.applyClientProtocol(ProtocolVersions.VER_1_8);
    assertEquals(0.2D, abilities.attributeSnapshot().get("generic.movementSpeed").baseValue());
    assertTrue(Double.isNaN(abilities.scale()));
  }

  @Test
  void readsLeggingsOnlyForClientsThatComputeSwiftSneakFromEquipment() {
    for (int protocol : new int[]{758, 759, 766, 767}) {
      AbilityMetadata abilities = abilities(protocol);
      abilities.modifyBaseValue(AttributeType.SNEAKING_SPEED, 0.75D);
      PlayerInventory inventory = new PlayerInventory();
      ItemStack leggings = new ItemStack(MinecraftKey.withDefaultNamespace("iron_leggings"), 1, protocol);
      leggings.setEnchantments(ItemEnchantments.of(Map.of(MinecraftKey.withDefaultNamespace("swift_sneak"), 2)));
      Runnable ack = inventory.update(protocol, 0, false, Map.of(7, leggings), false, null);
      assertEquals(protocol >= 767 ? 0.75F : 0.3F, abilities.sneakingSpeed(inventory));
      ack.run();
      assertEquals(protocol >= 767 ? 0.75F : protocol >= 759 ? 0.6F : 0.3F, abilities.sneakingSpeed(inventory));
    }
  }

  @Test
  void detectsModernSprintModifierByKey() {
    AttributeModifier sprinting = new AttributeModifier(
      new MinecraftKey("minecraft", "sprinting"),
      null,
      null,
      AttributeModifier.Operation.ADD_PERCENTAGE,
      0.3D
    );

    assertTrue(AbilityMetadata.hasSprintModifier(List.of(sprinting)));
  }

  @Test
  void rejectsUnrelatedMovementSpeedModifier() {
    AttributeModifier unrelated = new AttributeModifier(
      new MinecraftKey("minecraft", "powder_snow"),
      UUID.randomUUID(),
      "Powder snow slow",
      AttributeModifier.Operation.ADD_NUMBER,
      -0.025D
    );

    assertFalse(AbilityMetadata.hasSprintModifier(List.of(unrelated)));
  }

  @Test
  void onlyModernClientsUseTrackedPlayerStepHeight() {
    User modern = user(ProtocolVersions.VER_1_20_5);
    modern.meta().abilities().modifyBaseValue(AttributeType.STEP_HEIGHT, 1.25D);
    User legacy = user(ProtocolVersions.VER_1_20_3);
    legacy.meta().abilities().modifyBaseValue(AttributeType.STEP_HEIGHT, 1.25D);

    assertEquals(1.25F, Simulators.PLAYER.stepHeight(modern));
    assertEquals(0.6F, Simulators.PLAYER.stepHeight(legacy));
    assertEquals(0.0F, Simulators.BOAT.stepHeight(modern));
    assertEquals(0.6F, Simulators.HORSE.stepHeight(modern));
  }

  private static AbilityMetadata abilities(int protocol) {
    return new AbilityMetadata(FakePlayerFactory.createPlayer((ignored, arguments) -> null), protocol);
  }

  private static User user(int protocolVersion) {
    World world = FakeWorldFactory.createWorld((methodName, arguments) -> switch (methodName) {
      case "isChunkLoaded", "isChunkInUse" -> true;
      case "isThundering", "hasStorm" -> false;
      default -> null;
    });
    Location location = new Location(world, 0.0D, 0.0D, 0.0D);
    Player player = FakePlayerFactory.createPlayer((methodName, arguments) -> switch (methodName) {
      case "getLocation" -> location;
      case "getWorld" -> world;
      default -> null;
    });
    MockFullBlockStaticPlane blocks = new MockFullBlockStaticPlane();
    return UserFactory.createTestUserFor(player, (ignored, key) -> switch (key) {
      case "blockCache" -> blocks;
      case "protocolVersion" -> protocolVersion;
      default -> null;
    });
  }
}

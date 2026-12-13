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

package de.jpx3.intave.block.physics;

import de.jpx3.intave.block.shape.BlockShape;
import org.bukkit.Material;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.BiConsumer;

import static org.bukkit.Material.*;

public final class BlockProperties {
  private static final Property DEFAULT_PROPERTY = Property.builderFor().build();
  private static final Map<Material, Property> registry = new EnumMap<>(Material.class);

  static {
    Property.builderFor(
      AIR, "CAVE_AIR", "VOID_AIR", "STRUCTURE_VOID",
      WATER, "STATIONARY_WATER", LAVA, "STATIONARY_LAVA",
      "MOVING_PISTON", "STAINED_GLASS", GLASS,
      "FIRE", "WEB", "COBWEB", "NETHER_PORTAL", "ENDER_PORTAL",
      // all leaves
      "OAK_LEAVES", "SPRUCE_LEAVES", "BIRCH_LEAVES", "JUNGLE_LEAVES", "ACACIA_LEAVES", "DARK_OAK_LEAVES",
      "AZALEA_LEAVES", "FLOWERING_AZALEA_LEAVES"
    ).doesNotBlockMovement().buildAndSave();
    Property.builderFor(ICE, PACKED_ICE, "FROSTED_ICE", "BRITTLE_ICE").slipperiness(0.98f).buildAndSave();
    Property.builderFor("BLUE_ICE").slipperiness(0.989f).buildAndSave();
    Property.builderFor(SLIME_BLOCK).slipperiness(0.8f).bounceRestitution(1.0F).buildAndSave();
    for (Material material : Material.values()) {
      if ((material.name().endsWith("_BED") && !material.name().equals("STRAW_BED")) || material.name().equals("BED_BLOCK")) {
        Property.builderFor(material).bounceRestitution(0.75F).buildAndSave();
      }
    }
    Property.builderFor("SHELF_MUSHROOM").bounceRestitution(0.75F).buildAndSave();
    Property.builderFor(LADDER, VINE).climbable().doesNotBlockMovement().buildAndSave();
    Property.builderFor("SCAFFOLDING").climbable().withoutClimbableSneakLimit().doesNotBlockMovement().buildAndSave();
    Property.builderFor("WEEPING_VINES", "WEEPING_VINES_PLANT").climbable().doesNotBlockMovement().buildAndSave();
    Property.builderFor("TWISTING_VINES", "TWISTING_VINES_PLANT").climbable().doesNotBlockMovement().buildAndSave();
    Property.builderFor("CAVE_VINES", "CAVE_VINES_PLANT").climbable().doesNotBlockMovement().buildAndSave();
    Property.builderFor(SOUL_SAND).speedFactor(0.4f).soulSpeedAffected().buildAndSave();
    Property.builderFor("SOUL_SOIL").soulSpeedAffected().buildAndSave();
    Property.builderFor("HONEY_BLOCK").jumpFactor(0.5f).speedFactor(0.4f).buildAndSave();
  }

  private static void append(Material material, Property property) {
    registry.put(material, property);
  }

  public static Property of(Material material) {
    return registry.computeIfAbsent(
      material,
      m -> DEFAULT_PROPERTY
    );
  }

  public static float speedFactorOf(Material material) {
    return of(material).speedFactor();
  }

  public static boolean hasSturdyDownFace(Material material, BlockShape localCollisionShape) {
    String name = material.name();
    // These blocks supply a support shape of their own.
    if (material == SNOW || name.equals("HONEY_BLOCK")) return true;
    if (name.endsWith("_LEAVES") || name.equals("LEAVES") || name.equals("LEAVES_2") || name.equals("CHORUS_FLOWER")) return false;
    return localCollisionShape.hasFullDownFace();
  }

  public static final class Property {
    private final Material[] materials;
    private final float slipperiness;
    private final float jumpFactor;
    private final float speedFactor;
    private final float bounceRestitution;
    private final boolean climbable;
    private final boolean climbableSneakLimit;
    private final boolean soulSpeedAffected;
    private final boolean suffocates;

    public Property(
      Material[] materials,
      float slipperiness, float jumpFactor, float speedFactor, float bounceRestitution,
      boolean climbable, boolean climbableSneakLimit,
      boolean soulSpeedAffected, boolean suffocates
    ) {
      this.materials = materials;
      this.slipperiness = slipperiness;
      this.jumpFactor = jumpFactor;
      this.speedFactor = speedFactor;
      this.bounceRestitution = bounceRestitution;
      this.climbable = climbable;
      this.climbableSneakLimit = climbableSneakLimit;
      this.soulSpeedAffected = soulSpeedAffected;
      this.suffocates = suffocates;
    }

    public void trySave() {
      ifPresent(BlockProperties::append);
    }

    public void ifPresent(BiConsumer<? super Material, ? super Property> consumer) {
      for (Material material : materials) {
        if (material != null) {
          consumer.accept(material, this);
        }
      }
    }

    public float slipperiness() {
      return slipperiness;
    }

    public float jumpFactor() {
      return jumpFactor;
    }

    public float speedFactor() {
      return speedFactor;
    }

    public float bounceRestitution() {
      return bounceRestitution;
    }

    public boolean climbable() {
      return climbable;
    }

    public boolean climbableSneakLimit() {
      return climbableSneakLimit;
    }

    public boolean soulSpeedAffected() {
      return soulSpeedAffected;
    }

    public static Builder builderFor(Object... materials) {
      Material[] materialArray = new Material[materials.length];
      for (int i = 0; i < materials.length; i++) {
        Object material = materials[i];
        if (material instanceof Material) {
          materialArray[i] = (Material) material;
        } else if (material instanceof String) {
          materialArray[i] = Material.getMaterial((String) material);
        } else {
          materialArray[i] = null;
        }
      }
      return new Builder(materialArray);
    }

    public boolean suffocates() {
      return suffocates;
    }

    public static final class Builder {
      private final Material[] materials;
      private float slipperiness = 0.6f;
      private float jumpFactor = 1.0f;
      private float speedFactor = 1.0f;
      private float bounceRestitution = 0.0F;
      private boolean climbable = false;
      private boolean climbableSneakLimit = true;
      private boolean soulSpeedAffected = false;
      private boolean suffocates = true;

      public Builder(Material... materials) {
        this.materials = materials;
      }

      public Builder slipperiness(float slipperiness) {
        this.slipperiness = slipperiness;
        return this;
      }

      public Builder jumpFactor(float jumpFactor) {
        this.jumpFactor = jumpFactor;
        return this;
      }

      public Builder speedFactor(float speedFactor) {
        this.speedFactor = speedFactor;
        return this;
      }

      public Builder bounceRestitution(float bounceRestitution) {
        this.bounceRestitution = bounceRestitution;
        return this;
      }

      public Builder climbable() {
        this.climbable = true;
        return this;
      }

      public Builder soulSpeedAffected() {
        this.soulSpeedAffected = true;
        return this;
      }

      public Builder withoutClimbableSneakLimit() {
        this.climbableSneakLimit = false;
        return this;
      }

      public Builder doesNotBlockMovement() {
        this.suffocates = false;
        return this;
      }

      public Property build() {
        return new Property(
          materials, slipperiness, jumpFactor, speedFactor, bounceRestitution,
          climbable, climbableSneakLimit, soulSpeedAffected,
          suffocates
        );
      }

      public void buildAndSave() {
        build().trySave();
      }
    }
  }
}

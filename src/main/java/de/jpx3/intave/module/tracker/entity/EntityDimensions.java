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

import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.entity.size.HitboxSize;
import de.jpx3.intave.entity.type.EntityMetadataRegistry.Field;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.ClientMath;
import de.jpx3.intave.share.Direction;

import java.util.Locale;

import static de.jpx3.intave.user.meta.ProtocolMetadata.*;

/** Dimension inputs for one spawn, in the observing client's protocol. */
final class EntityDimensions {
  private final EntityTypeData spawn;
  private final int protocol;
  private final String kind;
  private volatile boolean baby;
  private boolean marker;
  private String pose = "standing";
  private int sharedFlags;
  private boolean legacySpinAttack;
  private boolean legacySleeping;
  private float scale = 1;
  private int size;
  private int variant;
  private float radius = 3;
  private float interactionWidth = 1, interactionHeight = 1;
  private boolean standing;
  private int standTicks, previousStandTicks;
  private float peek, targetPeek;
  private Direction attachFace = Direction.DOWN;
  private boolean dirty;

  EntityDimensions(EntityTypeData spawn, int protocol) {
    this.spawn = spawn;
    this.protocol = protocol;
    kind = spawn.name().replace("_", "").toLowerCase(Locale.ROOT);
    // Pufferfish refresh their dimensions in the constructor starting in 1.17.
    dirty = !kind.equals("pufferfish") || protocol >= VER_1_17;
    if (kind.equals("salmon")) variant = 1;
    if (isCube()) size = 1;
  }

  boolean baby() {
    return baby;
  }

  float scale() {
    return scale;
  }

  void setBaby(boolean baby) {
    this.baby = baby;
    dirty = true;
  }

  void setVariant(int variant) {
    this.variant = variant;
    dirty = true;
  }

  void setRadius(float radius) {
    this.radius = radius;
    dirty = true;
  }

  void setInteractionSize(float width, float height) {
    interactionWidth = width;
    interactionHeight = height;
    dirty = true;
  }

  void setSize(int size) {
    this.size = size;
    dirty = true;
  }

  void setArmorStandFlags(boolean small, boolean marker) {
    this.marker = marker;
    setBaby(small);
  }

  void setScale(double value) {
    if (protocol < VER_1_20_5 || !spawn.isLivingEntity()) return;
    float limit = kind.equals("shulker") ? 3 : kind.equals("happyghast") ? 1 : 16;
    scale = Double.isNaN(value) ? 0.0625F : (float) Math.max(0.0625, Math.min(value, limit));
    if (kind.equals("enderdragon")) scale = 1;
    dirty = true;
  }

  void setLegacySleeping(boolean sleeping) {
    legacySleeping = sleeping;
    dirty = true;
  }

  void update(Field field, Object value) {
    if (field == null) return;
    // In 1.13 any synced entry refreshes a pufferfish. Later clients react to pose and puff state.
    if (protocol < VER_1_14 && kind.equals("pufferfish")) dirty = true;
    if (value == null) return;
    switch (field.key) {
      case "baby":
        if (value instanceof Boolean) baby = (boolean) value;
        else if (value instanceof Byte) {
          byte flags = (byte) value;
          if (spawn.isArmorStand()) {
            marker = (flags & 16) != 0;
            baby = (flags & 1) != 0;
          } else baby = field.name.equals("age") ? flags < 0 : flags != 0;
        } else return;
        break;
      case "pose":
        if (!(value instanceof Integer) || !spawn.isLivingEntity()) return;
        pose = field.values.getOrDefault((int) value, "standing");
        break;
      case "entity_flags":
        if (protocol >= VER_1_14 || !kind.equals("player") || !(value instanceof Byte)) return;
        sharedFlags = (byte) value;
        break;
      case "living_flags":
        if (protocol < VER_1_13 || protocol >= VER_1_14 || !kind.equals("player") || !(value instanceof Byte)) return;
        legacySpinAttack = ((byte) value & 4) != 0;
        break;
      case "size":
      case "slime_size":
        if (!(value instanceof Number) || !(isCube() || kind.equals("phantom"))) return;
        size = ((Number) value).intValue();
        break;
      case "puff_state":
      case "skeleton_type":
      case "skeleton_variant":
        if (!(value instanceof Number)) return;
        variant = ((Number) value).intValue();
        break;
      case "guardian_flags":
      case "status":
        if (!kind.equals("guardian") || protocol >= VER_1_11 || !(value instanceof Number)) return;
        variant = ((Number) value).intValue() & 4;
        break;
      case "type":
        if (!kind.equals("salmon")) return;
        if (value instanceof String) variant = value.equals("small") ? 0 : value.equals("large") ? 2 : 1;
        else if (value instanceof Integer) variant = (int) value;
        else return;
        break;
      case "state":
        if (!kind.equals("sniffer") || !(value instanceof Integer)) return;
        variant = (int) value;
        break;
      case "is_standing":
      case "standing":
        if (protocol < VER_1_14 || !kind.equals("polarbear") || !(value instanceof Boolean)) return;
        standing = (boolean) value;
        return;
      case "attached_face":
      case "attach_face":
        if (!kind.equals("shulker") || !(value instanceof Number)) return;
        attachFace = Direction.getFront(((Number) value).intValue());
        break;
      case "peek":
        if (!kind.equals("shulker") || !(value instanceof Byte)) return;
        targetPeek = (byte) value * 0.01F;
        return;
      case "radius":
        if (!kind.equals("areaeffectcloud") || !(value instanceof Float)) return;
        radius = (float) value;
        break;
      case "width":
      case "height":
        if (!kind.equals("interaction") || !(value instanceof Float)) return;
        if (field.key.equals("width")) interactionWidth = (float) value;
        else interactionHeight = (float) value;
        break;
      default: return;
    }
    dirty = true;
  }

  void tick() {
    // PolarBear refreshes from the current animation before advancing it for the next tick.
    if (previousStandTicks != standTicks) {
      previousStandTicks = standTicks;
      dirty = true;
    }
    int targetStand = standing ? 6 : 0;
    if (standTicks != targetStand) {
      standTicks += standing ? 1 : -1;
    }
    if (peek != targetPeek) {
      peek = peek < targetPeek ? Math.min(peek + 0.05F, targetPeek) : Math.max(peek - 0.05F, targetPeek);
      dirty = true;
    }
  }

  boolean needsRefresh() {
    return dirty;
  }

  HitboxSize compute() {
    dirty = false;
    HitboxSize base = spawn.size();
    if (pose.equals("sleeping") || legacySleeping) return HitboxSize.of(0.2F, 0.2F);
    if (kind.equals("areaeffectcloud")) return HitboxSize.of(radius * 2, 0.5F);
    if (kind.equals("interaction")) return HitboxSize.of(interactionWidth, interactionHeight);
    if ((kind.equals("player") || kind.equals("mannequin")) && pose.equals("dying")) return HitboxSize.of(0.2F, 0.2F);
    if (kind.equals("warden") && (pose.equals("digging") || pose.equals("emerging"))) return HitboxSize.of(base.width(), 1);
    HitboxSize size = defaultDimensions(base);
    return scale == 1 ? size : size.scaled(scale);
  }

  private HitboxSize defaultDimensions(HitboxSize base) {
    if (isCube()) {
      if (protocol < VER_1_14) return HitboxSize.of(0.51000005F * size, 0.51000005F * size);
      return base.scaled(protocol < VER_1_20_5 ? 0.255F * size : size);
    }
    switch (kind) {
      case "player":
      case "mannequin":
        return playerSize(base);
      case "armorstand":
        if (marker) return HitboxSize.zero();
        return baby && protocol >= VER_1_11 ? base.scaled(0.5F) : base;
      case "phantom":
        if (protocol < VER_1_14) return HitboxSize.of(0.9F + 0.2F * size, 0.5F + 0.1F * size);
        return base.scaled(protocol < VER_1_20_2 ? (base.width() + 0.2F * size) / base.width() : 1 + 0.15F * size);
      case "guardian":
        if (variant != 0) return HitboxSize.of(1.9975F, 1.9975F);
        break;
      case "skeleton":
        if (variant == 1 && protocol < VER_1_11) return protocol < VER_1_9
          ? HitboxSize.of(0.72F, 2.535F) : HitboxSize.of(0.7F, 2.4F);
        break;
      case "camel":
      case "camelhusk":
        if (protocol >= VER_26_2 && baby) return HitboxSize.of(0.95F, pose.equals("sitting") ? 0.425F : 1.4F);
        if (pose.equals("sitting")) base = HitboxSize.of(base.width(), base.height() - 1.43F);
        break;
      case "sniffer":
        if (protocol >= VER_1_20_1 && variant == 5) base = HitboxSize.of(base.width(), base.height() - 0.4F);
        break;
    }
    if (baby) base = babyDimensions(base);
    switch (kind) {
      case "goat": return pose.equals("long_jumping") ? base.scaled(0.7F) : base;
      case "polarbear": return previousStandTicks == 0 ? base : HitboxSize.of(base.width(), base.height() * (1 + previousStandTicks / 6F));
      case "pufferfish": return base.scaled(variant == 0 ? 0.5F : variant == 1 ? 0.7F : 1);
      case "salmon": return variant == 0 ? base.scaled(0.5F) : variant == 2 ? base.scaled(1.5F) : base;
      case "shulker":
        if (protocol >= VER_26_2 && attachFace == Direction.DOWN && peek > 0) return HitboxSize.of(base.width(), base.height() * (1 + peek));
        break;
    }
    return base;
  }

  private boolean isCube() {
    return kind.equals("slime") || kind.equals("lavaslime") || kind.equals("magmacube") || kind.equals("sulfurcube");
  }

  private HitboxSize playerSize(HitboxSize base) {
    if (protocol < VER_1_14) {
      boolean gliding = protocol >= VER_1_9 && (sharedFlags & 128) != 0;
      boolean swimming = protocol >= VER_1_13 && (sharedFlags & 16) != 0;
      if (gliding || swimming || legacySpinAttack) return HitboxSize.of(0.6F, 0.6F);
      if (protocol >= VER_1_9 && (sharedFlags & 2) != 0) return HitboxSize.of(0.6F, 1.65F);
      return base;
    }
    switch (pose) {
      case "crouching": return Pose.poseSizesByVersion(protocol).get(Pose.CROUCHING);
      case "fall_flying": return Pose.poseSizesByVersion(protocol).get(Pose.FALL_FLYING);
      case "swimming": return Pose.poseSizesByVersion(protocol).get(Pose.SWIMMING);
      case "spin_attack": return Pose.poseSizesByVersion(protocol).get(Pose.SPIN_ATTACK);
      default: return base;
    }
  }

  private HitboxSize babyDimensions(HitboxSize base) {
    switch (kind) {
      case "happyghast": return base.scaled(0.2375F);
      case "turtle": return base.scaled(0.3F);
      case "armadillo": return base.scaled(0.6F);
      case "dolphin": return base.scaled(0.65F);
      case "camel":
      case "camelhusk": return base.scaled(protocol >= VER_26_1_1 ? 0.6F : protocol >= VER_1_20_2 ? 0.45F : 0.5F);
    }
    if (protocol >= VER_26_1_1) {
      switch (kind) {
        case "zombie": case "frostbite": case "zombievillager": case "zombifiedpiglin": case "husk": case "drowned": case "piglin": case "villager":
          return HitboxSize.of(0.49F, protocol >= VER_26_2 ? 0.98F : 0.99F);
        case "horse": case "skeletonhorse": case "zombiehorse": return base.scaled(0.7F);
        case "fox": return base.scaled(0.6F);
        case "rabbit": return HitboxSize.of(0.24F, 0.4F);
        case "axolotl": return protocol >= VER_26_2 ? HitboxSize.of(0.375F, 0.21F) : HitboxSize.of(0.5F, 0.25F);
        case "squid": case "glowsquid": return HitboxSize.of(0.5F, protocol >= VER_26_2 ? 0.5F : 0.63F);
        case "chicken": return HitboxSize.of(0.3F, 0.4F);
        case "goat": return protocol >= VER_26_2 ? HitboxSize.of(0.45F, 0.65F) : base.scaled(0.55F);
      }
    }
    if (protocol >= VER_26_2) {
      switch (kind) {
        case "cat": case "ocelot": return HitboxSize.of(0.3F, 0.35F);
        case "cow": case "mooshroom": return HitboxSize.of(0.45F, 0.7F);
        case "hoglin": case "zoglin": return HitboxSize.of(0.75F, 0.85F);
        case "pig": return HitboxSize.of(0.45F, 0.45F);
        case "polarbear": return HitboxSize.of(0.7F, 0.7F);
        case "sheep": return HitboxSize.of(0.45F, 0.65F);
        case "strider": return HitboxSize.of(0.45F, 0.85F);
        case "wolf": return HitboxSize.of(0.3F, 0.425F);
      }
    }
    return base.scaled(0.5F);
  }

  BoundingBox shulkerShape() {
    double half = scale * 0.5;
    BoundingBox closed = new BoundingBox(-half, 0, -half, half, scale, half);
    float extension = (0.5F - ClientMath.sin((0.5F + peek) * (float) Math.PI) * 0.5F) * scale;
    Direction opening = attachFace.getOpposite();
    return closed.expand(extension * opening.offsetX(), extension * opening.offsetY(), extension * opening.offsetZ());
  }
}

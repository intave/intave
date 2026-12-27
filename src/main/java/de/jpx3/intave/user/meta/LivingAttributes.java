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

import de.jpx3.intave.player.attribute.Attribute;
import de.jpx3.intave.player.attribute.AttributeInstance;
import de.jpx3.intave.player.attribute.AttributeModifier;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.player.effect.Effects;

import java.util.*;
import java.util.function.Predicate;

public class LivingAttributes {
  private final Effects effects = new Effects();
  private volatile Map<AttributeType, AttributeInstance> attributes = Collections.emptyMap();
  protected volatile int clientProtocol;

  public LivingAttributes(int clientProtocol) {
    this.clientProtocol = clientProtocol;
  }

  public synchronized void define(AttributeType type, double baseValue) {
    replaceAttribute(type, new AttributeInstance(type, clientProtocol).withBaseValue(baseValue));
  }

  public Effects potions() {
    return effects;
  }

  public void setupAttributes() {
    replaceAttributeSnapshot(Collections.emptyMap());
  }

  public synchronized void applyClientProtocol(int protocol) {
    if (clientProtocol == protocol) {
      return;
    }
    Map<String, Attribute> previous = attributeSnapshot();
    clientProtocol = protocol;
    replaceAttributeSnapshot(previous);
  }

  public double movementSpeed() {
    return clampMovementSpeed(attributeValue(AttributeType.MOVEMENT_SPEED));
  }

  public double movementSpeed(Predicate<? super AttributeModifier> filter, double additionalBaseMultiplier) {
    AttributeInstance speed = attributes.get(AttributeType.MOVEMENT_SPEED);
    return speed == null ? 0.0D : clampMovementSpeed(speed.value(filter, additionalBaseMultiplier));
  }

  static double clampMovementSpeed(double speed) {
    // Vanilla bounds the final attribute value. High Slowness can make the product negative.
    return Double.isNaN(speed) ? 0.0D : Math.max(0.0D, Math.min(1024.0D, speed));
  }

  public double scale() {
    return boundedAttributeValue(AttributeType.SCALE, Double.NaN, 0.0625D, 16.0D);
  }

  public double jumpStrength() {
    return attributeValue(AttributeType.JUMP_STRENGTH);
  }

  public double gravity() {
    return boundedAttributeValue(AttributeType.GRAVITY, 0.08D, -1.0D, 1.0D);
  }

  public double stepHeight() {
    return boundedAttributeValue(AttributeType.STEP_HEIGHT, 0.6D, 0.0D, 10.0D);
  }

  public double movementEfficiency() {
    return unitIntervalAttributeValue(AttributeType.MOVEMENT_EFFICIENCY);
  }

  public double waterMovementEfficiency() {
    return unitIntervalAttributeValue(AttributeType.WATER_MOVEMENT_EFFICIENCY);
  }

  public boolean hasWaterMovementEfficiency() {
    return hasAttribute(AttributeType.WATER_MOVEMENT_EFFICIENCY);
  }

  public double airDragModifier() {
    return boundedAttributeValue(AttributeType.AIR_DRAG_MODIFIER, 1.0D, 0.0D, 2048.0D);
  }

  public double bounciness() {
    return boundedAttributeValue(AttributeType.BOUNCINESS, 0.0D, 0.0D, 1.0D);
  }

  public double frictionModifier() {
    return boundedAttributeValue(AttributeType.FRICTION_MODIFIER, 1.0D, 0.0D, 2048.0D);
  }

  private double unitIntervalAttributeValue(AttributeType type) {
    return boundedAttributeValue(type, 0.0D, 0.0D, 1.0D);
  }

  protected double boundedAttributeValue(
    AttributeType type,
    double defaultValue,
    double minValue,
    double maxValue
  ) {
    if (!hasAttribute(type)) {
      return defaultValue;
    }

    double value = attributeValue(type);
    return Double.isNaN(value) ? minValue : Math.max(minValue, Math.min(maxValue, value));
  }

  public double attributeValue(AttributeType type) {
    AttributeInstance instance = attributes.get(type);
    return instance == null ? Double.NaN : instance.value();
  }

  public double attributeValue(AttributeType type, Predicate<? super AttributeModifier> filter) {
    AttributeInstance instance = attributes.get(type);
    return instance == null ? Double.NaN : instance.value(filter);
  }

  public synchronized List<AttributeModifier> modifiersOf(Attribute attribute) {
    AttributeInstance instance = attributes.get(AttributeType.byKey(attribute.attributeKey()));
    return instance == null ? null : instance.mutableModifiers();
  }

  public synchronized void setModifierEnabled(AttributeType type, AttributeModifier modifier, boolean enabled) {
    AttributeInstance instance = attributes.get(type);
    if (instance != null) {
      instance.setModifierEnabled(modifier, enabled);
    }
  }

  public Map<String, Attribute> attributeSnapshot() {
    Map<String, Attribute> snapshot = new HashMap<>();
    for (AttributeInstance instance : attributes.values()) {
      Attribute attribute = instance.snapshot();
      snapshot.put(attribute.attributeKey(), attribute);
    }
    return snapshot;
  }

  public synchronized void replaceAttributeSnapshot(Map<String, Attribute> snapshot) {
    // Older recordings use the host's attribute names and may omit defaults known to this client.
    Map<AttributeType, AttributeInstance> restored = new EnumMap<>(AttributeType.class);
    snapshot.forEach((key, recorded) -> {
      AttributeType type = AttributeType.byKey(key);
      if (type != null && type.supportedBy(clientProtocol)) {
        restored.put(type, AttributeInstance.fromSnapshot(type, clientProtocol, recorded));
      }
    });
    for (AttributeType type : AttributeType.values()) {
      if (type.supportedBy(clientProtocol) && !restored.containsKey(type)) {
        restored.put(type, new AttributeInstance(type, clientProtocol));
      }
    }
    attributes = restored;
  }

  public Attribute findAttribute(AttributeType type) {
    AttributeInstance instance = attributes.get(type);
    return instance == null ? null : instance.baseAttribute();
  }

  public boolean hasAttribute(AttributeType type) {
    return attributes.containsKey(type);
  }

  public void updateWireAttributes(List<Attribute> updates) {
    for (Attribute update : updates) {
      Attribute tracked = findWireAttribute(update.attributeKey());
      if (tracked != null) {
        updateAttribute(tracked, update.baseValue(), update.modifiers());
      }
    }
  }

  public Attribute findWireAttribute(String key) {
    return findAttribute(AttributeType.byWireKey(key, clientProtocol));
  }

  public synchronized void modifyBaseValue(AttributeType type, double baseValue) {
    AttributeInstance current = attributes.get(type);
    if (current != null) {
      replaceAttribute(type, current.withBaseValue(baseValue));
    }
  }

  public synchronized void updateAttribute(Attribute tracked, double baseValue, Collection<AttributeModifier> modifiers) {
    AttributeType type = AttributeType.byKey(tracked.attributeKey());
    AttributeInstance current = attributes.get(type);
    if (current != null) {
      replaceAttribute(type, current.withBaseValueAndModifiers(baseValue, modifiers));
    }
  }

  private void replaceAttribute(AttributeType type, AttributeInstance instance) {
    Map<AttributeType, AttributeInstance> updated = new EnumMap<>(attributes);
    updated.put(type, instance);
    attributes = updated;
  }
}

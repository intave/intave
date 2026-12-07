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

package de.jpx3.intave.player.attribute;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

public final class AttributeInstance {
  private static final Predicate<AttributeModifier> ALL_MODIFIERS = modifier -> true;
  private final Attribute baseAttribute;
  private final CopyOnWriteArrayList<AttributeModifier> modifiers;
  private volatile Double cachedValue;

  public AttributeInstance(PlayerAttributeType type, int protocol) {
    this(Attribute.newBuilder().withAttributeKey(type.keyFor(protocol)).withBaseValue(type.defaultValue()).build(),
      Collections.emptyList());
  }

  public static AttributeInstance fromSnapshot(PlayerAttributeType type, int protocol, Attribute snapshot) {
    Attribute base = Attribute.newBuilder(snapshot).withAttributeKey(type.keyFor(protocol))
      .withAttributeModifiers(Collections.emptySet()).build();
    return new AttributeInstance(base, snapshot.modifiers());
  }

  private AttributeInstance(Attribute baseAttribute, Collection<AttributeModifier> modifiers) {
    this.baseAttribute = baseAttribute;
    this.modifiers = new CopyOnWriteArrayList<>(modifiers);
    this.cachedValue = value(ALL_MODIFIERS);
  }

  public Attribute baseAttribute() {
    return baseAttribute;
  }

  public Attribute snapshot() {
    return Attribute.newBuilder(baseAttribute).withAttributeModifiers(new LinkedHashSet<>(modifiers)).build();
  }

  public AttributeInstance withBaseValue(double baseValue) {
    return withBaseValueAndModifiers(baseValue, modifiers);
  }

  public AttributeInstance withBaseValueAndModifiers(double baseValue, Collection<AttributeModifier> modifiers) {
    return new AttributeInstance(Attribute.newBuilder(baseAttribute).withBaseValue(baseValue).build(), modifiers);
  }

  public double value() {
    Double cached = cachedValue;
    return cached != null ? cached : value(ALL_MODIFIERS);
  }

  public synchronized List<AttributeModifier> mutableModifiers() {
    // Callers can retain and edit this list until the next attribute update.
    cachedValue = null;
    return modifiers;
  }

  public synchronized void setModifierEnabled(AttributeModifier modifier, boolean enabled) {
    boolean changed = enabled ? modifiers.addIfAbsent(modifier) : modifiers.remove(modifier);
    if (changed && cachedValue != null) {
      cachedValue = value(ALL_MODIFIERS);
    }
  }

  public double value(Predicate<? super AttributeModifier> filter) {
    double base = baseAttribute.baseValue();
    if (modifiers.isEmpty()) return base;
    AttributeModifier[] snapshot = modifiers.toArray(new AttributeModifier[0]);
    for (AttributeModifier modifier : snapshot) {
      if (filter.test(modifier) && modifier.operation() == AttributeModifier.Operation.ADD_NUMBER) {
        base += modifier.amount();
      }
    }
    double value = base;
    for (AttributeModifier modifier : snapshot) {
      if (filter.test(modifier) && modifier.operation() == AttributeModifier.Operation.MULTIPLY_PERCENTAGE) {
        value += base * modifier.amount();
      }
    }
    for (AttributeModifier modifier : snapshot) {
      if (filter.test(modifier) && modifier.operation() == AttributeModifier.Operation.ADD_PERCENTAGE) {
        value *= 1.0D + modifier.amount();
      }
    }
    return value;
  }
}

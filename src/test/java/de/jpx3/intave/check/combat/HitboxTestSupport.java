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

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.MetaCheck;
import de.jpx3.intave.item.ItemComponentPatch;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.trustfactor.TrustFactorConfiguration;
import de.jpx3.intave.trustfactor.TrustFactorService;
import de.jpx3.intave.user.User;
import sun.reflect.ReflectionFactory;

import java.util.Map;

public final class HitboxTestSupport {
  static final MinecraftKey RANGE = MinecraftKey.withDefaultNamespace("attack_range");

  private HitboxTestSupport() {
  }

  static void equip(User user, int slot, String type, ItemComponentPatch patch) {
    int protocol = user.protocolVersion();
    ItemStack stack = new ItemStack(MinecraftKey.withDefaultNamespace(type), 1, protocol);
    stack.setComponents(patch);
    user.meta().inventory().playerInventory().update(protocol, 0, false, Map.of(36 + slot, stack), false, null).run();
  }

  static ItemComponentPatch range(float maximum, float creativeMaximum, float margin) {
    return range(0, maximum, 0, creativeMaximum, margin);
  }

  static ItemComponentPatch range(float minimum, float maximum, float creativeMinimum, float creativeMaximum, float margin) {
    return ItemComponentPatch.EMPTY.with(RANGE, ItemComponentValue.fields(Map.of(
      "min_reach", ItemComponentValue.of(minimum), "max_reach", ItemComponentValue.of(maximum),
      "min_creative_reach", ItemComponentValue.of(creativeMinimum), "max_creative_reach", ItemComponentValue.of(creativeMaximum),
      "hitbox_margin", ItemComponentValue.of(margin), "mob_factor", ItemComponentValue.of(1F)
    )));
  }

  // Supply the timeout settings and decrementers normally initialized at plugin startup.
  public static Hitbox create(TrustFactorConfiguration settings) throws ReflectiveOperationException {
    var trust = withoutConstructor(TrustFactorService.class);
    setField(TrustFactorService.class, trust, "trustFactorConfiguration", settings);
    var plugin = withoutConstructor(IntavePlugin.class);
    setField(IntavePlugin.class, plugin, "trustFactorService", trust);
    var check = withoutConstructor(Hitbox.class);
    setField(Check.class, check, "plugin", plugin);
    setField(Check.class, check, "configurationKey", "hitbox");
    setField(Check.class, check, "enabled", true);
    setField(MetaCheck.class, check, "metaClass", Hitbox.HitboxMeta.class);
    setField(Hitbox.class, check, "timeoutDecrementer", new CheckViolationLevelDecrementer(check, "applicable-thresholds.timeout", 0.1875));
    setField(Hitbox.class, check, "reachDecrementer", new CheckViolationLevelDecrementer(check, "applicable-thresholds.reach", 0.25));
    setField(Hitbox.class, check, "hitboxDecrementer", new CheckViolationLevelDecrementer(check, "applicable-thresholds.hitbox", 0.0625));
    return check;
  }

  private static <T> T withoutConstructor(Class<T> type) throws ReflectiveOperationException {
    return type.cast(ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(type, Object.class.getConstructor()).newInstance());
  }

  private static void setField(Class<?> owner, Object instance, String name, Object value) throws ReflectiveOperationException {
    var field = owner.getDeclaredField(name);
    field.setAccessible(true);
    field.set(instance, value);
  }
}

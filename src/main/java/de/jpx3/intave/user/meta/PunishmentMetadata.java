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

import com.google.common.collect.Lists;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.other.Cloud;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.jetbrains.annotations.Nullable;

public final class PunishmentMetadata {
  public static final long DAMAGE_CANCEL_LIGHT_DURATION = 80_000;
  private static final long DAMAGE_CANCEL_MEDIUM_DURATION = 40_000;
  private static final long DAMAGE_CANCEL_HEAVY_DURATION = 5_000;
  private static final long BLOCKING_DAMAGE_CANCEL_DURATION = 15_000;

  private static final long DAMAGE_CANCEL_FIRST_HIT_DURATION = 60_000;

  private static final long NO_CRITICAL_HITS_DURATION = 120_000;
  private static final long GARBAGE_HITS_DURATION = 120_000;
  private static final long BURN_LONGER_DURATION = 120_000;

  private final Map<AttackNerfStrategy, AttackNerfer> attackNerfersMap = new HashMap<>();
  private final List<AttackNerfer> attackNerfers;

  public int damageTicksBefore = -1;
  public int appliedDamageTicks = -1;
  public long timeLastBlockCancel;
  public long timeLastSneakToggleCancel;

  public double velocityIncreaseTokens = 6;
  public long lastVelocityIncreaseReset = System.currentTimeMillis();

  public int lastLowVelocityApplyId = -1;
  public long lastSwing = 0;

  public final Map<Integer, Long> lastTimeValidHurttimeAttack = new ConcurrentHashMap<>();
  public long hitDelay = 600;

  public PunishmentMetadata(Player player) {
    this.attackNerfers = Lists.newArrayList(
      new AttackNerfer(AttackNerfStrategy.CANCEL, DAMAGE_CANCEL_HEAVY_DURATION),
      new AttackNerfer(AttackNerfStrategy.SHORT_CANCEL, 500),
      new AttackNerfer(AttackNerfStrategy.HT_SPOOF, 750),
      new AttackNerfer(AttackNerfStrategy.CANCEL_FIRST_HIT, DAMAGE_CANCEL_FIRST_HIT_DURATION),
      new AttackNerfer(AttackNerfStrategy.CRITICALS, NO_CRITICAL_HITS_DURATION),
      new AttackNerfer(AttackNerfStrategy.DMG_HIGH, DAMAGE_CANCEL_HEAVY_DURATION),
      new AttackNerfer(AttackNerfStrategy.RECEIVE_MORE_KNOCKBACK, DAMAGE_CANCEL_LIGHT_DURATION),
      new AttackNerfer(AttackNerfStrategy.APPLY_LESS_KNOCKBACK, DAMAGE_CANCEL_LIGHT_DURATION),
      new AttackNerfer(AttackNerfStrategy.DMG_MEDIUM, DAMAGE_CANCEL_MEDIUM_DURATION),
      new AttackNerfer(AttackNerfStrategy.DMG_LIGHT, DAMAGE_CANCEL_LIGHT_DURATION),
      new AttackNerfer(AttackNerfStrategy.HT_LIGHT, DAMAGE_CANCEL_LIGHT_DURATION),
      new AttackNerfer(AttackNerfStrategy.BURN_LONGER, BURN_LONGER_DURATION),
      new AttackNerfer(AttackNerfStrategy.BLOCKING, BLOCKING_DAMAGE_CANCEL_DURATION, true),
      new AttackNerfer(AttackNerfStrategy.DMG_ARMOR, DAMAGE_CANCEL_LIGHT_DURATION),
      new AttackNerfer(AttackNerfStrategy.DMG_ARMOR_INEFFECTIVE, DAMAGE_CANCEL_MEDIUM_DURATION, true),
      new AttackNerfer(AttackNerfStrategy.GARBAGE_HITS, GARBAGE_HITS_DURATION)
    );
    for (AttackNerfer attackNerfer : attackNerfers) {
      this.attackNerfersMap.put(attackNerfer.type, attackNerfer);
    }
  }

  public List<AttackNerfer> allNerfers() {
    return attackNerfers;
  }

  public List<AttackNerfer> activeNerfers() {
    return attackNerfers.stream().filter(AttackNerfer::active).collect(Collectors.toList());
  }

  public AttackNerfer nerferOfType(AttackNerfStrategy type) {
    return attackNerfersMap.get(type);
  }

  public static final class AttackNerfer {
    private final AttackNerfStrategy type;
    private volatile Class<? extends Check> source;
    private final long duration;
    private final boolean inverseEvent;
    private int executed = 0;
    private int limit = -1;
    private boolean permanent = false;
    private long activated;
    private long ipExpiry;
    private long modelExpiry;
    private boolean show = true;

    private AttackNerfer(AttackNerfStrategy type, long duration) {
      this(type, duration, false);
    }

    private AttackNerfer(AttackNerfStrategy type, long duration, boolean inverseEvent) {
      this.type = type;
      this.duration = duration;
      this.inverseEvent = inverseEvent;
    }

    @Nullable
    public Class<? extends Check> source() {
      return !activeForAccount() && activeForIp() ? Cloud.class : source;
    }

    public void activate() {
      activate(null);
    }

    public void activate(Class<? extends Check> source) {
      this.source = source;
      limit = -1;
      activated = System.currentTimeMillis();
    }

    public void activateUntil(long until) {
      if (until < System.currentTimeMillis()) {
        return;
      }
      if (until == Long.MAX_VALUE) {
        activatePermanently();
        return;
      }
      source = null;
      limit = -1;
      activated = until - duration;
    }

    public void activateOnce(Class<? extends Check> source) {
      if (permanent) {
        return;
      }
      this.source = source;
      activated = System.currentTimeMillis() + 3_000 - duration;
      limit = 3;
      executed = 0;
    }

    public void activatePermanently() {
      activatePermanently(null);
    }

    public void activatePermanently(Class<? extends Check> source) {
      this.source = source;
      permanent = true;
      activated = System.currentTimeMillis();
    }

    public void activateForIpUntil(long expires) {
      ipExpiry = Math.max(ipExpiry, expires);
    }

    public void activateForModelUntil(long expires) {
      modelExpiry = Math.max(modelExpiry, expires);
    }

    public void clearModelMitigation() {
      modelExpiry = 0;
    }

    private boolean activeForIp() {
      long deadline = Math.max(ipExpiry, modelExpiry);
      return deadline != 0 && System.currentTimeMillis() < deadline;
    }

    public boolean active() {
      return activeForIp() || activeForAccount();
    }

    public boolean activeForAccount() {
      if (permanent) {
        return true;
      }
      if (limit == -1) {
        return System.currentTimeMillis() - activated < duration;
      } else {
        return executed < limit;// && System.currentTimeMillis() - activated < 750;
      }
    }

    public AttackNerfStrategy strategy() {
      return type;
    }

    public long expiry() {
      return Math.max(Math.max(ipExpiry, modelExpiry), accountExpiry());
    }

    public long accountExpiry() {
      return permanent ? Long.MAX_VALUE : activated + duration;
    }

    public long defaultDuration() {
      return duration;
    }

    public boolean inverseEvent() {
      return inverseEvent;
    }

    public void markExecuted() {
      executed++;
    }

    public String name() {
      return type.typeName();
    }

    public boolean hidden() {
      return !show;
    }
  }
}

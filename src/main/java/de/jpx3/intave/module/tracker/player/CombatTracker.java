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

package de.jpx3.intave.module.tracker.player;

import com.google.common.cache.CacheBuilder;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.DamageEventPacket;
import de.jpx3.intave.packet.contract.immutable.EntityDestroyPacket;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.packet.contract.immutable.EntityMetadataPacket;
import de.jpx3.intave.packet.contract.immutable.EntitySpawnData;
import de.jpx3.intave.packet.contract.immutable.EntityStatusPacket;
import de.jpx3.intave.packet.contract.immutable.JoinGamePacket;
import de.jpx3.intave.packet.contract.immutable.RespawnPacket;
import de.jpx3.intave.packet.contract.immutable.UpdateHealthPacket;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserLocal;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.LongSupplier;

import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.share.EntityUseAction.ATTACK;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_19_4;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_2;
import static java.util.concurrent.TimeUnit.MILLISECONDS;

public final class CombatTracker extends Module {
  private static final long LEGACY_WINDOW = MILLISECONDS.toNanos(200);
  private static final long DIRECT_WINDOW = MILLISECONDS.toNanos(500);
  private static final long KILL_WINDOW = MILLISECONDS.toNanos(250);

  private final UserLocal<Session> sessions = UserLocal.withInitial(Session::new);
  // A hurt notification is broadcast to every viewer. Track competitors across connections,
  // including modern clients attacking the same target as a legacy client.
  private final ConcurrentMap<Integer, Attack> latestAttacks = CacheBuilder.newBuilder()
    .maximumSize(8192).<Integer, Attack>build().asMap();
  private final LongSupplier clock;

  public CombatTracker() {
    this(System::nanoTime);
  }

  CombatTracker(LongSupplier clock) {
    this.clock = clock;
  }

  private Session session(User user) {
    return sessions.getForSession(user, session -> session.owner);
  }

  public Statistics statistics(User user) {
    return session(user).statistics;
  }

  /** Player targets since login, including attempts that did not land. */
  public Map<UUID, OpponentStatistics> opponents(User user) {
    return Collections.unmodifiableMap(new HashMap<>(session(user).opponents));
  }

  public @Nullable OpponentStatistics opponent(User user, UUID playerId) {
    return session(user).opponents.get(playerId);
  }

  @OnReceive(stage = AFTER)
  public void receiveInteraction(User user, EntityInteraction packet) {
    if (packet.action() != ATTACK || packet.entityId() == user.entityId()) {
      return;
    }
    Session session = session(user);
    if (session.dead) {
      return;
    }
    int id = packet.entityId();
    int attacker = user.entityId();
    long now = clock.getAsLong();
    Attack attack = latestAttacks.compute(id, (key, previous) -> new Attack(attacker, now, previous));
    Target target = session.targets.computeIfAbsent(id, key -> new Target(user.meta().connection().serverEntityById(key)));
    target.attack(attack);
    session.record(target, AttackEvent.ATTEMPT);
  }

  @OnSend(stage = AFTER)
  public void sentDamage(User user, DamageEventPacket packet) {
    int self = user.entityId();
    Session session = session(user);
    if (packet.entityId() == self) {
      session.hurtEvents++;
      session.publish();
      return;
    }
    Target target = session.targets.get(packet.entityId());
    if (target == null) {
      return;
    }
    if (packet.sourceCauseId() != self || packet.sourceDirectId() != self) {
      target.lastHit = null;
    } else if (target.directHit(clock.getAsLong())) {
      session.record(target, AttackEvent.DIRECT_HIT);
    }
  }

  @OnSend(stage = AFTER)
  public void sentStatus(User user, EntityStatusPacket packet) {
    Byte status = packet.status();
    if (status == null) {
      return;
    }
    int target = packet.entityId();
    boolean self = target == user.entityId();
    Session session = session(user);
    switch (status) {
      case 2:
        if (user.protocolVersion() < VER_1_19_4) {
          if (self) {
            session.hurtEvents++;
            session.publish();
          } else {
            Target attacked = session.targets.get(target);
            if (attacked != null && attacked.legacyHit(latestAttacks.get(target), clock.getAsLong())) {
              session.record(attacked, AttackEvent.ESTIMATED_HIT);
            }
          }
        }
        break;
      case 3:
        session.death(target, clock.getAsLong());
        break;
      case 29:
        if (self) {
          session.shieldBlocks++;
          session.publish();
        }
        break;
      case 30:
        if (self) {
          session.shieldBreaks++;
          session.publish();
        }
        break;
      case 35:
        if (self) {
          session.totemUses++;
          session.publish();
        } else {
          session.targets.remove(target);
        }
        break;
      default:
        break;
    }
  }

  @OnSend(stage = AFTER)
  public void sentMetadata(User user, EntityMetadataPacket packet) {
    Float health = packet.health();
    if (health != null && health <= 0) {
      session(user).death(packet.entityId(), clock.getAsLong());
    }
  }

  @OnSend(stage = AFTER)
  public void sentHealth(User user, UpdateHealthPacket packet) {
    float health = packet.health();
    if (!Float.isFinite(health)) {
      return;
    }
    Session session = session(user);
    health = Math.max(0, health);
    if (session.dead && health > 0) {
      session.health = Float.NaN;
      session.dead = false;
    }
    boolean changed = !Float.isNaN(session.health) && health != session.health;
    if (changed) {
      session.healthLost += Math.max(0, session.health - health);
      session.healthRestored += Math.max(0, health - session.health);
    }
    session.health = health;
    if (health == 0 && !session.dead) {
      session.died();
    } else if (changed) {
      session.publish();
    }
  }

  @OnSend(stage = AFTER)
  public void sentSpawn(User user, EntitySpawnData packet) {
    // A replacement spawn can reuse an ID without a preceding destroy.
    session(user).targets.remove(packet.entityId());
  }

  @OnSend(stage = AFTER)
  public void sentDestroy(User user, EntityDestroyPacket packet) {
    Session session = session(user);
    for (int i = 0; i < packet.entityCount(); i++) {
      session.targets.remove(packet.entityId(i));
    }
  }

  @OnSend(stage = AFTER)
  public void sentJoin(User user, JoinGamePacket packet) {
    session(user).resetWorld(false);
  }

  @OnSend(stage = AFTER)
  public void sentRespawn(User user, RespawnPacket packet) {
    boolean keepData = user.protocolVersion() >= VER_1_21_2 && packet.isKeepMaskAvailable() && (packet.keepMask() & 2) != 0;
    session(user).resetWorld(keepData);
  }

  private static final class Attack {
    final int attacker;
    final long time;
    final long otherAttackerTime;

    Attack(int attacker, long time, Attack previous) {
      this.attacker = attacker;
      this.time = time;
      if (previous == null) {
        otherAttackerTime = time - LEGACY_WINDOW;
      } else {
        otherAttackerTime = previous.attacker == attacker ? previous.otherAttackerTime : previous.time;
      }
    }
  }

  private static final class Target {
    private final @Nullable UUID playerId;
    private final @Nullable String playerName;
    private final Deque<Attack> pending = new ArrayDeque<>(4);
    private Attack lastHit;
    private long hitTime;

    Target(@Nullable Entity entity) {
      playerId = entity != null && entity.isPlayer ? entity.entityUuid() : null;
      playerName = playerId == null ? null : entity.playerName();
    }

    void attack(Attack attack) {
      // Multiple attacks may reach the server before their damage notifications arrive.
      while (!pending.isEmpty() && (pending.size() >= 16 || attack.time - pending.getFirst().time > DIRECT_WINDOW)) {
        pending.removeFirst();
      }
      pending.addLast(attack);
    }

    boolean directHit(long now) {
      while (!pending.isEmpty()) {
        Attack attempt = pending.removeFirst();
        if (now - attempt.time <= DIRECT_WINDOW) {
          lastHit = attempt;
          hitTime = now;
          return true;
        }
      }
      return false;
    }

    boolean legacyHit(@Nullable Attack latest, long now) {
      Attack attempt = pending.peekLast();
      pending.clear();
      if (lastHit != latest) {
        lastHit = null;
      }
      if (attempt == null || attempt != latest || now - attempt.time > LEGACY_WINDOW
        || attempt.time - attempt.otherAttackerTime < LEGACY_WINDOW) {
        return false;
      }
      lastHit = attempt;
      hitTime = now;
      return true;
    }
  }

  private enum AttackEvent {
    ATTEMPT, DIRECT_HIT, ESTIMATED_HIT, ESTIMATED_KILL
  }

  // Only the connection event loop mutates a session. Other threads read immutable snapshots.
  private static final class Session {
    final User owner;
    final Map<UUID, OpponentStatistics> opponents = new ConcurrentHashMap<>();
    volatile Statistics statistics;
    final Map<Integer, Target> targets = new LinkedHashMap<Integer, Target>(16, 0.75F, true) {
      @Override
      protected boolean removeEldestEntry(Map.Entry<Integer, Target> eldest) {
        return size() > 16;
      }
    };
    int deaths;
    int hurtEvents;
    int shieldBlocks;
    int shieldBreaks;
    int totemUses;
    double healthLost;
    double healthRestored;
    float health = Float.NaN;
    boolean dead;

    Session(User owner) {
      this.owner = owner;
      publish();
    }

    void publish() {
      statistics = new Statistics(this, null);
    }

    void record(Target target, AttackEvent event) {
      if (target.playerId != null) {
        OpponentStatistics previous = opponents.get(target.playerId);
        opponents.put(target.playerId, new OpponentStatistics(previous, target.playerName, event));
      }
      statistics = new Statistics(this, event);
    }

    void died() {
      if (!dead) {
        deaths++;
        dead = true;
        targets.clear();
        publish();
      }
    }

    void death(int entityId, long now) {
      if (entityId == owner.entityId()) {
        died();
        return;
      }
      Target target = targets.remove(entityId);
      if (target != null && target.lastHit != null && now - target.hitTime <= KILL_WINDOW) {
        record(target, AttackEvent.ESTIMATED_KILL);
      }
    }

    void resetWorld(boolean keepData) {
      targets.clear();
      if (!keepData) {
        dead = false;
        health = Float.NaN;
      }
    }
  }

  public static class AttackStatistics {
    public final int attackAttempts;
    public final int directHits;
    public final int estimatedHits;
    public final int estimatedKills;

    private AttackStatistics(@Nullable AttackStatistics previous, @Nullable AttackEvent event) {
      attackAttempts = (previous == null ? 0 : previous.attackAttempts) + (event == AttackEvent.ATTEMPT ? 1 : 0);
      directHits = (previous == null ? 0 : previous.directHits) + (event == AttackEvent.DIRECT_HIT ? 1 : 0);
      estimatedHits = (previous == null ? 0 : previous.estimatedHits) + (event == AttackEvent.ESTIMATED_HIT ? 1 : 0);
      estimatedKills = (previous == null ? 0 : previous.estimatedKills) + (event == AttackEvent.ESTIMATED_KILL ? 1 : 0);
    }

    public int successfulHits() {
      return directHits + estimatedHits;
    }

    public double hitRate() {
      return attackAttempts == 0 ? 0 : (double) successfulHits() / attackAttempts;
    }
  }

  public static final class OpponentStatistics extends AttackStatistics {
    public final @Nullable String playerName;

    private OpponentStatistics(@Nullable OpponentStatistics previous, @Nullable String name, AttackEvent event) {
      super(previous, event);
      playerName = name == null && previous != null ? previous.playerName : name;
    }
  }

  /** Immutable totals since login. Health changes are observed deltas, including non-combat changes. */
  public static final class Statistics extends AttackStatistics {
    public final int deaths;
    public final int hurtEvents;
    public final int shieldBlocks;
    public final int shieldBreaks;
    public final int totemUses;
    public final double healthLost;
    public final double healthRestored;

    private Statistics(Session session, @Nullable AttackEvent event) {
      super(session.statistics, event);
      deaths = session.deaths;
      hurtEvents = session.hurtEvents;
      shieldBlocks = session.shieldBlocks;
      shieldBreaks = session.shieldBreaks;
      totemUses = session.totemUses;
      healthLost = session.healthLost;
      healthRestored = session.healthRestored;
    }
  }
}

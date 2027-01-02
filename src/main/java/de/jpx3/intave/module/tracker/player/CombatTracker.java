/*
 * Copyright 2027 Intave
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
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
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
  private final ConcurrentMap<Integer, AttackHistory> latestAttacks = CacheBuilder.newBuilder()
    .maximumSize(8192).<Integer, AttackHistory>build().asMap();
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
    return session(user).statistics();
  }

  /** Player targets since login, including attempts that did not land. */
  public Map<UUID, OpponentStatistics> opponents(User user) {
    return session(user).opponents();
  }

  public @Nullable OpponentStatistics opponent(User user, UUID playerId) {
    return session(user).opponent(playerId);
  }

  @OnReceive(stage = AFTER)
  public void receiveInteraction(User user, EntityInteraction packet) {
    if (packet.action() != ATTACK) {
      return;
    }
    int id = packet.entityId();
    int attacker = user.entityId();
    if (id == attacker) {
      return;
    }
    Session session = session(user);
    if (session.dead) {
      return;
    }
    AttackHistory history = latestAttacks.get(id);
    if (history == null) {
      history = latestAttacks.computeIfAbsent(id, key -> new AttackHistory());
    }
    Target target = session.targetForAttack(id);
    target.attack(history.record(attacker, clock.getAsLong()));
    session.record(target, AttackEvent.ATTEMPT);
  }

  @OnSend(stage = AFTER)
  public void sentDamage(User user, DamageEventPacket packet) {
    int self = user.entityId();
    Session session = session(user);
    if (packet.entityId() == self) {
      session.hurt();
      return;
    }
    Target target = session.targets.getAndMoveToLast(packet.entityId());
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
    if (status == null || (status == 2 && user.protocolVersion() >= VER_1_19_4)) {
      return;
    }
    int target = packet.entityId();
    boolean self = target == user.entityId();
    switch (status) {
      case 2:
        Session session = session(user);
        if (self) {
          session.hurt();
        } else {
          Target attacked = session.targets.getAndMoveToLast(target);
          if (attacked == null) {
            return;
          }
          AttackHistory history = latestAttacks.get(target);
          if (attacked.legacyHit(history == null ? null : history.latest, clock.getAsLong())) {
            session.record(attacked, AttackEvent.ESTIMATED_HIT);
          }
        }
        break;
      case 3:
        session(user).death(target, clock.getAsLong());
        break;
      case 29:
      case 30:
      case 35:
        if (self) {
          session(user).defensiveStatus(status);
        } else if (status == 35) {
          session(user).targets.remove(target);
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
    session(user).health(Math.max(0, health));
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

  // Serialize competing attacks on the same entity without replacing the cache entry on every hit.
  private static final class AttackHistory {
    volatile Attack latest;

    synchronized Attack record(int attacker, long time) {
      latest = new Attack(attacker, time, latest);
      return latest;
    }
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
    private Opponent opponent;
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

  private static class AttackCounts {
    int attempts;
    int directHits;
    int estimatedHits;
    int estimatedKills;

    void record(AttackEvent event) {
      switch (event) {
        case ATTEMPT:
          attempts++;
          break;
        case DIRECT_HIT:
          directHits++;
          break;
        case ESTIMATED_HIT:
          estimatedHits++;
          break;
        case ESTIMATED_KILL:
          estimatedKills++;
          break;
      }
    }
  }

  private static final class Opponent extends AttackCounts {
    String playerName;
    OpponentStatistics snapshot;

    void record(AttackEvent event, @Nullable String name) {
      record(event);
      if (name != null) {
        playerName = name;
      }
      snapshot = null;
    }

    OpponentStatistics snapshot() {
      if (snapshot == null) {
        snapshot = new OpponentStatistics(this);
      }
      return snapshot;
    }
  }

  // The event loop owns targets. Statistics can be read on other threads and are frozen on demand.
  private static final class Session {
    private static final int MAX_TARGETS = 16;
    final User owner;
    final Map<UUID, Opponent> opponents = new HashMap<>();
    final AttackCounts attacks = new AttackCounts();
    final Int2ObjectLinkedOpenHashMap<Target> targets = new Int2ObjectLinkedOpenHashMap<>(MAX_TARGETS);
    Statistics statistics;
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
    }

    Target targetForAttack(int id) {
      Target target = targets.getAndMoveToLast(id);
      if (target == null) {
        target = new Target(owner.meta().connection().serverEntityById(id));
        if (targets.size() == MAX_TARGETS) {
          targets.removeFirst();
        }
        targets.put(id, target);
      }
      return target;
    }

    synchronized Statistics statistics() {
      if (statistics == null) {
        statistics = new Statistics(this);
      }
      return statistics;
    }

    synchronized Map<UUID, OpponentStatistics> opponents() {
      Map<UUID, OpponentStatistics> result = new HashMap<>();
      opponents.forEach((id, opponent) -> result.put(id, opponent.snapshot()));
      return Collections.unmodifiableMap(result);
    }

    synchronized @Nullable OpponentStatistics opponent(UUID playerId) {
      Opponent opponent = opponents.get(playerId);
      return opponent == null ? null : opponent.snapshot();
    }

    synchronized void record(Target target, AttackEvent event) {
      if (target.playerId != null) {
        if (target.opponent == null) {
          target.opponent = opponents.computeIfAbsent(target.playerId, id -> new Opponent());
        }
        target.opponent.record(event, target.playerName);
      }
      attacks.record(event);
      statistics = null;
    }

    synchronized void hurt() {
      hurtEvents++;
      statistics = null;
    }

    synchronized void defensiveStatus(byte status) {
      if (status == 29) {
        shieldBlocks++;
      } else if (status == 30) {
        shieldBreaks++;
      } else {
        totemUses++;
      }
      statistics = null;
    }

    synchronized void health(float value) {
      if (dead && value > 0) {
        health = Float.NaN;
        dead = false;
      }
      if (!Float.isNaN(health) && value != health) {
        healthLost += Math.max(0, health - value);
        healthRestored += Math.max(0, value - health);
        statistics = null;
      }
      health = value;
      if (value == 0) {
        died();
      }
    }

    synchronized void died() {
      if (!dead) {
        deaths++;
        dead = true;
        targets.clear();
        statistics = null;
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

    private AttackStatistics(AttackCounts counts) {
      attackAttempts = counts.attempts;
      directHits = counts.directHits;
      estimatedHits = counts.estimatedHits;
      estimatedKills = counts.estimatedKills;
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

    private OpponentStatistics(Opponent opponent) {
      super(opponent);
      playerName = opponent.playerName;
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

    private Statistics(Session session) {
      super(session.attacks);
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

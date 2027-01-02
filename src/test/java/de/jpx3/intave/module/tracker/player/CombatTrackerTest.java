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

import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.module.tracker.entity.EntityTracker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.DamageEventPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityMetadataPacket;
import de.jpx3.intave.packet.contract.mutable.MutableRespawnPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUpdateHealthPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityStatusWirePacket;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.ATTACK_ENTITY;
import static de.jpx3.intave.packet.contract.PacketType.Client.USE_ENTITY;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.*;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static org.junit.jupiter.api.Assertions.*;

final class CombatTrackerTest {
  private NativeFeedbackTestSupport support;
  private final List<Player> players = new ArrayList<>();
  private long millis;
  private final CombatTracker tracker = new CombatTracker(() -> MILLISECONDS.toNanos(millis));

  @BeforeEach
  void link() throws Exception {
    support = new NativeFeedbackTestSupport();
    support.linker.linkSubscriptionsIn(tracker);
  }

  @AfterEach
  void close() throws Exception {
    players.forEach(UserRepository::unregisterUser);
    support.close();
  }

  @Test
  void countsOneHitAndDeathAcrossEveryRegisteredProtocol() {
    for (int protocol : registry(CLIENTBOUND).supportedProtocolVersions()) {
      User user = client(protocol);
      int target = 2000 + protocol;
      receive(user, attack(user, target));
      if (protocol >= 762) {
        Packet damage = damage(user, target, user.entityId(), user.entityId());
        send(user, damage);
        send(user, damage);
        status(user, target, 2);
      } else {
        status(user, target, 2);
        status(user, target, 2);
      }
      status(user, target, 3);
      status(user, target, 3);
      status(user, user.entityId(), 3);
      health(user, 0);
      var stats = tracker.statistics(user);
      assertEquals(1, stats.attackAttempts, "protocol " + protocol);
      assertEquals(1, stats.successfulHits(), "protocol " + protocol);
      assertEquals(protocol >= 762 ? 1 : 0, stats.directHits);
      assertEquals(protocol < 762 ? 1 : 0, stats.estimatedHits);
      assertEquals(1, stats.estimatedKills);
      assertEquals(1, stats.deaths);
      assertEquals(1.0, stats.hitRate());
    }
  }

  @Test
  void damageCodecPreservesMissingEntitiesAndOptionalPosition() {
    assertUnsupported(CLIENTBOUND, DAMAGE_EVENT, 761);
    for (int protocol : new int[]{762, 766, 775, 778}) {
      DamageEventPacket packet = roundTrip(CLIENTBOUND, DAMAGE_EVENT, protocol, out -> {
        VARINT.encode(out, 321);
        VARINT.encode(out, 7);
        VARINT.encode(out, 0);
        VARINT.encode(out, 156);
        out.writeBoolean(true).writeDouble(2.5).writeDouble(-10.25).writeDouble(89.75);
      });
      assertEquals(321, packet.entityId());
      assertEquals(7, packet.sourceTypeId());
      assertEquals(-1, packet.sourceCauseId());
      assertEquals(155, packet.sourceDirectId());
      assertEquals(-10.25, packet.sourcePosition().getY());
    }
  }

  @Test
  void legacyContestedHitsAreDiscardedEvenWithRepeatedAttempts() {
    User first = client(47);
    User second = client(47);
    receive(first, attack(first, 42));
    millis = 50;
    receive(second, attack(second, 42));
    receive(second, attack(second, 42));
    status(first, 42, 2);
    status(second, 42, 2);
    assertEquals(1, tracker.statistics(first).attackAttempts);
    assertEquals(2, tracker.statistics(second).attackAttempts);
    assertEquals(0, tracker.statistics(first).successfulHits());
    assertEquals(0, tracker.statistics(second).successfulHits());
    millis = 300;
    receive(first, attack(first, 42));
    assertEquals(2, tracker.statistics(first).attackAttempts);
    status(first, 42, 2);
    millis += 300;
    status(first, 42, 3);
    assertEquals(1, tracker.statistics(first).estimatedHits);
    assertEquals(0, tracker.statistics(first).estimatedKills);
    assertEquals(0.5, tracker.statistics(first).hitRate());
  }

  @Test
  void modernAttackAlsoContestsLegacyHitsUntilTheWindowExpires() {
    User legacy = client(47);
    User modern = client(769);
    receive(legacy, attack(legacy, 42));
    receive(modern, attack(modern, 42));
    status(legacy, 42, 2);
    millis = 199;
    receive(legacy, attack(legacy, 42));
    status(legacy, 42, 2);
    var contested = tracker.statistics(legacy);
    assertEquals(2, contested.attackAttempts);
    assertEquals(0, contested.estimatedHits);
    millis = 200;
    receive(legacy, attack(legacy, 42));
    status(legacy, 42, 2);
    assertEquals(1, tracker.statistics(legacy).estimatedHits);
    assertEquals(0, contested.estimatedHits);
    assertEquals(2, contested.attackAttempts);
  }

  @Test
  void evictsTheLeastRecentlyUsedPendingTarget() {
    User user = client(769);
    int self = user.entityId();
    for (int id = 100; id < 116; id++) {
      receive(user, attack(user, id));
    }
    receive(user, attack(user, 100));
    receive(user, attack(user, 116));
    send(user, damage(user, 101, self, self));
    assertEquals(0, tracker.statistics(user).directHits);
    send(user, damage(user, 100, self, self));
    send(user, damage(user, 116, self, self));
    assertEquals(2, tracker.statistics(user).directHits);
  }

  @Test
  void modernPacketsRequireBothSourceIdsAndAnAttackOnThatTarget() {
    User user = client(769);
    int self = user.entityId();
    send(user, damage(user, 42, self, self));
    receive(user, attack(user, 42));
    send(user, damage(user, 43, self, self));
    send(user, damage(user, 42, -1, -1));
    send(user, damage(user, 42, 88, 88));
    send(user, damage(user, 42, self, 88));
    send(user, damage(user, 42, 88, self));
    status(user, 42, 2);
    assertEquals(0, tracker.statistics(user).successfulHits());
    send(user, damage(user, 42, self, self));
    send(user, damage(user, 42, 88, 88));
    status(user, 42, 3);
    send(user, damage(user, self, 88, 88));
    status(user, self, 2);
    assertEquals(1, tracker.statistics(user).directHits);
    assertEquals(1, tracker.statistics(user).hurtEvents);
    assertEquals(0, tracker.statistics(user).estimatedKills);
  }

  @Test
  void ignoresCancelledExpiredAndUnrelatedPackets() {
    User user = client(47);
    receive(user, roundTrip(SERVERBOUND, USE_ENTITY, 47, out -> out.writeByte(42).writeByte(0)));
    PacketEventBus.dispatch(new PacketReceiveEvent(user, attack(user, 42), true));
    status(user, 42, 2);
    assertEquals(0, tracker.statistics(user).attackAttempts);
    assertEquals(0, tracker.statistics(user).hitRate());
    receive(user, attack(user, 42));
    PacketEventBus.dispatch(new PacketSendEvent(user, new EntityStatusWirePacket(42, (byte) 2), true));
    status(user, 43, 2);
    millis = 201;
    status(user, 42, 2);
    assertEquals(1, tracker.statistics(user).attackAttempts);
    assertEquals(0, tracker.statistics(user).successfulHits());
  }

  @Test
  void destroyClearsOnlyListedTargetsWithoutMutatingThePacket() {
    User user = client(47);
    receive(user, attack(user, 42));
    receive(user, attack(user, 43));
    receive(user, attack(user, 44));
    Packet destroy = roundTrip(CLIENTBOUND, ENTITY_DESTROY, 47, out -> {
      VARINT.encode(out, 2);
      VARINT.encode(out, 42);
      VARINT.encode(out, 43);
    });
    PacketSendEvent event = new PacketSendEvent(user, destroy);
    PacketEventBus.dispatch(event);
    assertFalse(event.dirty());
    status(user, 42, 2);
    status(user, 43, 2);
    assertEquals(3, tracker.statistics(user).attackAttempts);
    assertEquals(0, tracker.statistics(user).successfulHits());
    status(user, 44, 2);
    assertEquals(1, tracker.statistics(user).successfulHits());
  }

  @Test
  void tracksHealthAndDefensiveEventsAndResetsPendingAttacksAcrossLives() {
    User user = client(769);
    int self = user.entityId();
    status(user, 42, 35);
    status(user, self, 29);
    status(user, self, 30);
    status(user, self, 35);
    health(user, 20);
    health(user, 10);
    health(user, 12);
    receive(user, attack(user, 42));
    health(user, 0);
    health(user, 0);
    status(user, self, 3);
    var firstLife = tracker.statistics(user);
    assertEquals(1, firstLife.deaths);
    assertEquals(22, firstLife.healthLost);
    assertEquals(2, firstLife.healthRestored);
    assertEquals(1, firstLife.shieldBlocks);
    assertEquals(1, firstLife.shieldBreaks);
    assertEquals(1, firstLife.totemUses);
    MutableRespawnPacket respawn = WirePackets.createPlayPacket(RESPAWN, 769);
    respawn.setKeepMask((byte) 0);
    send(user, respawn);
    health(user, 20);
    send(user, damage(user, 42, self, self));
    health(user, 0);
    assertEquals(0, tracker.statistics(user).successfulHits());
    assertEquals(2, tracker.statistics(user).deaths);
    assertEquals(2, tracker.statistics(user).healthRestored);
    assertEquals(1, firstLife.deaths);
  }

  @Test
  void eachDirectDamagePacketConsumesOneRecentAttack() {
    User user = client(775);
    int self = user.entityId();
    receive(user, attack(user, 42));
    millis = 501;
    Packet damage = damage(user, 42, self, self);
    send(user, damage);
    assertEquals(0, tracker.statistics(user).directHits);
    receive(user, attack(user, 42));
    receive(user, attack(user, 42));
    PacketEventBus.dispatch(new PacketSendEvent(user, damage, true));
    assertEquals(0, tracker.statistics(user).directHits);
    send(user, damage);
    send(user, damage);
    send(user, damage);
    assertEquals(2, tracker.statistics(user).directHits);
    receive(user, attack(user, 42));
    status(user, 42, 3);
    assertEquals(1, tracker.statistics(user).estimatedKills);
  }

  @Test
  void legacyOpponentHistoryFollowsTheProfileAcrossRespawns() {
    support.register(new Nayoro());
    support.linker.linkSubscriptionsIn(new EntityTracker());
    User user = client(47);
    UUID opponent = UUID.randomUUID();
    assertNull(tracker.opponent(user, opponent));
    send(user, roundTrip(CLIENTBOUND, PLAYER_INFO, 47, out -> {
      out.writeByte(0).writeByte(1).writeLong(opponent.getMostSignificantBits()).writeLong(opponent.getLeastSignificantBits());
      VARINT_STRING.encode(out, "Alex");
      out.writeZero(4);
    }));
    spawnLegacyPlayer(user, 42, opponent);
    receive(user, attack(user, 42));
    var beforeHit = tracker.opponents(user);
    assertEquals("Alex", beforeHit.get(opponent).playerName);
    assertEquals(1, beforeHit.get(opponent).attackAttempts);
    assertEquals(0, beforeHit.get(opponent).successfulHits());
    status(user, 42, 2);
    status(user, 42, 3);
    status(user, user.entityId(), 3);
    send(user, WirePackets.createPlayPacket(RESPAWN, 47));
    spawnLegacyPlayer(user, 56, opponent);
    receive(user, attack(user, 56));
    status(user, 56, 2);
    var history = tracker.opponents(user);
    assertEquals(1, history.size());
    var stats = history.get(opponent);
    assertSame(stats, tracker.opponent(user, opponent));
    assertEquals(2, stats.attackAttempts);
    assertEquals(2, stats.estimatedHits);
    assertEquals(0, stats.directHits);
    assertEquals(1, stats.estimatedKills);
    assertEquals(1.0, stats.hitRate());
    assertEquals(0, beforeHit.get(opponent).successfulHits());
    assertThrows(UnsupportedOperationException.class, history::clear);
  }

  @Test
  void aReplacementSpawnCannotInheritPendingAttacksOrKillCredit() {
    support.register(new Nayoro());
    support.linker.linkSubscriptionsIn(new EntityTracker());
    User user = client(776);
    UUID first = UUID.randomUUID();
    UUID second = UUID.randomUUID();
    int self = user.entityId();
    spawnModernEntity(user, 42, first, 156);
    receive(user, attack(user, 42));
    spawnModernEntity(user, 42, second, 156);
    send(user, damage(user, 42, self, self));
    assertEquals(0, tracker.statistics(user).successfulHits());
    receive(user, attack(user, 42));
    send(user, damage(user, 42, self, self));
    spawnModernEntity(user, 42, first, 156);
    status(user, 42, 3);
    UUID mob = UUID.randomUUID();
    spawnModernEntity(user, 55, mob, 53);
    receive(user, attack(user, 55));
    send(user, damage(user, 55, self, self));
    receive(user, attack(user, 66));
    var history = tracker.opponents(user);
    assertEquals(2, history.size());
    assertNull(tracker.opponent(user, mob));
    assertEquals(1, history.get(first).attackAttempts);
    assertEquals(0, history.get(first).directHits);
    assertEquals(1, history.get(second).directHits);
    assertNull(history.get(second).playerName);
    assertEquals(0, history.get(second).estimatedKills);
    assertEquals(4, tracker.statistics(user).attackAttempts);
    assertEquals(2, tracker.statistics(user).directHits);
  }

  @Test
  void rejoiningWithTheSameIdentityStartsANewSession() {
    support.register(new Nayoro());
    support.linker.linkSubscriptionsIn(new EntityTracker());
    User first = client(47);
    spawnLegacyPlayer(first, 42, UUID.randomUUID());
    receive(first, attack(first, 42));
    status(first, 42, 2);
    assertEquals(1, tracker.statistics(first).successfulHits());
    assertEquals(1, tracker.opponents(first).size());
    User second = client(47, first.id());
    assertEquals(0, tracker.statistics(second).attackAttempts);
    assertTrue(tracker.opponents(second).isEmpty());
    status(first, first.entityId(), 3);
    assertEquals(0, tracker.statistics(second).deaths);
  }

  @Test
  void worldChangesDiscardAttacksEvenWhenKeepingPlayerData() {
    User user = client(769);
    int self = user.entityId();
    health(user, 20);
    receive(user, attack(user, 42));
    MutableRespawnPacket respawn = WirePackets.createPlayPacket(RESPAWN, 769);
    respawn.setKeepMask((byte) 2);
    send(user, respawn);
    send(user, damage(user, 42, self, self));
    health(user, 10);
    var stats = tracker.statistics(user);
    assertEquals(1, stats.attackAttempts);
    assertEquals(0, stats.directHits);
    assertEquals(10, stats.healthLost);
  }

  @Test
  void targetHealthAndDeathStatusDoNotDoubleCountKills() {
    User user = client(47);
    receive(user, attack(user, 42));
    status(user, 42, 2);
    MutableEntityMetadataPacket metadata = WirePackets.createPlayPacket(ENTITY_METADATA, 47);
    metadata.setEntityId(42);
    metadata.setHealth(0);
    send(user, metadata);
    status(user, 42, 3);
    assertEquals(1, tracker.statistics(user).estimatedKills);
    assertEquals(0, tracker.statistics(user).deaths);
  }

  private User client(int protocol) {
    return client(protocol, UUID.randomUUID());
  }

  private User client(int protocol, UUID id) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    int entityId = 300 + players.size();
    Player fake = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      case "getEntityId" -> entityId;
      default -> null;
    });
    // FakePlayerFactory assigns the same UUID to every player before consulting callbacks.
    Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> method.getName().equals("getUniqueId") ? id : method.invoke(fake, args));
    User user = UserFactory.createTestUserFor(player, protocol);
    UserRepository.manuallyRegisterUser(player, user);
    players.add(player);
    return user;
  }

  private Packet attack(User user, int target) {
    int protocol = user.protocolVersion();
    return roundTrip(SERVERBOUND, protocol >= 775 ? ATTACK_ENTITY : USE_ENTITY, protocol, out -> {
      if (protocol == 5) {
        out.writeInt(target).writeByte(1);
      } else {
        VARINT.encode(out, target);
        if (protocol < 775) {
          VARINT.encode(out, 1);
          if (protocol >= 735) {
            out.writeBoolean(false);
          }
        }
      }
    });
  }

  private void spawnLegacyPlayer(User user, int id, UUID uuid) {
    send(user, roundTrip(CLIENTBOUND, NAMED_ENTITY_SPAWN, 47, out -> {
      VARINT.encode(out, id);
      out.writeLong(uuid.getMostSignificantBits()).writeLong(uuid.getLeastSignificantBits());
      out.writeZero(12 + 2 + 2).writeByte(127);
    }));
  }

  private void spawnModernEntity(User user, int id, UUID uuid, int type) {
    send(user, roundTrip(CLIENTBOUND, SPAWN_ENTITY, 776, out -> {
      VARINT.encode(out, id);
      out.writeLong(uuid.getMostSignificantBits()).writeLong(uuid.getLeastSignificantBits());
      VARINT.encode(out, type);
      out.writeZero(24 + 5);
    }));
  }

  private DamageEventPacket damage(User user, int target, int cause, int direct) {
    return roundTrip(CLIENTBOUND, DAMAGE_EVENT, user.protocolVersion(), out -> {
      VARINT.encode(out, target);
      VARINT.encode(out, 7);
      VARINT.encode(out, cause + 1);
      VARINT.encode(out, direct + 1);
      out.writeBoolean(false);
    });
  }

  private void health(User user, float health) {
    MutableUpdateHealthPacket packet = WirePackets.createPlayPacket(UPDATE_HEALTH, user.protocolVersion());
    packet.setHealth(health);
    send(user, packet);
  }

  private void status(User user, int target, int status) {
    send(user, new EntityStatusWirePacket(target, (byte) status));
  }

  private void send(User user, Packet packet) {
    PacketEventBus.dispatch(new PacketSendEvent(user, packet));
  }

  private void receive(User user, Packet packet) {
    PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
  }
}

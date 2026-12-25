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

package de.jpx3.intave.cloud;

import ac.intave.cloud.protocol.Identity;
import ac.intave.cloud.protocol.packets.player.Ban;
import ac.intave.cloud.protocol.packets.player.ClientboundBanRemoval;
import ac.intave.cloud.protocol.packets.player.ClientboundBanSnapshot;
import ac.intave.cloud.protocol.packets.player.ClientboundBanUpdate;
import ac.intave.cloud.protocol.packets.player.ServerboundBanMatch;
import ac.intave.cloud.protocol.packets.player.ServerboundBanSnapshotRequest;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerInfoRequest;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import de.jpx3.intave.cloud.protocol.CloudToken;
import de.jpx3.intave.user.i18n.Language;

import java.net.InetAddress;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.LongSupplier;

/** One authenticated stream at a time. Readers always see a complete generation. */
final class BanCache {
  private final LongSupplier clock;
  private final Function<InetAddress, String> addressKey;
  // A kick can arrive just before the corresponding ban update.
  private final Cache<UUID, Kick> recentKicks = CacheBuilder.newBuilder()
    .maximumSize(4096).expireAfterWrite(1, TimeUnit.MINUTES).build();
  private byte[] token;
  private boolean shareAddresses;
  private Session source;
  private Index active = new Index();
  private Index incoming;
  private long revision = -1;
  private long snapshotRevision;
  private long snapshotDeadline;
  private int nextPart;

  BanCache(LongSupplier clock, Function<InetAddress, String> addressKey) {
    this.clock = clock;
    this.addressKey = addressKey;
  }

  synchronized void configure(byte[] credential, boolean share) {
    if (!Arrays.equals(token, credential)) {
      clear();
      token = credential == null ? null : credential.clone();
    }
    shareAddresses = share;
    if (!share) {
      recentKicks.invalidateAll();
      active.clearAddresses();
      if (incoming != null) {
        incoming.clearAddresses();
      }
    }
  }

  synchronized void clear() {
    source = null;
    token = null;
    incoming = null;
    active = new Index();
    recentKicks.invalidateAll();
  }

  synchronized void start(Session session) {
    CloudToken shard = session.shard();
    if (token == null || shard == null || !Arrays.equals(token, shard.token())) {
      return;
    }
    if (!session.canSyncBans()) {
      // A downgraded server cannot notify us about unbans.
      source = null;
      incoming = null;
      active = new Index();
      recentKicks.invalidateAll();
      return;
    }
    source = session;
    requestSnapshot();
  }

  synchronized void disconnected(Session session) {
    if (session != source) {
      return;
    }
    source = null;
    incoming = null;
    recentKicks.invalidateAll();
  }

  private void requestSnapshot() {
    incoming = null;
    revision = -1;
    snapshotDeadline = clock.getAsLong() + TimeUnit.MINUTES.toMillis(1);
    source.sendPacket(new ServerboundBanSnapshotRequest());
  }

  synchronized Language language(UUID id) {
    return active.languages.getOrDefault(id, Language.ENGLISH);
  }

  synchronized void receive(Session session, ClientboundBanSnapshot packet) {
    if (session != source) {
      return;
    }
    if (packet.part() == 0) {
      if (packet.revision() < revision) {
        return;
      }
      incoming = new Index();
      snapshotRevision = packet.revision();
      nextPart = 0;
    }
    if (incoming == null || packet.part() != nextPart || packet.revision() != snapshotRevision) {
      requestSnapshot();
      return;
    }
    nextPart++;
    long now = clock.getAsLong();
    snapshotDeadline = now + TimeUnit.MINUTES.toMillis(1);
    for (Ban ban : packet.bans()) {
      if (ban.expiresAtMillis() > now) {
        incoming.add(ban, recentKicks);
      }
    }
    if (packet.last()) {
      // The service never sends addresses. Carry local matches over only for surviving roots.
      for (Entry entry : active.byId.values()) {
        Entry replacement = incoming.byId.get(entry.id);
        if (replacement != null) {
          for (String key : entry.addresses) {
            incoming.link(replacement, key);
          }
        }
      }
      active = incoming;
      incoming = null;
      revision = snapshotRevision;
      snapshotDeadline = 0;
    }
  }

  private boolean advance(Session session, long next) {
    if (session != source || next <= revision || (revision < 0 && incoming == null)) {
      return false;
    }
    if (incoming != null || next != revision + 1) {
      requestSnapshot();
      return false;
    }
    revision = next;
    return true;
  }

  synchronized void receive(Session session, ClientboundBanUpdate packet) {
    if (!advance(session, packet.revision())) {
      return;
    }
    Ban ban = packet.ban();
    if (ban.expiresAtMillis() > clock.getAsLong()) {
      active.add(ban, recentKicks);
    } else {
      active.remove(ban.id());
    }
  }

  synchronized void receive(Session session, ClientboundBanRemoval packet) {
    if (advance(session, packet.revision())) {
      active.remove(packet.id());
    }
  }

  synchronized void observeKick(Session session, UUID account, InetAddress address, long expires) {
    if (session != source || !shareAddresses) {
      return;
    }
    String key = addressKey.apply(address);
    if (key == null) {
      return;
    }
    Kick kick = new Kick(key, expires);
    if (!active.observeKick(account, kick)) {
      recentKicks.put(account, kick);
    }
    if (incoming != null) {
      incoming.observeKick(account, kick);
    }
  }

  synchronized long checkLogin(UUID account, String name, InetAddress address) {
    if (active.byId.isEmpty()) {
      return 0;
    }
    String key = shareAddresses ? addressKey.apply(address) : null;
    long expiry = Math.max(latest(active.byAccount.get(account)), latest(active.byAddress.get(key)));
    if (expiry <= clock.getAsLong()) {
      return 0;
    }
    // This attempt won't generate PLAYER_LOGIN. Let Monolith verify inheritance without a live session.
    if (source != null && source.canSend(ServerboundBanMatch.class)) {
      String player = ServerboundPlayerInfoRequest.validName(name) ? name : account.toString();
      source.sendPacket(new ServerboundBanMatch(new Identity(account, player, key == null ? null : address)));
      Set<Entry> matches = active.byAccount.get(account);
      if (key != null && matches != null) {
        for (Entry entry : matches) {
          active.link(entry, key);
        }
      }
    }
    return expiry;
  }

  private static long latest(Set<Entry> matches) {
    long expiry = 0;
    if (matches != null) {
      for (Entry entry : matches) {
        expiry = Math.max(expiry, entry.expiry);
      }
    }
    return expiry;
  }

  synchronized void heartbeat() {
    long now = clock.getAsLong();
    if (source != null && snapshotDeadline != 0 && now >= snapshotDeadline) {
      requestSnapshot();
    }
    active.byId.values().removeIf(entry -> {
      if (entry.expiry > now) {
        return false;
      }
      active.unlink(entry);
      return true;
    });
  }

  private static final class Kick {
    private final String address;
    private final long expires;

    Kick(String address, long expires) {
      this.address = address;
      this.expires = expires;
    }

    boolean matches(Entry entry) {
      // The vanilla translation argument only carries whole seconds.
      return expires / 1000 == entry.expiry / 1000;
    }
  }

  private static final class Entry {
    private final UUID id;
    private final long expiry;
    private final Set<UUID> accounts = new HashSet<>();
    private final Set<String> addresses = new HashSet<>();

    Entry(Ban ban) {
      id = ban.id();
      expiry = ban.expiresAtMillis();
    }
  }

  private static final class Index {
    private final Map<UUID, Entry> byId = new HashMap<>();
    private final Map<UUID, Set<Entry>> byAccount = new HashMap<>();
    private final Map<UUID, Language> languages = new HashMap<>();
    private final Map<String, Set<Entry>> byAddress = new HashMap<>();

    void add(Ban ban, Cache<UUID, Kick> observed) {
      Entry entry = byId.computeIfAbsent(ban.id(), id -> new Entry(ban));
      for (Identity player : ban.players()) {
        String locale = ban.language(player.id());
        if (locale != null) {
          languages.put(player.id(), Language.forLocale(locale));
        }
        if (entry.accounts.add(player.id())) {
          byAccount.computeIfAbsent(player.id(), id -> new HashSet<>()).add(entry);
        }
        Kick kick = observed.getIfPresent(player.id());
        if (kick != null && kick.matches(entry)) {
          link(entry, kick.address);
          observed.invalidate(player.id());
        }
      }
    }

    boolean observeKick(UUID account, Kick kick) {
      Set<Entry> matches = byAccount.get(account);
      if (matches == null) {
        return false;
      }
      boolean found = false;
      for (Entry entry : matches) {
        if (!kick.matches(entry)) {
          continue;
        }
        link(entry, kick.address);
        found = true;
      }
      return found;
    }

    void link(Entry entry, String key) {
      if (key != null && entry.addresses.add(key)) {
        byAddress.computeIfAbsent(key, ignored -> new HashSet<>()).add(entry);
      }
    }

    void clearAddresses() {
      byAddress.clear();
      for (Entry entry : byId.values()) {
        entry.addresses.clear();
      }
    }

    void remove(UUID id) {
      Entry entry = byId.remove(id);
      if (entry != null) {
        unlink(entry);
      }
    }

    void unlink(Entry entry) {
      for (UUID id : entry.accounts) {
        unlink(byAccount, id, entry);
        if (!byAccount.containsKey(id)) {
          languages.remove(id);
        }
      }
      for (String key : entry.addresses) {
        unlink(byAddress, key, entry);
      }
    }

    private static <K> void unlink(Map<K, Set<Entry>> index, K key, Entry entry) {
      Set<Entry> values = index.get(key);
      values.remove(entry);
      if (values.isEmpty()) {
        index.remove(key);
      }
    }
  }
}

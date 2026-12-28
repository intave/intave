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
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerBanUpload;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerInfoRequest;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.user.i18n.DurationTranslator;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.InetAddress;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;

import static ac.intave.cloud.protocol.packets.player.ServerboundPlayerBanUpload.MAX_PLAYERS;

final class LocalBans {
  private final LongSupplier clock;
  private final List<StoredBan> bans = new ArrayList<>();
  private final Mac addresses = addressMac();
  private String scope;
  private boolean collectAddresses;

  LocalBans(LongSupplier clock) {
    this.clock = clock;
  }

  synchronized void configure(byte[] credential, boolean shareAddresses) {
    String next = credential == null ? null : fingerprint(credential);
    if (!Objects.equals(scope, next)) {
      bans.clear();
    }
    scope = next;
    collectAddresses = scope != null && shareAddresses;
    if (!collectAddresses) {
      for (StoredBan ban : bans) {
        ban.uploadAddresses.clear();
      }
    }
  }

  synchronized void clear() {
    bans.clear();
  }

  synchronized long ban(UUID id, String name, InetAddress address, int seconds) {
    if (seconds <= 0) {
      throw new IllegalArgumentException("Expected a positive ban duration");
    }
    removeExpired();
    StoredBan ban = new StoredBan(id, clock.getAsLong() + 1000L * seconds);
    include(ban, id, name, address, addressKey(address));
    bans.add(ban);
    return ban.expires;
  }

  /** Match every independent source without merging overlapping bans or extending a deadline. */
  synchronized long checkJoin(UUID id, String name, InetAddress address) {
    removeExpired();
    if (bans.isEmpty()) {
      return 0;
    }
    String key = addressKey(address);
    long latest = 0;
    for (StoredBan ban : bans) {
      if (!ban.accounts.containsKey(id) && (key == null || !ban.addresses.contains(key))) {
        continue;
      }
      include(ban, id, name, address, key);
      latest = Math.max(latest, ban.expires);
    }
    return latest;
  }

  private void include(StoredBan ban, UUID id, String name, InetAddress address, String key) {
    boolean modified = !name.equals(ban.accounts.put(id, name));
    if (key != null) {
      modified |= ban.addresses.add(key);
      if (collectAddresses) {
        modified |= ban.uploadAddresses.computeIfAbsent(id, ignored -> new LinkedHashSet<>()).add(address);
      }
    }
    if (modified) {
      ban.revision++;
    }
  }

  /** Queue a stable snapshot. Only discard unchanged entries after all batches have committed. */
  void upload(byte[] credential, boolean shareAddresses, BiConsumer<ServerboundPlayerBanUpload, Runnable> send) {
    Map<UUID, Integer> revisions = new HashMap<>();
    List<ServerboundPlayerBanUpload> packets;
    synchronized (this) {
      if (scope == null || credential == null || !scope.equals(fingerprint(credential))) {
        return;
      }
      removeExpired();
      if (bans.isEmpty()) {
        return;
      }
      packets = batches(revisions, shareAddresses);
    }
    AtomicInteger remaining = new AtomicInteger(packets.size());
    for (ServerboundPlayerBanUpload packet : packets) {
      send.accept(packet, () -> {
        if (remaining.decrementAndGet() != 0) {
          return;
        }
        synchronized (this) {
          bans.removeIf(ban -> revisions.getOrDefault(ban.id, -1) == ban.revision);
        }
      });
    }
  }

  private List<ServerboundPlayerBanUpload> batches(Map<UUID, Integer> revisions, boolean shareAddresses) {
    List<ServerboundPlayerBanUpload> packets = new ArrayList<>();
    List<Ban> batch = new ArrayList<>();
    int used = 0;
    for (StoredBan ban : bans) {
      revisions.put(ban.id, ban.revision);
      List<Identity> players = new ArrayList<>();
      addIdentities(players, ban, ban.original, shareAddresses);
      for (UUID id : ban.accounts.keySet()) {
        if (!id.equals(ban.original)) {
          addIdentities(players, ban, id, shareAddresses);
        }
      }
      for (Ban part : Ban.split(ban.id, ban.expires, players)) {
        if (used + part.players().size() > MAX_PLAYERS) {
          packets.add(new ServerboundPlayerBanUpload(batch));
          batch.clear();
          used = 0;
        }
        batch.add(part);
        used += part.players().size();
      }
    }
    packets.add(new ServerboundPlayerBanUpload(batch));
    return packets;
  }

  private void addIdentities(List<Identity> players, StoredBan ban, UUID id, boolean shareAddresses) {
    String name = ban.accounts.get(id);
    if (!ServerboundPlayerInfoRequest.validName(name)) {
      name = id.toString();
    }
    Set<InetAddress> known = ban.uploadAddresses.get(id);
    if (!shareAddresses || known == null || known.isEmpty()) {
      players.add(new Identity(id, name));
      return;
    }
    for (InetAddress address : known) {
      players.add(new Identity(id, name, address));
    }
  }

  synchronized String unban(String target) {
    removeExpired();
    UUID matched = null;
    for (StoredBan ban : bans) {
      for (Map.Entry<UUID, String> account : ban.accounts.entrySet()) {
        UUID id = account.getKey();
        if (!id.toString().equalsIgnoreCase(target) && !target.equalsIgnoreCase(account.getValue())) {
          continue;
        }
        if (matched != null && !matched.equals(id)) {
          return "Multiple accounts match. Use a UUID from " + IntavePlugin.command().path() + " bans.";
        }
        matched = id;
      }
    }
    if (matched == null) {
      return "No active local ban for " + target + ".";
    }
    UUID id = matched;
    if (!bans.removeIf(ban -> ban.original.equals(id))) {
      StoredBan source = null;
      for (StoredBan ban : bans) {
        if (!ban.accounts.containsKey(id)) {
          continue;
        }
        if (source != null) {
          return "Multiple bans cover " + target + ". Unban the original account from " + IntavePlugin.command().path() + " bans.";
        }
        source = ban;
      }
      bans.remove(source);
    }
    return "Removed the local ban for " + target + " and its inherited entries.";
  }

  synchronized List<String> list() {
    long now = removeExpired();
    List<String> lines = new ArrayList<>();
    for (StoredBan ban : bans) {
      String remaining = DurationTranslator.remaining(ban.expires - now, Language.ENGLISH);
      for (Map.Entry<UUID, String> account : ban.accounts.entrySet()) {
        String source = ban.original.equals(account.getKey()) ? "" : " (inherited from " + ban.accounts.get(ban.original) + ")";
        lines.add(account.getValue() + " [" + account.getKey() + "] local ban expires in " + remaining + source);
      }
    }
    if (lines.isEmpty()) {
      lines.add("No active local bans.");
    }
    return lines;
  }

  synchronized long removeExpired() {
    long now = clock.getAsLong();
    bans.removeIf(ban -> ban.expires <= now);
    return now;
  }

  synchronized String addressKey(InetAddress address) {
    if (address == null || address.isAnyLocalAddress() || address.isMulticastAddress()) {
      return null;
    }
    return Base64.getEncoder().encodeToString(addresses.doFinal(address.getAddress()));
  }

  // Match IPs even in private mode without retaining the original addresses for upload.
  private static Mac addressMac() {
    byte[] key = new byte[32];
    new SecureRandom().nextBytes(key);
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(key, "HmacSHA256"));
      return mac;
    } catch (GeneralSecurityException failure) {
      throw new IllegalStateException(failure);
    }
  }

  private static String fingerprint(byte[] credential) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(credential);
      return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    } catch (GeneralSecurityException failure) {
      throw new IllegalStateException(failure);
    }
  }

  private static final class StoredBan {
    private final UUID id = UUID.randomUUID();
    private final UUID original;
    private final long expires;
    private final Map<UUID, String> accounts = new LinkedHashMap<>();
    private final Set<String> addresses = new HashSet<>();
    private final Map<UUID, Set<InetAddress>> uploadAddresses = new LinkedHashMap<>();
    private int revision;

    private StoredBan(UUID original, long expires) {
      this.original = original;
      this.expires = expires;
    }
  }
}

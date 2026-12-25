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

import ac.intave.cloud.protocol.packets.player.ServerboundPlayerBanUpload;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class LocalBansTest {
  private long now = 1_900_000_000_000L;
  private final UUID alice = UUID.randomUUID();
  private final UUID bob = UUID.randomUUID();
  private final UUID carol = UUID.randomUUID();

  private LocalBans open(byte[] token) {
    LocalBans bans = new LocalBans(() -> now);
    bans.configure(token, true);
    return bans;
  }

  @Test
  void listsTheTimeLeftAtEachRequest() {
    var bans = open(null);
    bans.ban(alice, "Alice", null, 660);
    now += 35_000;
    assertEquals(List.of("Alice [" + alice + "] local ban expires in 10 minutes and 25 seconds"), bans.list());
    now += 25_000;
    assertEquals(List.of("Alice [" + alice + "] local ban expires in 10 minutes"), bans.list());
  }

  @Test
  void followsBothAddressesAndAccountsWithoutRefreshingTheDeadline() throws Exception {
    var first = InetAddress.getByName("192.0.2.7");
    var second = InetAddress.getByName("2001:db8::1");
    var bans = open(null);
    long expiry = bans.ban(alice, "Alice", first, 30);
    assertEquals(now + 30_000, expiry);
    now += 10_000;
    assertEquals(expiry, bans.checkJoin(bob, "Bob", first));
    assertEquals(expiry, bans.checkJoin(bob, "Bob", second));
    assertEquals(expiry, bans.checkJoin(carol, "Carol", second));
    assertEquals(expiry, bans.checkJoin(carol, "Carol", second));
    var lines = bans.list();
    assertEquals(3, lines.size());
    assertTrue(lines.get(2).contains("inherited from Alice"));
    assertTrue(lines.stream().noneMatch(line -> line.contains("192.0.2") || line.contains("2001:db8")));
    now = expiry;
    assertEquals(0, bans.checkJoin(alice, "Alice", first));
    assertEquals(0, bans.checkJoin(bob, "Bob", second));
    assertEquals(List.of("No active local bans."), bans.list());
  }

  @Test
  void removesOneOriginalAndItsDescendantsWhilePreservingIndependentBans() throws Exception {
    var shared = InetAddress.getByName("192.0.2.7");
    var other = InetAddress.getByName("192.0.2.8");
    var bans = open(null);
    long first = bans.ban(alice, "Alice", shared, 43200);
    assertEquals(now + 43_200_000, first);
    bans.checkJoin(bob, "Bob", shared);
    bans.ban(bob, "Bob", other, 30);
    assertEquals(first, bans.checkJoin(bob, "Bob", other));
    assertEquals(first, bans.checkJoin(carol, "Carol", other));
    assertTrue(bans.unban("carol").startsWith("Multiple bans"));
    assertTrue(bans.unban("BOB").startsWith("Removed"));
    assertEquals(first, bans.checkJoin(bob, "Bob", other));
    assertEquals(first, bans.checkJoin(carol, "Carol", other));
    assertTrue(bans.unban(carol.toString()).startsWith("Removed"));
    assertEquals(0, bans.checkJoin(alice, "Alice", shared));
    assertEquals(0, bans.checkJoin(bob, "Bob", other));
  }

  @Test
  void missingAddressesDoNotLinkPlayersAndNameChangesKeepTheSameId() throws Exception {
    var bans = open(null);
    long end = bans.ban(alice, "Alice", null, 60);
    assertEquals(0, bans.checkJoin(bob, "Bob", null));
    assertEquals(end, bans.checkJoin(alice, "Renamed", null));
    bans.ban(bob, "Renamed", null, 120);
    assertTrue(bans.unban("Renamed").startsWith("Multiple accounts"));
    assertTrue(bans.unban(alice.toString()).startsWith("Removed"));
    assertEquals(now + 120_000, bans.checkJoin(bob, "Renamed", null));
  }

  @Test
  void aNewPluginInstanceStartsEmptyEvenWithTheSameCredential() throws Exception {
    byte[] token = {1, 2, 3};
    var ip = InetAddress.getByName("192.0.2.7");
    var current = open(token);
    current.ban(alice, "Alice", ip, 60);
    assertTrue(current.checkJoin(bob, "Bob", ip) > now);
    current.upload(token, true, (batch, ack) -> { /* Disconnect before confirmation. */ });

    var restarted = open(token);
    assertEquals(0, restarted.checkJoin(alice, "Alice", null));
    assertEquals(0, restarted.checkJoin(carol, "Carol", ip));
    restarted.upload(token, true, (batch, ack) -> fail("An upload survived a restart"));
    assertEquals(2, current.list().size());
    current.clear();
    assertEquals(List.of("No active local bans."), current.list());
    current.upload(token, true, (batch, ack) -> fail("An upload survived shutdown"));
  }

  @Test
  void reconfiguringWithTheSameCredentialKeepsBansAndSwitchingCredentialsDropsThem() {
    byte[] first = {1, 2};
    byte[] second = {3, 4};
    var bans = open(null);
    bans.ban(alice, "Alice", null, 45);
    bans.configure(null, false);
    assertTrue(bans.checkJoin(alice, "Alice", null) > now);
    bans.configure(first, true);
    assertEquals(0, bans.checkJoin(alice, "Alice", null));
    bans.upload(first, true, (batch, ack) -> fail("Tokenless ban escaped"));

    long end = bans.ban(alice, "Alice", null, 45);
    bans.configure(first.clone(), true);
    assertEquals(end, bans.checkJoin(alice, "Alice", null));
    bans.configure(second, true);
    assertEquals(0, bans.checkJoin(alice, "Alice", null));
    bans.upload(second, true, (batch, ack) -> fail("Wrong credential"));
  }

  @Test
  void onlyActiveBansWithTheSameCredentialAreUploadedWithTheOriginalAddressesAndExpiry() throws Exception {
    byte[] token = "test-credential".getBytes(StandardCharsets.UTF_8);
    var ip = InetAddress.getByName("192.0.2.7");
    var other = InetAddress.getByName("2001:db8::1");
    var standalone = open(null);
    standalone.ban(alice, "Alice", ip, 60);
    standalone.upload(token, true, (batch, ack) -> fail("Tokenless ban escaped"));

    var bans = open(token);
    long deadline = bans.ban(alice, "Alice", ip, 300);
    bans.checkJoin(bob, "Bob", ip);
    bans.checkJoin(bob, "Bob", other);
    bans.ban(carol, "Carol", null, 2);
    bans.ban(UUID.randomUUID(), "Removed", null, 600);
    bans.unban("Removed");
    now += 10_000;
    bans.upload(null, true, (batch, ack) -> fail());
    bans.upload(new byte[]{1, 2}, true, (batch, ack) -> fail());
    var packets = new ArrayList<ServerboundPlayerBanUpload>();
    bans.upload(token, true, (batch, ack) -> packets.add(batch));
    assertEquals(1, packets.size());
    assertEquals(1, packets.get(0).bans().size());
    var ban = packets.get(0).bans().get(0);
    assertEquals(deadline, ban.expiresAtMillis());
    assertEquals(List.of(alice, bob, bob), ban.players().stream().map(p -> p.id()).toList());
    assertEquals(List.of(ip, ip, other), ban.players().stream().map(p -> p.address()).toList());
    // A reconnect in the same process retries an unconfirmed upload with the same ID.
    bans.upload(token, false, (batch, ack) -> {
      assertEquals(ban.id(), batch.bans().get(0).id());
      assertEquals(2, batch.bans().get(0).players().size());
      assertTrue(batch.bans().get(0).players().stream().allMatch(p -> p.address() == null));
      ack.run();
    });
    assertEquals(List.of("No active local bans."), bans.list());
  }

  @Test
  void privateOutageDoesNotRecoverAddressesOnALaterChangeOfPrivacy() throws Exception {
    byte[] token = {4, 5, 6};
    var bans = new LocalBans(() -> now);
    bans.configure(token, false);
    var ip = InetAddress.getByName("192.0.2.17");
    bans.ban(alice, "Alice", ip, 300);
    assertTrue(bans.checkJoin(bob, "Bob", ip) > now);
    bans.configure(token, true);
    var packets = new ArrayList<ServerboundPlayerBanUpload>();
    bans.upload(token, true, (batch, ack) -> packets.add(batch));
    var players = packets.get(0).bans().get(0).players();
    assertEquals(2, players.size());
    assertTrue(players.stream().allMatch(p -> p.address() == null));
  }

  @Test
  void largeFamiliesSpanBoundedBatchesAndSurviveIncompleteAcknowledgements() throws Exception {
    byte[] token = {1, 2, 3};
    var bans = open(token);
    var ip = InetAddress.getByName("192.0.2.7");
    bans.ban(alice, "Alice", ip, 300);
    for (int i = 0; i < ServerboundPlayerBanUpload.MAX_PLAYERS; i++) {
      bans.checkJoin(UUID.randomUUID(), "Player" + i, ip);
    }
    bans.ban(carol, "Carol", null, 60);
    var packets = new ArrayList<ServerboundPlayerBanUpload>();
    var receipts = new ArrayList<Runnable>();
    bans.upload(token, true, (packet, ack) -> {
      packets.add(packet);
      receipts.add(ack);
    });
    assertEquals(2, packets.size());
    assertEquals(2, packets.get(1).bans().size());
    assertEquals(packets.get(0).bans().get(0).id(), packets.get(1).bans().get(0).id());
    assertEquals(alice, packets.get(1).bans().get(0).players().get(0).id());
    receipts.get(1).run();
    assertEquals(ServerboundPlayerBanUpload.MAX_PLAYERS + 2, bans.list().size());
    bans.checkJoin(bob, "Bob", ip);
    receipts.get(0).run();
    assertTrue(bans.list().stream().anyMatch(line -> line.startsWith("Bob ")));
    assertTrue(bans.list().stream().noneMatch(line -> line.startsWith("Carol ")));
    bans.upload(token, true, (batch, ack) -> ack.run());
    assertEquals(List.of("No active local bans."), bans.list());
  }
}

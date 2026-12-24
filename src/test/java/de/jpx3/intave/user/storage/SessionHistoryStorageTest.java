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

package de.jpx3.intave.user.storage;

import com.google.common.io.ByteStreams;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class SessionHistoryStorageTest {
  @Test
  void legacyReadersStayAlignedAndNewReadersRetainSessions() {
    var id = UUID.randomUUID();
    long now = System.currentTimeMillis();
    for (int count = 0; count <= 2; count++) {
      var player = new PlayerStorage(id);
      player.append(PlaytimeStorage.class);
      player.append(LongTermViolationStorage.class);
      player.append(HeuristicsStorage.class);
      player.storageOf(PlaytimeStorage.class).incrementJoins();
      player.storageOf(HeuristicsStorage.class).confidenceNote(19);
      var history = player.storageOf(LongTermViolationStorage.class);
      for (int i = 0; i < count; i++) {
        history.noteViolation("Movement", 13 + i, now - 60_000L * i);
      }
      var saved = ByteStreams.newDataOutput();
      player.writeTo(saved);

      // The version-5 reader has no section lengths. An unknown history version
      // leaves it interpreting the event count as the next two section headers.
      var legacy = ByteStreams.newDataInput(saved.toByteArray());
      assertEquals(5, legacy.readByte());
      assertEquals(24, legacy.skipBytes(24));
      var playtime = new PlaytimeStorage();
      var oldEvents = new StorageViolationEvents();
      var heuristics = new HeuristicsStorage();
      for (int i = 0; i < 3; i++) {
        int section = legacy.readByte();
        assertEquals(1, legacy.readByte(), "Legacy section version for " + section);
        switch (section) {
          case 0 -> playtime.readFrom(legacy);
          case 1 -> oldEvents.readFrom(legacy, 1);
          case 2 -> heuristics.readFrom(legacy);
          default -> fail("Unexpected storage section " + section);
        }
      }
      assertEquals(-1, legacy.readByte());
      assertEquals(-1, legacy.readByte());
      assertEquals(1, playtime.totalJoins());
      assertEquals(count, oldEvents.size());
      assertEquals(19, heuristics.confidence());

      var restored = Storages.emptyPlayerStorageFor(id);
      restored.readFrom(ByteStreams.newDataInput(saved.toByteArray()));
      assertTrue(history.sameContentsAs(restored.storageOf(LongTermViolationStorage.class)));
      assertEquals(19, restored.storageOf(HeuristicsStorage.class).confidence());
    }
  }

  @Test
  void incompleteSessionTableDoesNotReplaceExistingHistory() {
    var id = UUID.randomUUID();
    var player = Storages.emptyPlayerStorageFor(id);
    player.storageOf(LongTermViolationStorage.class).noteViolation("Movement", 13, System.currentTimeMillis());
    var saved = ByteStreams.newDataOutput();
    player.writeTo(saved);
    var bytes = saved.toByteArray();
    var restored = Storages.emptyPlayerStorageFor(id);
    var history = restored.storageOf(LongTermViolationStorage.class);
    history.noteViolation("Movement", 21, System.currentTimeMillis());
    var truncated = java.util.Arrays.copyOf(bytes, bytes.length - 1);
    assertThrows(IllegalStateException.class, () -> restored.readFrom(ByteStreams.newDataInput(truncated)));
    assertEquals(21, history.violations().first().violationLevel());
  }

  @Test
  void stillReadsAlreadySavedInlineSessionHistory() {
    var id = UUID.randomUUID();
    long now = System.currentTimeMillis();
    var saved = ByteStreams.newDataOutput();
    saved.writeByte(5);
    saved.writeLong(id.getMostSignificantBits());
    saved.writeLong(id.getLeastSignificantBits());
    saved.writeLong(now);
    saved.writeByte(1);
    saved.writeByte(2);
    saved.writeInt(1);
    saved.writeUTF("Movement");
    saved.writeUTF("details");
    saved.writeUTF("test");
    saved.writeInt(10);
    saved.writeLong(now);
    saved.writeLong(now - 5000);
    saved.writeByte(-1);
    saved.writeByte(-1);
    var restored = Storages.emptyPlayerStorageFor(id);
    restored.readFrom(ByteStreams.newDataInput(saved.toByteArray()));
    assertEquals(now - 5000, restored.storageOf(LongTermViolationStorage.class).violations().first().sessionStart());
  }

  @Test
  void oldHistoryAndTheFollowingStorageStayReadableAfterAnUpgradeAndReload() {
    var id = UUID.randomUUID();
    var old = ByteStreams.newDataOutput();
    long now = System.currentTimeMillis();
    old.writeByte(5);
    old.writeLong(id.getMostSignificantBits());
    old.writeLong(id.getLeastSignificantBits());
    old.writeLong(now);
    old.writeByte(1);
    old.writeByte(1);
    old.writeInt(1);
    old.writeUTF("Movement");
    old.writeUTF("details");
    old.writeUTF("old");
    old.writeInt(9);
    old.writeLong(now);
    var playtime = new PlaytimeStorage();
    old.writeByte(playtime.id());
    old.writeByte(playtime.version());
    playtime.writeTo(old);
    old.writeByte(-1);
    old.writeByte(-1);
    var player = new PlayerStorage(id);
    player.append(LongTermViolationStorage.class);
    player.append(PlaytimeStorage.class);
    player.readFrom(ByteStreams.newDataInput(old.toByteArray()));
    var history = player.storageOf(LongTermViolationStorage.class);
    assertEquals(0, history.violations().first().sessionStart());
    assertEquals("details", history.violations().first().details());
    assertTrue(playtime.sameContentsAs(player.storageOf(PlaytimeStorage.class)));
    history.noteViolation("movement", 10, now);
    history.noteViolation("movement", 18, now);
    var saved = ByteStreams.newDataOutput();
    player.writeTo(saved);
    player.readFrom(ByteStreams.newDataInput(saved.toByteArray()));
    assertEquals(2, history.violations().size());
    assertEquals(18, history.violations().stream().filter(e -> e.sessionStart() == now).findFirst().get().violationLevel());
  }
}

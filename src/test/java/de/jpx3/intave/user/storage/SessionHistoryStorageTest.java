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

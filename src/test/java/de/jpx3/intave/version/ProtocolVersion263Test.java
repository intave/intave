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

package de.jpx3.intave.version;

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProtocolVersion263Test {
  @BeforeAll
  static void setupRuntime() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
  }

  @Test
  void resolvesReleaseVersion() {
    MinecraftVersion version = MinecraftVersion.fromServerVersion("26.3-5-ace932e (MC: 26.3)");
    assertEquals(MinecraftVersions.VER26_3, version);
    assertTrue(version.isAtLeast(MinecraftVersions.VER26_2));
    assertEquals(777, ServerProtocolVersion.of(version));
  }

  @Test
  void attackSwingsAreObservableAcrossThePunchPacketTransition() {
    MinecraftVersion previous = MinecraftVersion.current();
    try {
      MinecraftVersion.setCurrent(MinecraftVersions.VER26_2);
      ProtocolMetadata protocol = new ProtocolMetadata(null, 776);
      assertTrue(protocol.sendsAttackSwingPackets());
      protocol.setProtocolVersion(777);
      assertTrue(protocol.sendsAttackSwingPackets());
      MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
      assertTrue(protocol.sendsAttackSwingPackets());
      protocol.setProtocolVersion(776);
      assertTrue(protocol.sendsAttackSwingPackets());
    } finally {
      MinecraftVersion.setCurrent(previous);
    }
  }

  @Test
  void placementConfirmationRequiresAnObservableSwingPacket() {
    MinecraftVersion previous = MinecraftVersion.current();
    try {
      MinecraftVersion.setCurrent(MinecraftVersions.VER26_2);
      ProtocolMetadata protocol = new ProtocolMetadata(null, 776);
      assertTrue(protocol.sendsPlacementSwingPackets());
      protocol.setProtocolVersion(777);
      assertFalse(protocol.sendsPlacementSwingPackets());
      MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
      assertFalse(protocol.sendsPlacementSwingPackets());
      protocol.setProtocolVersion(776);
      assertTrue(protocol.sendsPlacementSwingPackets());
    } finally {
      MinecraftVersion.setCurrent(previous);
    }
  }
}

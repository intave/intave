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

package de.jpx3.intave.test;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class FakeFactoryTest {
  @Test
  void generatedPlayerSupportsIdentityAndDelegation() {
    var player = FakePlayerFactory.createPlayer((method, arguments) -> {
      if (method.equals("getHealth")) {
        return 12.0;
      }
      return null;
    });
    assertNotNull(player.getUniqueId());
    assertEquals(12.0, player.getHealth());
  }

  @Test
  void generatedWorldUsesTheProvidedHeightRange() {
    var world = FakeWorldFactory.createWorld(-64, 320);
    assertEquals(-64, world.getMinHeight());
    assertEquals(320, world.getMaxHeight());
  }
}

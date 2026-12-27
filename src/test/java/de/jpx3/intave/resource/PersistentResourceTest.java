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

package de.jpx3.intave.resource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.util.Base64;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

final class PersistentResourceTest {
  // Fixture written by the previous implementation with its original file name.
  @Test
  void keepsConfigurationStateSeparateForEachVersion(@TempDir File directory) throws IOException {
    File file = new File(directory, "ffffffff-f096-9d56-ffff-ffffa97018d6e");
    Resources.resourceFromFile(file).write(Base64.getDecoder().decode("AAAADGaH2EC9HeSku/UX8Sk8Aj54LiztrFnCvXqILaoQ8AmMJ/wJAHNjnl4UXWdn9w=="));
    Resource existing = Resources.versionedState(directory, "configuration-states", "14.2.0");
    Resource next = Resources.versionedState(directory, "configuration-states", "14.2.1");
    assertFalse(next.available());
    next.write("alpha:3\r\n");
    assertEquals("alpha:3", next.readAsString());
    assertArrayEquals("alpha:1\r\nbeta:2\r\n".getBytes(UTF_8), existing.readAll());
  }

  @Test
  void readsExistingRotatingCachesAndSupportsBothWritePaths() throws IOException {
    Resource raw = Resources.memoryResource();
    raw.write(Base64.getDecoder().decode("AAAADItUetTTZjseGoM0Cq1frAgIS49WjSWQobjYs2i2LYzmckU="));
    assertEquals("cached", EncryptionLayer.forCache(raw, 216).readAsString());

    Resource cache = raw.encrypted();
    cache.write("first");
    assertEquals("first", raw.encrypted().readAsString());
    byte[] data = "second\nφ".getBytes(UTF_8);
    try (var stream = cache.writeStream()) {
      stream.write(data);
    }
    assertArrayEquals(data, raw.encrypted().readAll());
  }
}

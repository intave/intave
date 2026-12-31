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
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;

import static de.jpx3.intave.resource.Resources.CacheFormat.ENCRYPTED;
import static de.jpx3.intave.resource.Resources.CacheFormat.PLAIN_TEXT;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

final class FileResourceTest {
  @Test
  void cacheLookupUsesTheSourceTextWithoutResolvingTheHost(@TempDir File directory) throws IOException {
    URLStreamHandler handler = new URLStreamHandler() {
      @Override
      protected int hashCode(URL url) {
        throw new AssertionError("Cache lookup must not hash URLs");
      }

      @Override
      protected URLConnection openConnection(URL url) {
        throw new AssertionError("Cache lookup must not open a connection");
      }
    };
    URL source = new URL(null, "https://example.invalid/list", handler);
    URL same = new URL(null, "https://example.invalid/list", handler);
    URL other = new URL(null, "https://example.invalid/other", handler);
    Resources.cacheFile(directory, source, "domains", 60000, PLAIN_TEXT).write("cached");

    assertEquals("cached", Resources.cacheFile(directory, same, "domains", 60000, PLAIN_TEXT).readAsString());
    assertFalse(Resources.cacheFile(directory, other, "domains", 60000, PLAIN_TEXT).available());
    assertFalse(Resources.cacheFile(directory, null, "domains", 60000, PLAIN_TEXT).available());
    assertFalse(Resources.cacheFile(directory, source, "domains", 120000, PLAIN_TEXT).available());
    assertFalse(Resources.cacheFile(directory, source, "versions", 60000, PLAIN_TEXT).available());
  }

  @Test
  void plainDomainCacheCanBeRebuiltAlongsideAnEncryptedCache(@TempDir File directory) {
    Resource encrypted = Resources.cacheFile(directory, null, "domains", Long.MAX_VALUE, ENCRYPTED);
    encrypted.write("old rankings");
    Resource plain = Resources.cacheFile(directory, null, "domains", Long.MAX_VALUE, PLAIN_TEXT);
    assertFalse(plain.available());
    assertEquals("", plain.readAsString());

    plain.write("new rankings");
    assertEquals("new rankings", Resources.cacheFile(directory, null, "domains", Long.MAX_VALUE, PLAIN_TEXT).readAsString());
    assertEquals("old rankings", encrypted.readAsString());
  }

  @Test
  void missingCacheDoesNotCreateEmptyCopiesAndBothWritePathsUpdateAllCopies(@TempDir File directory) throws IOException {
    File file = new File(directory, "cache");
    File first = new File(directory, "cachea");
    File second = new File(directory, "cacheb");
    Resource cache = Resources.withFileSpread(file, Resources::resourceFromFileWithLock, 2);
    assertArrayEquals(new byte[0], cache.readAll());
    assertFalse(first.exists());
    assertFalse(second.exists());

    cache.write("first");
    assertEquals("first", Resources.resourceFromFile(first).readAsString());
    assertEquals("first", Resources.resourceFromFile(second).readAsString());
    try (var stream = cache.writeStream()) {
      stream.write("second".getBytes(UTF_8));
    }
    assertEquals("second", Resources.resourceFromFile(first).readAsString());
    assertEquals("second", Resources.resourceFromFile(second).readAsString());
    assertEquals("second", Resources.resourceFromFile(file).readAsString());
  }

  @Test
  void openingAnExistingCacheRepairsMissingCopies(@TempDir File directory) {
    File file = new File(directory, "cache");
    Resources.resourceFromFile(file).write("saved");
    Resources.withFileSpread(file, Resources::resourceFromFileWithLock, 2);
    assertEquals("saved", Resources.resourceFromFile(new File(directory, "cachea")).readAsString());
    assertEquals("saved", Resources.resourceFromFile(new File(directory, "cacheb")).readAsString());
  }

  @Test
  void writeStreamTruncatesAnInterruptedLongerWrite(@TempDir File directory) throws IOException {
    Resource leftover = Resources.resourceFromFile(new File(directory, "data.tmp"));
    leftover.write("unfinished");
    Resource resource = Resources.resourceFromFile(new File(directory, "data"));
    byte[] replacement = {1, 2, 3};
    try (var stream = resource.writeStream()) {
      stream.write(replacement);
    }
    assertFalse(leftover.available());
    assertArrayEquals(replacement, resource.readAll());
  }
}

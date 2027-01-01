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

package de.jpx3.intave.resource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

final class FileResourceTest {
  @Test
  void readingLinesReleasesTheFileLockOnce(@TempDir File directory) throws IOException {
    Resource resource = Resources.resourceFromFileWithLock(new File(directory, "entries"));
    resource.write(List.of("first", "second"));
    assertEquals(List.of("first", "second"), resource.readLines());
    resource.write(new byte[]{1, 2});
    assertArrayEquals(new byte[]{1, 2}, resource.readAll());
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

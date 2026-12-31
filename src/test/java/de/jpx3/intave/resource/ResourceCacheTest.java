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

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class ResourceCacheTest {
  @Test
  void emptyResponsesUseOnlyTheConfiguredRetries() {
    EmptySource source = new EmptySource();
    Resource resource = new ResourceCache(Resources.memoryResource(), source, 1000).retryReads(2);
    assertEquals("", resource.readAsString());
    assertEquals(3, source.requests);
  }

  @Test
  void unavailableSourceKeepsTheLastGoodResponse() {
    Resource cache = Resources.memoryResource();
    cache.write("previous");
    EmptySource source = new EmptySource();
    Resource resource = new ResourceCache(cache, source, -1).retryReads(2);
    assertEquals("previous", resource.readAsString());
    assertEquals("previous", cache.readAsString());
    assertEquals(1, source.requests);
  }

  @Test
  void successfulResponseIsReusedUntilExpiry() {
    Resource source = Resources.memoryResource();
    source.write("current");
    Resource resource = new ResourceCache(Resources.memoryResource(), source, 60000).retryReads(2);
    assertEquals("current", resource.readAsString());
    source.write("next");
    assertEquals("current", resource.readAsString());
  }

  private static final class EmptySource extends ClasspathResource {
    private int requests;

    private EmptySource() {
      super("unused");
    }

    @Override
    public InputStream read() {
      requests++;
      return InputStream.nullInputStream();
    }
  }
}

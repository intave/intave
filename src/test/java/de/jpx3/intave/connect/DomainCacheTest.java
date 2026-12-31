package de.jpx3.intave.connect;

import de.jpx3.intave.resource.Resources;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class DomainCacheTest {
  @Test
  void readsSavedRankingsAndDiscardsMalformedText() {
    var file = Resources.memoryResource();
    DomainCache.of(Map.of("base.example", 10L), Map.of("service.example", 20L)).saveTo(file);
    DomainCache restored = DomainCache.loadFrom(file);
    assertTrue(restored.valid());
    assertEquals("service.example", restored.serviceDomain());

    file.write(file.readAsString() + "\nservice;broken.example;invalid");
    DomainCache invalid = DomainCache.loadFrom(file);
    assertFalse(invalid.valid());
    assertEquals("service.intave.de", invalid.serviceDomain());
  }

  @Test
  void emptyDomainCacheFallsBackToStandardDomains() {
    DomainCache cache = DomainCache.of(Collections.emptyMap(), Collections.emptyMap());

    assertFalse(cache.valid());
    assertEquals("intave.de", cache.baseDomain());
    assertEquals(Collections.singletonList("intave.de"), cache.baseDomains());
    assertEquals("service.intave.de", cache.serviceDomain());
    assertEquals(Collections.singletonList("service.intave.de"), cache.serviceDomains());
  }

  @Test
  void populatedDomainCacheRemainsValid() {
    DomainCache cache = DomainCache.of(
      Collections.singletonMap("base.example", 10L),
      Collections.singletonMap("service.example", 20L)
    );

    assertTrue(cache.valid());
    assertEquals(Collections.singletonList("base.example"), cache.baseDomains());
    assertEquals(Collections.singletonList("service.example"), cache.serviceDomains());
  }

  @Test
  void freshInstallKeepsTheDefaultAndAllDiscoveredFallbacksBeforeProbesFinish() {
    DomainCache cache = DomainCache.of(Collections.emptyMap(), Collections.emptyMap());
    assertEquals(Arrays.asList("service.intave.de", "backup.example"),
      cache.serviceDomainsWithFallbacks(Arrays.asList("backup.example", "service.intave.de", "backup.example")));
    assertEquals(Collections.singletonList("backup.example"),
      cache.serviceDomainsWithFallbacks(Collections.singletonList("backup.example")));
    assertEquals(cache.serviceDomains(), cache.serviceDomainsWithFallbacks(Collections.emptyList()));
  }

  @Test
  void refreshPublishesNewRankingsWithoutChangingTheStartupList() {
    DomainCache cache = DomainCache.of(Map.of("base.example", 10L), Map.of("first.example", 20L, "second.example", 40L));
    var startup = cache.serviceDomainsWithFallbacks(Arrays.asList("second.example", "new.example"));
    DomainCache refreshed = cache.refreshed(Collections.emptyMap(), Map.of("first.example", 100L, "new.example", 5L));

    assertTrue(refreshed.valid());
    assertEquals(Arrays.asList("new.example", "second.example", "first.example"), refreshed.serviceDomains());
    assertEquals(Arrays.asList("first.example", "second.example", "new.example"), startup);
    assertEquals("first.example", cache.serviceDomain());
  }
}

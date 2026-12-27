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

package de.jpx3.intave.config;

import de.jpx3.intave.resource.Resource;
import de.jpx3.intave.resource.Resources;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

final class OldConfigurationLoaderTest {
  @Test
  void updatesOneStateWithoutDiscardingOtherKeys(@TempDir File directory) {
    Resource states = Resources.resourceFromFile(new File(directory, "states"));
    OldConfigurationLoader first = new OldConfigurationLoader("Alpha", states, Resources.memoryResource(), Resources::memoryResource);
    OldConfigurationLoader second = new OldConfigurationLoader("beta", states, Resources.memoryResource(), Resources::memoryResource);

    assertEquals(0, first.latestState());
    first.saveState(7);
    assertEquals("alpha:7", states.readAsString());
    assertEquals(-1, second.latestState());
    second.saveState(11);
    first.saveState(8);
    assertEquals(8, first.latestState());
    assertEquals(11, second.latestState());
  }

  @Test
  void loadsAndDeletesAnExistingSettingsCache(@TempDir File directory) {
    File file = new File(directory, "00000000-01e3-659f-ffff-fffffc393ec1x");
    Resource raw = Resources.resourceFromFile(file);
    raw.write(Base64.getDecoder().decode("AAAADDtZcUQqB1n3CalDFlK8ysb3pVryQvGc47GjczEqVk9BoX4bCoo393s="));
    Resource cache = OldConfigurationLoader.configurationCache(directory, "Alpha");
    OldConfigurationLoader loader = new OldConfigurationLoader("Alpha", Resources.memoryResource(), cache, () -> {
      throw new AssertionError("A valid settings cache should skip the download");
    });

    loader.loadConfiguration();
    assertEquals(42, loader.configuration().getInt("variant"));
    loader.deleteCaches();
    assertFalse(raw.available());
  }

  @Test
  void retainsDownloadedSettingsWhenTheNextRefreshFails(@TempDir File directory) throws IOException {
    Resource response = Resources.memoryResource();
    response.write("variant: 8\n");
    URL url = URL.of(URI.create("https://example.invalid/settings/download"), new URLStreamHandler() {
      @Override
      protected URLConnection openConnection(URL url) {
        return new URLConnection(url) {
          @Override
          public void connect() {
          }

          @Override
          public InputStream getInputStream() {
            assertEquals("Alpha", getRequestProperty("ConfigKey"));
            return response.read();
          }
        };
      }
    });
    Resource settings = Resources.resourceFromWeb(url, Map.of("ConfigKey", "Alpha"));
    Resource cache = OldConfigurationLoader.configurationCache(directory, "Alpha");
    OldConfigurationLoader loader = new OldConfigurationLoader("Alpha", Resources.memoryResource(), cache, () -> settings);

    loader.loadConfiguration();
    assertEquals(8, loader.latestState());
    response.delete();
    loader.loadConfigurationUpdatedForcefully();
    assertEquals(8, loader.configuration().getInt("variant"));
  }
}

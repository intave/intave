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

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

final class CrystalOptimizerMigrationTest {
  @TempDir
  File directory;

  @Test
  void upgradesGeneratedConfigsWhenTheSettingIsAbsent() throws IOException {
    for (var selection : new ConfigSelection[]{ConfigSelection.SIMPLE, ConfigSelection.ADVANCED}) {
      boolean simple = selection == ConfigSelection.SIMPLE;
      String name = simple ? "config.yml" : "advanced.yml";
      String original = (simple ? ConfigSchema.SIMPLE : ConfigSchema.ADVANCED).defaults().toYaml()
        .replaceFirst("(?m)^ *# ALLOW skips.*\\n(?: *#.*\\n)* *crystal-optimizers: DETECT_AND_BLOCK\\n", "");
      Resource file = Resources.resourceFromFile(new File(directory, name));
      file.write(original);
      String path = simple ? "crystal-optimizers" : "compatibility.crystal-optimizers";
      assertFalse(load(file).contains(path));
      upgrade(file, selection);
      assertEquals("DETECT_AND_BLOCK", load(file).getString(path));
      String upgraded = new String(file.readAll(), UTF_8);
      if (simple) {
        assertTrue(upgraded.startsWith(original));
      } else {
        assertEquals(original, upgraded.replaceFirst("(?m)^ *# Crystal optimizers .*\\n *crystal-optimizers: DETECT_AND_BLOCK\\n", ""));
      }
    }
  }

  @Test
  void addsTheMissingSimpleSettingOnceWithoutReformattingTheFile() throws IOException {
    String original = "# Server settings 🎮\r\nconfig: THIS\r\nprefix: '&bTest'  # custom\r\n# crystal-optimizers: ALLOW\r\n";
    Resource file = Resources.resourceFromFile(new File(directory, "config.yml"));
    file.write(original);
    upgrade(file, ConfigSelection.SIMPLE);
    String upgraded = new String(file.readAll(), UTF_8);
    assertTrue(upgraded.startsWith(original));
    assertFalse(upgraded.replace("\r\n", "").contains("\n"));
    assertEquals("DETECT_AND_BLOCK", load(file).getString("crystal-optimizers"));
    upgrade(file, ConfigSelection.SIMPLE);
    assertEquals(upgraded, new String(file.readAll(), UTF_8));
  }

  @Test
  void insertsUnderTheExistingSectionWithTheOriginalIndentation() throws IOException {
    String header = "notice: |\n  compatibility:\n  crystal-optimizers: ALLOW\n'compatibility':  # custom\n";
    String rest = "    # Keep this with the next key\n    no-transaction-obfuscation: true\ncommand:\n  name: 'mycmd'";
    Resource file = Resources.memoryResource();
    file.write(header + rest);
    upgrade(file, ConfigSelection.ADVANCED);
    String updated = new String(file.readAll(), UTF_8);
    assertTrue(updated.startsWith(header));
    assertTrue(updated.endsWith("    crystal-optimizers: DETECT_AND_BLOCK\n" + rest));
    assertTrue(load(file).getBoolean("compatibility.no-transaction-obfuscation"));
  }

  @Test
  void addsMissingAndEmptyCompatibilitySectionsToAdvancedAndLegacyFiles() {
    for (ConfigSelection selection : new ConfigSelection[]{ConfigSelection.ADVANCED, ConfigSelection.LEGACY}) {
      for (String section : new String[]{"", "compatibility:", "compatibility: {}", "compatibility: {other: true}"}) {
        Resource file = Resources.memoryResource();
        file.write("command:\n  name: custom\n" + section);
        upgrade(file, selection);
        var saved = load(file);
        assertEquals("DETECT_AND_BLOCK", saved.getString("compatibility.crystal-optimizers"), section);
        assertEquals("custom", saved.getString("command.name"));
      }
    }
  }

  @Test
  void preservesExplicitModesAndHonorsLegacySwitches() throws IOException {
    Resource file = Resources.memoryResource();
    for (var mode : CrystalOptimizerMode.values()) {
      String original = "compatibility:\n  crystal-optimizers: '" + mode + "' # keep\n";
      file.write(original);
      upgrade(file, ConfigSelection.ADVANCED);
      assertEquals(original, new String(file.readAll(), UTF_8));
    }
    file.write("compatibility:\n  disable-marlows-crystal-optimizer: false\n");
    upgrade(file, ConfigSelection.ADVANCED);
    assertEquals("DETECT", load(file).getString("compatibility.crystal-optimizers"));
    file.write("config: THIS\ndisable-crystal-optimizers: false");
    upgrade(file, ConfigSelection.SIMPLE);
    assertEquals("DETECT", load(file).getString("crystal-optimizers"));
  }

  @Test
  void leavesEmptyKeysAndUnrelatedValuesAlone() throws IOException {
    Resource file = Resources.memoryResource();
    for (String original : new String[]{"compatibility: false", "compatibility:\n  crystal-optimizers: # undecided\n"}) {
      file.write(original);
      upgrade(file, ConfigSelection.ADVANCED);
      assertEquals(original, new String(file.readAll(), UTF_8));
    }
  }

  private void upgrade(Resource file, ConfigSelection selection) {
    ConfigurationLoader.upgrade(file, ConfigSection.readText(file), load(file), selection);
  }

  private ConfigSection load(Resource file) {
    return ConfigSection.load(file);
  }
}

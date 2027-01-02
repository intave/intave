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
import java.util.List;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

final class ConfigurationLoaderTest {
  @TempDir
  File directory;

  @Test
  void createsOnlyTheSelectedFilesAndDoesNotNeedBundledTemplates() {
    assertNull(getClass().getResource("/config.yml"));
    assertNull(getClass().getResource("/advanced.yml"));
    var loader = new ConfigurationLoader(directory);
    var settings = loader.fetchConfiguration();
    assertNull(loader.invalidConfigurationFile());
    var simple = file("config.yml");
    var advanced = file("advanced.yml");
    assertTrue(simple.available());
    assertFalse(advanced.available());
    assertEquals(ConfigSchema.SIMPLE.defaults(), ConfigSection.load(simple));
    String generated = ConfigSection.readText(simple);
    assertTrue(generated.startsWith("# Selected config"));
    assertTrue(generated.contains("# ALLOW skips only"));
    assertTrue(generated.contains("use-experimental-detections: false"));
    assertEquals("THIS", ConfigSchema.SIMPLE.read(ConfigSection.load(simple)).config());
    assertEquals("intave", settings.getString("command.name"));

    simple.write(generated.replace("config: THIS", "config: ADVANCED"));
    var selected = loader.fetchConfiguration();
    assertNull(loader.invalidConfigurationFile());
    assertEquals(settings, selected);
    assertEquals(settings, ConfigSection.load(advanced));
    String content = ConfigSection.readText(advanced);
    assertTrue(content.startsWith("# Before you change anything here"));
    assertTrue(content.contains("use-experimental-detections: false"));
    assertTrue(content.contains("# DO NOT BAN"));
    assertFalse(content.contains("$kick$"));
    assertFalse(content.contains("$ban$"));
    assertFalse(content.contains("### Migrate"));
    var checks = ConfigSchema.ADVANCED.read(selected).check();
    assertEquals(50, checks.protocol().sstVl());
    assertEquals(List.of("intave internals staffalert &c%name% &e%checkname%"),
      checks.movement().thresholds().commands().get(300));
    assertEquals("intave ban {player} 30s", checks.hitbox().applicableThresholds().reach().commands().get(150).get(2));
    assertEquals(settings, loader.fetchConfiguration());
    assertEquals(content, ConfigSection.readText(advanced));
  }

  @Test
  void experimentalDetectionsAreOptInInEitherConfiguration() {
    var loader = new ConfigurationLoader(directory);
    var simple = file("config.yml");
    simple.write("config: THIS\n");
    assertEquals(false, loader.fetchConfiguration().get("use-experimental-detections"));

    simple.write("config: THIS\nuse-experimental-detections: true\n");
    assertTrue(loader.fetchConfiguration().getBoolean("use-experimental-detections"));

    simple.write("config: ADVANCED\nuse-experimental-detections: true\n");
    assertTrue(loader.fetchConfiguration().getBoolean("use-experimental-detections"));
    assertTrue(ConfigSchema.ADVANCED.read(ConfigSection.load(file("advanced.yml"))).useExperimentalDetections());

    simple.write("config: ADVANCED\nuse-experimental-detections: false\n");
    assertTrue(loader.fetchConfiguration().getBoolean("use-experimental-detections"));
  }

  @Test
  void clientRestrictionsDefaultOnAndAllowIndependentOptOutThroughAdvancedSettings() {
    var loader = new ConfigurationLoader(directory);
    var simple = file("config.yml");
    String labyMod = "compatibility.disable-labymod-blockbuild";
    String badlion = "compatibility.disable-badlion-blockhit";
    var defaults = loader.fetchConfiguration();
    assertTrue(defaults.getBoolean(labyMod));
    assertTrue(defaults.getBoolean(badlion));
    assertFalse(ConfigSection.readText(simple).contains("disable-labymod-blockbuild"));
    assertFalse(ConfigSection.readText(simple).contains("disable-badlion-blockhit"));

    String flags = "disable-labymod-blockbuild: false\ndisable-badlion-blockhit: false\n";
    simple.write("config: THIS\n" + flags);
    var simpleSettings = loader.fetchConfiguration();
    assertTrue(simpleSettings.getBoolean(labyMod));
    assertTrue(simpleSettings.getBoolean(badlion));

    simple.write("config: ADVANCED\n" + flags);
    var advancedDefaults = loader.fetchConfiguration();
    assertTrue(advancedDefaults.getBoolean(labyMod));
    assertTrue(advancedDefaults.getBoolean(badlion));
    var advanced = file("advanced.yml");
    advanced.write("compatibility:\n  disable-labymod-blockbuild: false\n");
    var badlionOnly = ConfigSchema.ADVANCED.read(loader.fetchConfiguration()).compatibility();
    assertFalse(badlionOnly.disableLabymodBlockbuild());
    assertTrue(badlionOnly.disableBadlionBlockhit());
    advanced.write("compatibility:\n  disable-badlion-blockhit: false\n");
    var labyModOnly = ConfigSchema.ADVANCED.read(loader.fetchConfiguration()).compatibility();
    assertTrue(labyModOnly.disableLabymodBlockbuild());
    assertFalse(labyModOnly.disableBadlionBlockhit());
  }

  @Test
  void generatedSettingsHaveBlankLinesBeforeTheirCommentsAndKeepCommandsTogether() {
    var loader = new ConfigurationLoader(directory);
    loader.fetchConfiguration();
    var simple = file("config.yml");
    String yaml = ConfigSection.readText(simple);
    assertTrue(yaml.contains("movement-mm: BARELY\n\n# ALLOW skips only"));
    assertTrue(yaml.contains("5 seconds.\ncrystal-optimizers: DETECT_AND_BLOCK\n\n# Cloud privacy control"));
    assertTrue(yaml.contains("privacy: BEST_DETECTION\n\n# Save Intave logs to disk.\nfile-log: false"));
    String verbose = "verbose: '" + ConfigSection.load(simple).getString("verbose") + "'";
    assertTrue(yaml.contains("file-log: false\n\n" + verbose + "\n\nverbose-rtl: ''"));

    simple.write(yaml.replace("config: THIS", "config: ADVANCED"));
    loader.fetchConfiguration();
    String advanced = ConfigSection.readText(file("advanced.yml"));
    assertTrue(advanced.contains("crystal-optimizers: DETECT_AND_BLOCK\n\n  # Ask LabyMod 3"));
    assertTrue(advanced.contains("disable-labymod-blockbuild: true\n\n  # Ask Badlion Client"));
    assertTrue(advanced.contains("disable-badlion-blockhit: true\n\n  # Enabling"));
    assertTrue(advanced.contains("layout:\n  " + verbose + "\n\n  verbose-rtl: ''"));
    assertTrue(advanced.contains("&e%checkname%\n      500: intave internals storelog"));
    assertTrue(advanced.contains("&7(banned)\n      - intave ban {player} 12h"));
  }

  @Test
  void spacingPreservesCustomQuotesUnicodeAndIntentionalLineBreaks() {
    var config = ConfigSchema.SIMPLE.defaults();
    String verbose = "{prefix} " + "staff ".repeat(18) + "🎮 player's {message} #1";
    config.set("verbose", verbose);
    config.set("verbose-rtl", "{player}\n# staff only\n{message}");
    String yaml = ConfigLayout.render(config);
    assertTrue(yaml.contains("verbose: '" + verbose.replace("'", "''") + "'\n\nverbose-rtl:"));
    assertEquals(config, ConfigSection.parse(yaml));
  }

  @Test
  void legacySwitchesKeepTheirMeaningDuringUpgradeAndReload() {
    var loader = new ConfigurationLoader(directory);
    var simple = file("config.yml");
    String original = "config: THIS\r\n# Server 🎮\r\ndisable-marlows-crystal-optimizer: off # keep\r\nfile-log: Yes\r\n";
    simple.write(original);

    var settings = loader.fetchConfiguration();
    assertNull(loader.invalidConfigurationFile());
    assertEquals(CrystalOptimizerMode.DETECT, CrystalOptimizerMode.from(settings));
    assertTrue(settings.getBoolean("logging.file-log"));
    assertTrue(ConfigSection.readText(simple).startsWith(original));
    assertEquals("DETECT", ConfigSection.load(simple).getString("crystal-optimizers"));
    assertEquals(settings, loader.fetchConfiguration());

    simple.write("config: ADVANCED\n");
    var advanced = file("advanced.yml");
    advanced.write("compatibility: {disable-crystal-optimizers: NO}\ncheck: {filter: {enabled: On}}\n");
    settings = loader.fetchConfiguration();
    assertNull(loader.invalidConfigurationFile());
    assertEquals(CrystalOptimizerMode.DETECT, CrystalOptimizerMode.from(settings));
    assertEquals(true, settings.get("check.filter.enabled"));
    assertEquals(settings, ConfigSection.load(advanced));
  }

  @Test
  void resolvesOnlyPlainBooleanValuesAndKeepsKeysAndAnchors() {
    var config = ConfigSection.parse("on: &flag YES\ncopy: *flag\noff: !!str no\nquoted: 'off'\n");
    assertEquals(true, config.get("on"));
    assertTrue(config.getBoolean("copy"));
    assertEquals("no", config.get("off"));
    assertTrue(config.getBoolean("quoted", true));
    assertEquals(config, ConfigSection.parse(config.toYaml()));
  }

  @Test
  void legacyBooleanWordsInStringsStayTextWhenGeneratingAdvancedSettings() {
    file("config.yml").write("config: ADVANCED\nprefix: 'off'\ncommand-name: \"yes\"\n"
      + "verbose: |-\n  no\nban-commands: ['on', 'say no']\n");
    var loader = new ConfigurationLoader(directory);
    var settings = loader.fetchConfiguration();
    assertNull(loader.invalidConfigurationFile());
    assertEquals("off", settings.get("layout.prefix"));
    assertEquals("yes", settings.get("command.name"));
    assertEquals("no", settings.get("layout.verbose"));
    assertEquals(List.of("intave internals staffalert &c%name% &4%checkname% &7(banned)", "on", "say no"),
      settings.getStringList("check.timer.thresholds.100"));
    assertEquals(settings, loader.fetchConfiguration());
  }

  @Test
  void missingCommandListsDoNotEnableDefaultBansForExistingCustomers() {
    file("config.yml").write("config: THIS\ncrystal-optimizers: DETECT\n");
    var config = new ConfigurationLoader(directory).fetchConfiguration();
    assertEquals(List.of("intave internals staffalert &c%name% &4%checkname% &7(banned)"),
      config.getStringList("check.timer.thresholds.100"));
    assertEquals(2, config.getStringList("check.killaura.thresholds.50").size());
  }

  @Test
  void commandExpansionIsIsolatedBetweenLoads() {
    var first = SimpleToAdvancedConfigConverter.convert(ConfigSection.parse("ban-commands: [first]"));
    var second = SimpleToAdvancedConfigConverter.convert(ConfigSection.parse("ban-commands: [second]"));
    String key = "check.timer.thresholds.100";
    assertEquals("first", first.getStringList(key).get(1));
    assertEquals("second", second.getStringList(key).get(1));
    assertEquals("$ban$", ConfigSchema.ADVANCED.defaults().getStringList(key).get(1));
  }

  @Test
  void keepsCustomCommandsInOrderAcrossSimpleAndAdvancedModes() {
    String original = "config: THIS\r\n# Operator notes 🎮\r\ncrystal-optimizers: DETECT\r\n"
      + "command-name: sentinel\r\nphysics-mm: LENIENT\r\nprefix: 'Guard: #1 '\r\n"
      + "kick-commands: [] # deliberately disabled\r\nban-commands:\r\n"
      + "  - 'custom:record \"%name%\" #42' # keep this\r\n"
      + "  - 'audit {player} \\path'\r\n  - 'audit {player} \\path'\r\n";
    var simple = file("config.yml");
    simple.write(original);
    var loader = new ConfigurationLoader(directory);
    var settings = loader.fetchConfiguration();
    assertNull(loader.invalidConfigurationFile());
    assertEquals(original, ConfigSection.readText(simple));
    assertEquals("Guard: #1 ", settings.getString("layout.prefix"));
    assertEquals("sentinel", settings.getString("command.name"));
    assertEquals("LENIENT", settings.getString("check.movement.mitigation"));
    assertEquals(List.of("intave internals staffalert &c%name% &4%checkname% &7(banned)",
      "custom:record \"%name%\" #42", "audit {player} \\path", "audit {player} \\path"),
      settings.getStringList("check.timer.thresholds.100"));
    assertEquals(2, settings.getStringList("check.killaura.thresholds.50").size());
    simple.write(original.replace("THIS", "ADVANCED"));
    assertEquals(settings, loader.fetchConfiguration());
    assertEquals(settings, ConfigSection.load(file("advanced.yml")));
  }

  @Test
  void existingAdvancedAndLegacyThresholdsKeepTheirOriginalBytes() {
    String source = "# Review only 🎮\r\ncompatibility: {crystal-optimizers: ALLOW}\r\n"
      + "check:\r\n  movement:\r\n    thresholds:\r\n"
      + "      '300': 'custom:log {player} #1'  # staff only\r\n"
      + "      500:\r\n        - 'say {check} {vl}'\r\n        # repeat on purpose\r\n"
      + "        - 'say {check} {vl}'\r\n  hitbox:\r\n    applicable-thresholds:\r\n"
      + "      reach:\r\n        100: ['one', 'two'] # inline\r\ncustom-key: keep";
    var loader = new ConfigurationLoader(directory);
    file("config.yml").write("config: ADVANCED\n");
    for (String name : List.of("advanced.yml", "settings.yml")) {
      var file = file(name);
      file.write(source);
      var settings = loader.fetchConfiguration();
      assertNull(loader.invalidConfigurationFile());
      var movement = Thresholds.read(settings.section("check.movement.thresholds"), UnaryOperator.identity());
      assertEquals(List.of("custom:log {player} #1"), movement.get(300));
      assertEquals(List.of("say {check} {vl}", "say {check} {vl}"), movement.get(500));
      assertEquals(List.of("one", "two"), settings.getStringList("check.hitbox.applicable-thresholds.reach.100"));
      assertEquals("keep", settings.getString("custom-key"));
      assertEquals(settings, loader.fetchConfiguration());
      assertEquals(source, ConfigSection.readText(file));
    }
  }

  @Test
  void addingAnOptimizerDefaultDoesNotReserializeCustomerThresholds() {
    String original = "# Custom server\ncheck:\n  movement:\n    thresholds:\n"
      + "      300: 'warn {player}' # custom\n      800: [ 'audit {vl}', 'myban {player} 2d' ]\n";
    var advanced = file("advanced.yml");
    file("config.yml").write("config: ADVANCED\n");
    advanced.write(original);
    var loader = new ConfigurationLoader(directory);
    var settings = loader.fetchConfiguration();
    assertEquals("DETECT_AND_BLOCK", settings.getString("compatibility.crystal-optimizers"));
    String upgraded = ConfigSection.readText(advanced);
    assertTrue(upgraded.startsWith(original));
    assertEquals(settings, loader.fetchConfiguration());
    assertEquals(upgraded, ConfigSection.readText(advanced));
  }

  @Test
  void invalidFilesAreReportedWithoutBeingReplaced() {
    var loader = new ConfigurationLoader(directory);
    String broken = "check: [unclosed\n";
    for (String name : List.of("config.yml", "advanced.yml", "settings.yml")) {
      file("config.yml").write("config: ADVANCED\n");
      file(name).write(broken);
      loader.fetchConfiguration();
      assertEquals(name, loader.invalidConfigurationFile());
      assertEquals(broken, ConfigSection.readText(file(name)));
    }
  }

  private Resource file(String name) {
    return Resources.resourceFromFile(new File(directory, name));
  }
}

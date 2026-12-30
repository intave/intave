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

import space.arim.dazzleconf.engine.Comments;

import java.util.Collections;
import java.util.List;

public interface SimpleConfig {
  @Comments({
    "Selected config",
    "  THIS     - use this config, disregard advanced.yml if it exists",
    "  ADVANCED - use advanced.yml, disregard the rest of this file.",
    "             The advanced.yml file will be generated when first selected,",
    "             with the placeholders from this file",
    "  ONLINE/[config-name] (planned) - use the cloud config"
  })
  @ConfigOrder(1)
  default String config() {
    return "THIS";
  }

  @ConfigOrder(2)
  default String prefix() {
    return "&8[&c&lIntave&8]&7 ";
  }

  @Comments("Set a custom command instead of /intave.")
  @ConfigOrder(3)
  default String commandName() {
    return "intave";
  }

  @Comments("Both defaults temporarily ban the account. With no cloud connection, bans apply locally.")
  @ConfigOrder(4)
  default List<String> kickCommands() {
    return Collections.singletonList("intave ban {player} 30s");
  }

  @ConfigOrder(5)
  default List<String> banCommands() {
    return Collections.singletonList("intave ban {player} 12h");
  }

  @Comments({
    "Cloud token",
    "  Required for cloud features, such as cloud-based detection, logging and cross-account analysis.",
    "  Obtainable at https://intave.de"
  })
  @ConfigOrder(6)
  default String cloudToken() {
    return "ct_EXAMPLE-TOKEN";
  }

  @Comments("Enable experimental detections.")
  @ConfigOrder(7)
  default boolean useExperimentalDetections() {
    return false;
  }

  @Comments({
    "Movement setback sensitivity",
    "  Choose between AGGRESSIVE, CAREFUL, LENIENT, BARELY and SILENT",
    "  FALSE POSITIVES? -> REPORT THEM"
  })
  @ConfigOrder(8)
  default String movementMm() {
    return "BARELY";
  }

  @Comments({
    "ALLOW skips only the Protocol checks specific to crystal optimizers.",
    "DETECT checks gameplay without asking mods to disable themselves.",
    "DETECT_AND_BLOCK also asks supported mods to disable themselves. Some remember",
    "this choice. Intave disconnects players if a detected mod cannot be disabled",
    "or fails to send a required acknowledgement within 5 seconds."
  })
  @ConfigOrder(9)
  default String crystalOptimizers() {
    return "DETECT_AND_BLOCK";
  }

  @Comments({
    "Cloud privacy control",
    "  HIGHEST_PRIVACY - only the most critical data is sent (player UUID and usage data)",
    "  BEST_DETECTION  - also use IP address for cross-account analysis & detection"
  })
  @ConfigOrder(10)
  default String privacy() {
    return "BEST_DETECTION";
  }

  @Comments("Save Intave logs to disk.")
  @ConfigOrder(11)
  default boolean fileLog() {
    return false;
  }

  @ConfigOrder(12)
  default String verbose() {
    return "{prefix} &c{player}&7/{trust-color}&7 {message} {details} (+{vladded} -> {vl})";
  }

  @ConfigOrder(13)
  default String verboseRtl() {
    return "";
  }
}

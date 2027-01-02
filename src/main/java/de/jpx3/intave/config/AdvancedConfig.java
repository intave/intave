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

import space.arim.dazzleconf.engine.CommentLocation;
import space.arim.dazzleconf.engine.Comments;
import space.arim.dazzleconf.engine.liaison.SubSection;

import java.util.LinkedHashMap;
import java.util.Map;

public interface AdvancedConfig {
  @Comments({
    "Before you change anything here:",
    "",
    "In the overwhelming majority of cases, changing stuff here will break things.",
    "It is recommended not to change anything here unless you know exactly what you are doing.",
    "When you experience false positives, report them to us, and we will fix them.",
    "Before changing anything, please check the Intave console output for any warnings or instructions.",
    "You can ban the following checks:",
    "  - Hitbox.reach at VL 200",
    "  - Killaura at VL 100",
    "If you have any questions, contact us on discord.",
    "",
    "Staff alerts use &e for warnings, &c for escalations and &4 for kicks or bans."
  })
  @ConfigOrder(1)
  @SubSection CheckConfig check();

  @Comments("Enable experimental detections.")
  @ConfigOrder(2)
  default boolean useExperimentalDetections() {
    return false;
  }

  @ConfigOrder(3)
  @SubSection Storage storage();

  @ConfigOrder(4)
  @SubSection Blacklist blacklist();

  @ConfigOrder(5)
  @SubSection Compatibility compatibility();

  @ConfigOrder(6)
  @SubSection Command command();

  @Comments({
    "You should disable any of these options **ONLY**",
    "when experiencing serious problems and **ONLY** after reporting the issue to us.",
    "Leaving any of these disabled can result in severely reduced security and stability."
  })
  @ConfigOrder(7)
  @SubSection FaultKicks faultKicks();

  @ConfigOrder(8)
  @SubSection Logging logging();

  @ConfigOrder(9)
  @SubSection Layout layout();

  interface Storage {
    @Comments("Should Intave try to transfer VLs when switching between servers?")
    @ConfigOrder(1)
    default boolean recoverVl() {
      return true;
    }
  }

  interface Blacklist {
    @ConfigOrder(1)
    default boolean apply() {
      return true;
    }

    @ConfigOrder(2)
    default boolean messageInChat() {
      return false;
    }

    @ConfigOrder(3)
    default String kickMessage() {
      return "&cYou are on an anti-cheat blacklist and can't join this server";
    }
  }

  interface Compatibility {
    @Comments({
      "ALLOW skips only the Protocol checks specific to crystal optimizers.",
      "DETECT checks gameplay without asking mods to disable themselves.",
      "DETECT_AND_BLOCK also asks supported mods to disable themselves. Some remember",
      "this choice. Intave disconnects players if a detected mod cannot be disabled",
      "or fails to send a required acknowledgement within 5 seconds."
    })
    @ConfigOrder(1)
    default String crystalOptimizers() {
      return "DETECT_AND_BLOCK";
    }

    @Comments({
      "Ask LabyMod 3 on Minecraft 1.8 to disable Old Blockbuild for this connection.",
      "Set this to false if another plugin manages LabyMod permissions. Interaction checks stay active."
    })
    @ConfigOrder(2)
    default boolean disableLabymodBlockbuild() {
      return true;
    }

    @Comments({
      "Ask Badlion Client on Minecraft 1.8 to disable the Block Hit animation for this connection.",
      "Set this to false if another plugin or proxy manages Badlion mod settings."
    })
    @ConfigOrder(3)
    default boolean disableBadlionBlockhit() {
      return true;
    }

    @Comments({
      "Enabling will have no security impact, but may make",
      "Intave more visible to cheaters debugging network traffic"
    })
    @ConfigOrder(4)
    default boolean noTransactionObfuscation() {
      return false;
    }
  }

  interface Command {
    @Comments({
      "Main command without the slash. Restart to apply. A custom name replaces both /intave and /iac.",
      "Existing reroutes and threshold commands that use either name follow the new command."
    })
    @ConfigOrder(1)
    default String name() {
      return "intave";
    }

    @ConfigOrder(2)
    default Map<String, String> reroute() {
      Map<String, String> routes = new LinkedHashMap<>();
      routes.put("/alerts", "/intave alerts");
      routes.put("/cps", "/intave cps");
      return routes;
    }

    @Comments("Disable the command, vanish and Log4j filters to avoid 1.12 tab-completion kicks")
    @ConfigOrder(3)
    default boolean fixTabKicks() {
      return false;
    }
  }

  interface FaultKicks {
    @ConfigOrder(1)
    default boolean positionFaults() {
      return true;
    }

    @ConfigOrder(2)
    default boolean missingPositionUpdate() {
      return true;
    }

    @ConfigOrder(3)
    default boolean feedbackFaults() {
      return true;
    }

    @ConfigOrder(4)
    default boolean ignoringFeedback() {
      return true;
    }

    @ConfigOrder(5)
    default boolean invalidKeyInput() {
      return true;
    }

    @ConfigOrder(6)
    default boolean invalidPlayerAction() {
      return true;
    }

    @ConfigOrder(7)
    default boolean inventoryFaults() {
      return true;
    }
  }

  interface Logging {
    @Comments("Save logs to a file?")
    @ConfigOrder(1)
    default boolean fileLog() {
      return false;
    }

    @Comments("Show trustfactor changes in the console?")
    @ConfigOrder(2)
    default boolean trustfactor() {
      return true;
    }

    @Comments("Show client version on join in the console?")
    @ConfigOrder(3)
    default boolean clientVersion() {
      return true;
    }

    @Comments("Show command executions in the console?")
    @ConfigOrder(4)
    default boolean commandExecution() {
      return true;
    }

    @Comments("Show fault kicks in the console?")
    @ConfigOrder(5)
    default boolean faultKicks() {
      return true;
    }

    @Comments("Verbose mode (ALL, MITIGATED, SELECTED)")
    @Comments(value = {"debugging purposes, do not activate", "feedback-dump: false"}, location = CommentLocation.BELOW)
    @ConfigOrder(6)
    default String verboseMode() {
      return "MITIGATED";
    }
  }

  interface Layout {
    @ConfigOrder(1)
    default String verbose() {
      return "{prefix} &c{player}&7/{trust-color}&7 {message} {details} (+{vladded} -> {vl})";
    }

    @ConfigOrder(2)
    default String verboseRtl() {
      return "";
    }

    @ConfigOrder(3)
    default String staffAlert() {
      return "{prefix}&c&lAlert &7{text}";
    }

    @ConfigOrder(4)
    default String prefix() {
      return "&8[&c&lIntave&8]&7 ";
    }
  }
}

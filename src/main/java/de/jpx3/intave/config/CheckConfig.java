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

import static de.jpx3.intave.config.Thresholds.*;

public interface CheckConfig {
  @ConfigOrder(1)
  @SubSection Movement movement();

  @ConfigOrder(2)
  @SubSection Timer timer();

  @ConfigOrder(3)
  @SubSection Killaura killaura();

  @ConfigOrder(4)
  @SubSection Hitbox hitbox();

  @ConfigOrder(5)
  @SubSection Interaction interaction();

  @ConfigOrder(6)
  @SubSection Autoclicker autoclicker();

  @ConfigOrder(7)
  @SubSection Macro macro();

  @ConfigOrder(8)
  @SubSection Protocol protocol();

  @ConfigOrder(9)
  @SubSection Filter filter();

  @ConfigOrder(10)
  @SubSection Scaffold scaffold();

  @ConfigOrder(11)
  @SubSection Inventory inventory();

  @ConfigOrder(12)
  @SubSection Cloud cloud();

  interface OnDetection {
    @Comments("Can help reduce item-related false positives")
    @ConfigOrder(1)
    default boolean resetItemUsage() {
      return true;
    }

    @Comments("Close open inventories on every Movement flag, including in SILENT mode")
    @ConfigOrder(2)
    default boolean closeInventory() {
      return true;
    }

    @Comments("Can help reduce ghost-block related false positives")
    @ConfigOrder(3)
    default boolean refreshNearbyBlocks() {
      return true;
    }
  }

  interface Movement {
    @Comments({
      "Severely nerfs the Movement check",
      "  This option should not be necessary, and will allow players to cheat",
      "  FALSE POSITIVES -> REPORT THEM"
    })
    @ConfigOrder(1)
    default boolean highTolerance() {
      return false;
    }

    @Comments({
      "Mitigation mode",
      "  Choose between AGGRESSIVE, CAREFUL, LENIENT, BARELY and SILENT",
      "  FALSE POSITIVES -> REPORT THEM"
    })
    @ConfigOrder(2)
    default String mitigation() {
      return "BARELY";
    }

    @Comments("Check for NoSlowdown cheats?")
    @ConfigOrder(3)
    default boolean enforceItemSlowdown() {
      return true;
    }

    @ConfigOrder(4)
    @SubSection OnDetection onDetection();

    @Comments("DO NOT BAN")
    @ConfigOrder(5)
    default Thresholds thresholds() {
      return new Thresholds()
        .single(300, WARN)
        .single(500, STORE_LOG)
        .single(800, ALERT);
    }
  }

  interface Timer {
    @Comments({
      "Enable if you want to halt outgoing packets if a player is not sending packets to us",
      "Very effective against blink in combat"
    })
    @ConfigOrder(1)
    default boolean reverseBlink() {
      return true;
    }

    @Comments({
      "The maximum ticks a player is allowed to exist behind server tick, aka. \"blink\", -1 to disable",
      "An aggressive setting would be 3 seconds = 60 ticks"
    })
    @ConfigOrder(2)
    default int blinkLimit() {
      return 5;
    }

    @ConfigOrder(3)
    default Thresholds thresholds() {
      return new Thresholds()
        .single(75, ALERT)
        .list(100, BAN_ALERT, BAN);
    }
  }

  interface Killaura {
    @ConfigOrder(1)
    default boolean enabled() {
      return true;
    }

    @Comments({
      "Sets the violation level increases for each heuristic type.",
      "- The number must be an integer and -1 disables the checks",
      "- 0 keeps the check activated and combat nerfers will be applied but no violations are added",
      "Attack Heuristics"
    })
    @ConfigOrder(2)
    default int attackAccuracy() {
      return 4;
    }

    @ConfigOrder(3)
    default int attackRequired() {
      return 3;
    }

    @ConfigOrder(4)
    default int preAttack() {
      return 4;
    }

    @Comments("Rotation Heuristics")
    @ConfigOrder(5)
    default int rotationAccuracy() {
      return 4;
    }

    @ConfigOrder(6)
    default int rotationExact() {
      return 10;
    }

    @ConfigOrder(7)
    default int rotationSnap() {
      return 5;
    }

    @ConfigOrder(8)
    default int rotationSensitivity() {
      return -1;
    }

    @ConfigOrder(9)
    default int rotationReset() {
      return 3;
    }

    @Comments("Other")
    @ConfigOrder(10)
    default int inventoryRotations() {
      return 2;
    }

    @ConfigOrder(11)
    default int blocking() {
      return 0;
    }

    @ConfigOrder(12)
    default int noSwing() {
      return 0;
    }

    @ConfigOrder(13)
    default int swingOrder() {
      return 3;
    }

    @Comments(value = "prevents spamming sprint packets to apply more knockback on targets", location = CommentLocation.INLINE)
    @ConfigOrder(14)
    default int sprintToggles() {
      return 2;
    }

    @Comments(value = "prevents slot switches while breaking blocks", location = CommentLocation.INLINE)
    @ConfigOrder(15)
    default int toolSwitch() {
      return 3;
    }

    @ConfigOrder(16)
    default Thresholds thresholds() {
      return new Thresholds()
        .list(20, STORE_LOG, WARN)
        .list(40, ALERT)
        .list(50, STORE_LOG, KICK_ALERT, KICK);
    }
  }

  interface ApplicableThresholds {
    @Comments("BAN at high VL")
    @ConfigOrder(1)
    default Thresholds reach() {
      return new Thresholds()
        .single(50, WARN)
        .single(100, ALERT)
        .list(150, STORE_LOG, KICK_ALERT, KICK);
    }

    @Comments("BAN NOT NECESSARY")
    @ConfigOrder(2)
    default Thresholds hitbox() {
      return new Thresholds()
        .single(50, WARN)
        .single(100, ALERT);
    }

    @Comments("BAN NOT NECESSARY")
    @ConfigOrder(3)
    default Thresholds timeout() {
      return new Thresholds()
        .single(50, WARN)
        .single(100, ALERT);
    }
  }

  interface Hitbox {
    @ConfigOrder(1)
    default boolean enabled() {
      return true;
    }

    @ConfigOrder(2)
    @SubSection ApplicableThresholds applicableThresholds();
  }

  interface Toggle {
    @ConfigOrder(1)
    default boolean enabled() {
      return true;
    }
  }

  interface Interaction {
    @ConfigOrder(1)
    default boolean enabled() {
      return true;
    }

    @ConfigOrder(2)
    @SubSection Toggle raytrace();

    @Comments("BAN NOT NECESSARY")
    @ConfigOrder(3)
    default Thresholds thresholds() {
      return new Thresholds()
        .single(50, WARN)
        .single(100, ALERT);
    }
  }

  interface SpeedLimit {
    @ConfigOrder(1)
    default boolean enabled() {
      return true;
    }

    @ConfigOrder(2)
    default int maxCps() {
      return 30;
    }

    @ConfigOrder(3)
    default Thresholds thresholds() {
      return new Thresholds()
        .single(50, WARN)
        .list(100, KICK_ALERT, KICK);
    }
  }

  interface Autoclicker {
    @ConfigOrder(1)
    default boolean enabled() {
      return true;
    }

    @ConfigOrder(2)
    @SubSection Toggle patterns();

    @Comments("DO NOT BAN")
    @ConfigOrder(3)
    default Thresholds thresholds() {
      return new Thresholds()
        .single(50, WARN)
        .list(100, KICK_ALERT, KICK);
    }

    @ConfigOrder(4)
    @SubSection SpeedLimit speedLimit();
  }

  interface Macro {
    @ConfigOrder(1)
    default boolean enabled() {
      return true;
    }

    @Comments("DO NOT BAN")
    @ConfigOrder(2)
    default Thresholds thresholds() {
      return new Thresholds()
        .single(50, WARN)
        .list(100, KICK_ALERT, KICK);
    }
  }

  interface Protocol {
    @ConfigOrder(1)
    default boolean enabled() {
      return true;
    }

    @ConfigOrder(2)
    default int sstVl() {
      return 50;
    }

    @ConfigOrder(3)
    default int packetOrderVl() {
      return 5;
    }

    @ConfigOrder(4)
    default Thresholds thresholds() {
      return new Thresholds()
        .single(50, WARN)
        .list(100, KICK_ALERT, KICK);
    }
  }

  interface Filter {
    @ConfigOrder(1)
    default boolean enabled() {
      return true;
    }

    @Comments("Mask the health of other living entities except bosses")
    @ConfigOrder(2)
    default boolean health() {
      return true;
    }

    @Comments("Hide vanished players from player updates and command suggestions")
    @ConfigOrder(3)
    default boolean vanish() {
      return true;
    }

    @Comments("Hide Intave commands and apply command.reroute")
    @ConfigOrder(4)
    default boolean command() {
      return true;
    }

    @Comments("Block Log4j lookup expressions in chat and commands")
    @ConfigOrder(5)
    default boolean log4j() {
      return true;
    }
  }

  interface Scaffold {
    @ConfigOrder(1)
    default boolean enabled() {
      return true;
    }

    @ConfigOrder(2)
    default boolean checkTimings() {
      return false;
    }

    @Comments({
      "Set a limit for the cumulative rotation in a 5 second window",
      "This helps to prevent very strong high-rotation scaffold cheats",
      "In certain scenarios Intave will deduct up to 1250 combined degrees from this value",
      "360 degrees = 1 full rotation"
    })
    @ConfigOrder(3)
    default int rotationLimit() {
      return 3000;
    }

    @ConfigOrder(4)
    default Thresholds thresholds() {
      return new Thresholds()
        .single(100, WARN)
        .list(200, STORE_LOG, KICK_ALERT, KICK);
    }
  }

  interface Inventory {
    @ConfigOrder(1)
    default boolean enabled() {
      return true;
    }

    @ConfigOrder(2)
    default boolean highTolerance() {
      return true;
    }

    @Comments("DO NOT BAN")
    @ConfigOrder(3)
    default Thresholds thresholds() {
      return new Thresholds()
        .single(50, WARN)
        .list(100, SEVERE);
    }
  }

  interface Detection {
    @ConfigOrder(1)
    default Thresholds thresholds() {
      return new Thresholds()
        .list(100, STORE_LOG, BAN_ALERT, BAN);
    }
  }

  interface Fingerprinting {
    @ConfigOrder(1)
    default String kickMessage() {
      return "&cYou closely match a recently banned player.";
    }
  }

  interface AntiBaritone {
    @ConfigOrder(1)
    default String kickMessage() {
      return "&cYou may not use automation scripts.";
    }
  }

  interface AntiVpn {
    @ConfigOrder(1)
    default String kickMessage() {
      return "&cYou may not enter with a VPN or proxy.";
    }
  }

  interface SkinProfanity {
    @ConfigOrder(1)
    default String kickMessage() {
      return "&cPlease change your skin, as it contains inappropriate content.";
    }
  }

  interface ChatProfanity {
    @Comments("BLOCK, SHADOW_BLOCK, or NONE")
    @ConfigOrder(1)
    default String filterMode() {
      return "SHADOW_BLOCK";
    }

    @ConfigOrder(2)
    default String blockMessage() {
      return "&cAvoid inappropriate language.";
    }

    @ConfigOrder(3)
    default String spamMessage() {
      return "&cDon't spam.";
    }
  }

  interface Cloud {
    @ConfigOrder(1)
    default boolean enabled() {
      return true;
    }

    @Comments("Cloud token")
    @ConfigOrder(2)
    default String token() {
      return "ct_EXAMPLE-TOKEN";
    }

    @Comments("Enable/disable in the dashboard")
    @ConfigOrder(3)
    @SubSection Detection detection();

    @Comments("Enable/disable in the dashboard")
    @ConfigOrder(4)
    @SubSection Fingerprinting fingerprinting();

    @Comments("Enable/disable in the dashboard")
    @ConfigOrder(5)
    @SubSection AntiBaritone antiBaritone();

    @Comments("Enable/disable in the dashboard")
    @ConfigOrder(6)
    @SubSection AntiVpn antiVpn();

    @Comments("Enable/disable in the dashboard")
    @ConfigOrder(7)
    @SubSection SkinProfanity skinProfanity();

    @Comments("Enable/disable in the dashboard")
    @ConfigOrder(8)
    @SubSection ChatProfanity chatProfanity();

    @ConfigOrder(9)
    default String privacyMode() {
      return "BEST_DETECTION";
    }
  }
}

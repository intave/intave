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

package de.jpx3.intave.module.violation;

import de.jpx3.intave.module.violation.placeholder.Placeholders;
import de.jpx3.intave.module.violation.placeholder.PlayerContext;
import de.jpx3.intave.module.violation.placeholder.ViolationPlaceholderContext;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

class MessageFormatterTest {
  @Test
  void staffAlertsKeepThePlayerNameRedForEverySeverity() {
    var player = new PlayerContext("Alice", UUID.randomUUID(), InetAddress.getLoopbackAddress());
    var violation = new ViolationPlaceholderContext("Movement", "", "", 0, 100);
    for (String color : new String[] {"&e", "&c", "&4"}) {
      String command = "intave internals staffalert &c%name% " + color + "%checkname%";
      String resolved = Placeholders.replacePlaceholders(command, player, violation);
      assertEquals("intave internals staffalert &cAlice " + color + "Movement",
        MessageFormatter.formatCommand(resolved, label -> true));
    }
  }

  @Test
  void formatsMinecraftCommandsRegardlessOfLabelOrMessagePosition() {
    for (String command : new String[] {"say", "minecraft:me", "kick Player", "ban Player", "execute as @a run say"}) {
      assertEquals(command + "  Removed (No Log-Id)",
        MessageFormatter.formatCommand(command + "  &cRemoved (§l{log-id}§r)", label -> false));
    }
  }

  @Test
  void preservesSelectorsAtAnyArgumentPosition() {
    String command = "execute as @a[nbt={Tags:['a ]', '§bblue']}, name=\"a \\\"b\\\"\" ] at @e[tag=&aGreen] run say ";
    assertEquals(command + "Hello", MessageFormatter.formatCommand(command + "§cHello", label -> false));
  }

  @Test
  void leavesPluginCommandsTheirColorSyntaxIncludingWhenTheyOverrideAVanillaLabel() {
    for (String command : new String[] {"intave internals staffalert", "staffalert", "essentials:kick Player", "kick Player"}) {
      assertEquals(command + " &cAlert &aGreen", MessageFormatter.formatCommand(command + " §cAlert &aGreen", label -> {
        assertEquals(command.split(" ")[0], label);
        return true;
      }));
    }
  }

  @Test
  void preservesStructuredStylesSpacingAndCommandsWithoutArguments() {
    String command = "minecraft:tellraw @a {text:'Alert  received',color:'red',bold:true}";
    assertEquals(command, MessageFormatter.formatCommand(command, label -> fail("No colors to translate")));
    assertEquals("list", MessageFormatter.formatCommand("list", label -> fail("No arguments to translate")));
  }

  @Test
  void preservesAmpersandsInClickEventUrls() {
    String url = "https://example.com/report?id=7&check=reach&debug=true";
    String command = "tellraw @a {text:'&cOpen report',click_event:{action:'open_url',url:'" + url + "'}}";
    assertEquals(command.replace("&cOpen", "Open"), MessageFormatter.formatCommand(command, label -> false));
  }
}

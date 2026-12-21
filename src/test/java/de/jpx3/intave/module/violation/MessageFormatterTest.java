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

import de.jpx3.intave.config.SimpleToAdvancedConfigConverter;
import de.jpx3.intave.module.violation.placeholder.Placeholders;
import de.jpx3.intave.module.violation.placeholder.PlayerContext;
import de.jpx3.intave.module.violation.placeholder.ViolationPlaceholderContext;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.user.i18n.Language;
import org.bukkit.ChatColor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.text.Bidi;
import java.util.EnumSet;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class MessageFormatterTest {
  private static final EnumSet<Language> RTL_LAYOUT_LANGUAGES = EnumSet.of(Language.ARABIC, Language.PERSIAN);

  @Test
  void rtlVerboseKeepsThePlayerRightOfTheMessageAndTheLevelChangeLeftToRight() {
    var config = YamlConfiguration.loadConfiguration(new InputStreamReader(
      getClass().getResourceAsStream("/advanced.yml"), StandardCharsets.UTF_8));
    var mode = ViolationOutputMode.FINE;
    for (Language language : EnumSet.complementOf(RTL_LAYOUT_LANGUAGES)) {
      assertEquals(config.getString("layout.verbose"), mode.layout(config, language, "[Intave]"));
    }
    String layout = mode.layout(config, Language.ARABIC, "[Intave]");
    assertEquals(layout, mode.layout(config, Language.PERSIAN, "[Intave]"));
    config.set("layout.verbose-rtl", null);
    for (Language language : RTL_LAYOUT_LANGUAGES) {
      assertEquals(layout, mode.layout(config, language, "[Intave]"));
      assertRightToLeftOrder(config, language);
    }
  }

  private static void assertRightToLeftOrder(YamlConfiguration config, Language language) {
    var mode = ViolationOutputMode.FINE;
    String message = language.text("violation.movement");
    String trust = language.text("trust.red");
    for (String prefix : new String[] {"§c[Intave]", "§c[أمان]", ""}) {
      for (String details : new String[] {"", "dx=0.1"}) {
        var violation = new ViolationPlaceholderContext("Movement", message, details, 1, 3);
        String output = Placeholders.replacePlaceholders(mode.layout(config, language, prefix), violation,
          () -> Map.of("prefix", prefix, "player", "ValuePatcher", "trust-color", "§c" + trust));
        String plain = ChatColor.stripColor(ChatColor.translateAlternateColorCodes('&', output)).trim().replace("  ", " ");
        String rendered = visualOrder(plain);
        assertTrue(rendered.contains(new StringBuilder(message).reverse() + " ValuePatcher/" + new StringBuilder(trust).reverse()), rendered);
        assertTrue(rendered.contains("VL +2.00 -> 3.00"), rendered);
      }
    }
  }

  private static String visualOrder(String plain) {
    var bidi = new Bidi(plain, Bidi.DIRECTION_DEFAULT_RIGHT_TO_LEFT);
    var visual = new Character[plain.length()];
    var levels = new byte[plain.length()];
    for (int i = 0; i < plain.length(); i++) {
      visual[i] = plain.charAt(i);
      levels[i] = (byte) bidi.getLevelAt(i);
    }
    Bidi.reorderVisually(levels, 0, visual, 0, visual.length);
    var rendered = new StringBuilder();
    for (char c : visual) rendered.append(c);
    return rendered.toString();
  }

  @Test
  void customVerboseLayoutsArePreservedUnlessAnRtlOverrideIsConfigured() {
    var simple = Resources.memoryResource();
    var advanced = Resources.memoryResource();
    simple.write("verbose: '%name% %message%'\nverbose-rtl: '%message% &c%name%'");
    advanced.write(Resources.resourceFromJarOrBuild("advanced.yml"));
    new SimpleToAdvancedConfigConverter(simple, advanced, Resources.resourceFromJarOrBuild("ctvs.mx")).convert();
    var config = YamlConfiguration.loadConfiguration(new InputStreamReader(advanced.read(), StandardCharsets.UTF_8));
    var mode = ViolationOutputMode.FINE;
    for (Language language : RTL_LAYOUT_LANGUAGES) {
      assertEquals("%message% &c%name%", mode.layout(config, language, ""));
    }
    assertEquals("%name% %message%", mode.layout(config, Language.ENGLISH, ""));
    config.set("layout.verbose-rtl", "");
    for (Language language : RTL_LAYOUT_LANGUAGES) {
      assertEquals("%name% %message%", mode.layout(config, language, ""));
    }
  }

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

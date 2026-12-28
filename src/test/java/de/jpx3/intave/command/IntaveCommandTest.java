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

package de.jpx3.intave.command;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.command.stages.CheckStage;
import de.jpx3.intave.user.i18n.Language;
import org.bukkit.command.PluginCommand;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class IntaveCommandTest {
  @Test
  void absentAndInvalidNamesKeepTheDefaultCommandAndAlias() throws Exception {
    for (String name : new String[]{null, "intave", "  ", "two words", "other:command", "a/b"}) {
      try (var registration = new TestCommandRegistration(name)) {
        var root = assertInstanceOf(PluginCommand.class, registration.map.getCommand("intave"));
        for (String label : List.of("intave", "iac", "intave:intave", "intave:iac")) {
          assertSame(root, registration.map.getCommand(label));
          assertTrue(IntavePlugin.command().matches(label));
        }
      }
    }
  }

  @Test
  void customNameReplacesBothLabelsAndDrivesCompletionHelpAndTranslations() throws Exception {
    CommandStage stage = CheckStage.singletonInstance();
    assertEquals("/intave check ", stage.commandPath());
    try (var registration = new TestCommandRegistration(" /Staff-AC ")) {
      var command = IntavePlugin.command();
      var root = assertInstanceOf(PluginCommand.class, registration.map.getCommand("staff-ac"));
      assertSame(root, registration.map.getCommand("intave:staff-ac"));
      for (String old : List.of("intave", "iac", "intave:intave", "intave:iac")) {
        assertNull(registration.map.getCommand(old));
        assertFalse(command.matches(old));
        assertEquals("staff-ac ban Alice 30s", command.resolve(old + " ban Alice 30s"));
      }
      assertEquals("say /intave info", command.resolve("say /intave info"));
      assertEquals("intave-tools ban", command.resolve("intave-tools ban"));
      assertEquals("Ava", PlayerInfoCompletion.prefix("/Intave:Staff-AC INFO Ava", false));
      assertNull(PlayerInfoCompletion.prefix("intave info Ava", true));
      assertEquals("/staff-ac check ", stage.commandPath());
      for (Language language : Language.values()) {
        assertTrue(language.text("debug.sort").contains("/staff-ac debug packets"), language.name());
      }
    }
    assertEquals("/intave check ", stage.commandPath());
  }

  @Test
  void enablingTheSamePluginAgainKeepsTheOriginalRegistration() throws Exception {
    try (var registration = new TestCommandRegistration("guard")) {
      var first = assertInstanceOf(PluginCommand.class, registration.map.getCommand("guard"));
      var command = IntaveCommand.register(first.getPlugin(), "guard");
      assertEquals("/guard", command.path());
      assertSame(first, registration.map.getCommand("guard"));
      assertSame(first, registration.map.getCommand("intave:guard"));
    }
  }

  @Test
  void collisionUsesTheNamespacedCommandAndLeavesTheExistingOneAlone() throws Exception {
    try (var registration = new TestCommandRegistration("version")) {
      var command = IntavePlugin.command();
      assertEquals("/intave:version", command.path());
      assertFalse(command.matches("version"));
      assertTrue(command.matches("/intave:version"));
      assertEquals("intave:version ban Alice 30s", command.resolve("intave ban Alice 30s"));
      var registered = assertInstanceOf(PluginCommand.class, registration.map.getCommand("intave:version"));
      assertNotSame(registered, registration.map.getCommand("version"));
    }
  }
}

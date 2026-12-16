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

package de.jpx3.intave.command.translator;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.command.TypeTranslator;
import de.jpx3.intave.user.i18n.MessageRecipient;
import org.bukkit.command.CommandSender;

import java.util.List;
import java.util.stream.Collectors;

public final class CheckTranslator extends TypeTranslator<Check> {
  public CheckTranslator() {
    super(Check.class);
  }

  @Override
  public Check resolve(MessageRecipient sender, String element, String forward) {
    IntavePlugin plugin = IntavePlugin.singletonInstance();
    if (!plugin.checks().hasCheck(element)) {
      sender.sendTranslatedMessage("argument.check", element);
      return null;
    }
    return plugin.checks().searchCheck(element);
  }

  @Override
  public List<String> settingConstrains(CommandSender commandSender) {
    return IntavePlugin.singletonInstance().checks().checks().stream()
      .map(Check::name)
      .collect(Collectors.toList());
  }
}

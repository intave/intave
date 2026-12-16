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

package de.jpx3.intave.command.stages;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.command.CommandStage;
import de.jpx3.intave.command.SubCommand;
import de.jpx3.intave.user.i18n.MessageRecipient;

import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_CHECK_DISABLE;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_CHECK_ENABLE;

public final class CheckStage extends CommandStage {
  private static CheckStage singletonInstance;

  private CheckStage() {
    super(BaseStage.singletonInstance(), "check");
  }

  @SubCommand(
    selectors = "disable",
    usage = "usage.check",
    description = "help.disable",
    permission = COMMAND_CHECK_DISABLE
  )
  public void disableCheck(MessageRecipient sender, Check check) {
    if (check instanceof Movement || check instanceof Timer) {
      sender.sendTranslatedMessage("check.locked", check.name());
      return;
    }
    if (!IntavePlugin.singletonInstance().checks().setEnabled(check, false)) {
      sender.sendTranslatedMessage("check.alreadyDisabled", check.name());
      return;
    }
    sender.sendTranslatedMessage("check.disabled", check.name());
    sender.sendTranslatedMessage("check.warning");
  }

  @SubCommand(
    selectors = "enable",
    usage = "usage.check",
    description = "help.enable",
    permission = COMMAND_CHECK_ENABLE
  )
  public void enableCheck(MessageRecipient sender, Check check) {
    if (!IntavePlugin.singletonInstance().checks().setEnabled(check, true)) {
      sender.sendTranslatedMessage("check.alreadyEnabled", check.name());
      return;
    }
    sender.sendTranslatedMessage("check.enabled", check.name());
  }

  public static CheckStage singletonInstance() {
    if (singletonInstance == null) {
      singletonInstance = new CheckStage();
    }
    return singletonInstance;
  }
}

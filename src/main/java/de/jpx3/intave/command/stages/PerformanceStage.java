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

import de.jpx3.intave.command.CommandStage;
import de.jpx3.intave.command.Optional;
import de.jpx3.intave.command.SubCommand;
import de.jpx3.intave.diagnostic.timings.Timing;
import de.jpx3.intave.user.User;

import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_VIEW;

public final class PerformanceStage extends CommandStage {
  private static PerformanceStage singletonInstance;

  private PerformanceStage() {
    super(BaseStage.singletonInstance(), "performance");
  }

  @SubCommand(
    selectors = "timings",
    usage = "",
    description = "help.timings",
    permission = COMMAND_DIAGNOSTICS_VIEW
  )
  public void timingsCommand(User user, @Optional String[] specifier) {
    TimingChatOutput.sendTimings(user, commandPath(), specifier, Timing.Type.GENERAL, TimeUnit.NANOSECONDS);
  }

  @SubCommand(
    selectors = "events",
    usage = "",
    description = "help.events",
    permission = COMMAND_DIAGNOSTICS_VIEW
  )
  public void eventTimingsCommand(User user, @Optional String[] specifier) {
    TimingChatOutput.sendTimings(user, commandPath(), specifier, Timing.Type.EVENT, TimeUnit.MILLISECONDS);
  }

  @SubCommand(
    selectors = "packets",
    usage = "",
    description = "help.packets",
    permission = COMMAND_DIAGNOSTICS_VIEW
  )
  public void packetTimingsCommand(User user, @Optional String[] specifier) {
    TimingChatOutput.sendTimings(user, commandPath(), specifier, Timing.Type.PACKET, TimeUnit.MILLISECONDS);
  }

  @SubCommand(
    selectors = "histogram",
    usage = "usage.timing",
    description = "help.histogram",
    permission = COMMAND_DIAGNOSTICS_VIEW,
    hideInHelp = true
  )
  public void histogramCommand(User user, String[] timingName) {
    TimingChatOutput.sendHistogram(user, timingName);
  }

  public static PerformanceStage singletonInstance() {
    if (singletonInstance == null) {
      singletonInstance = new PerformanceStage();
    }
    return singletonInstance;
  }
}

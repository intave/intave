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

package de.jpx3.intave.benchmark.movement;

import de.jpx3.intave.benchmark.movement.CobwebCourse.Scenario;

import java.io.File;

public final class NoWebEvaluation {
  private NoWebEvaluation() {
  }

  public static void main(String[] args) throws ReflectiveOperationException {
    var report = new MovementReport();
    System.out.printf("%-17s %-17s %5s %7s %8s %11s%n", "Scenario", "Profile", "Ticks", "Peak VL", "Reports", "Setback at");
    try (var probe = new MovementProbe()) {
      for (Scenario scenario : Scenario.values()) {
        for (var mode : AugustusNoWeb.values()) {
          if (mode.appliesTo(scenario)) {
            var frames = CobwebCourse.trajectory(scenario, mode);
            var results = probe.replay(CobwebCourse.world(), scenario.start(), frames);
            report.record(scenario, mode.label, frames, results);
          }
        }
      }
    }
    report.write(new File(System.getProperty("intave.noweb.reports", "build/reports/noweb")));
  }
}

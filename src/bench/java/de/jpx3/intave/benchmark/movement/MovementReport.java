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
import de.jpx3.intave.benchmark.movement.MovementProbe.Frame;
import de.jpx3.intave.benchmark.movement.MovementProbe.Observation;
import de.jpx3.intave.resource.Resources;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;

final class MovementReport {
  private final StringBuilder summary = new StringBuilder(
    "scenario,mode,ticks,positionPackets,webTicks,deltaY,deltaZ,peakError,peakPhysicsVL,peakPhysicsOffset,reports,firstReport,correction\n");
  private final StringBuilder ticks = new StringBuilder(
    "scenario,mode,tick,clientY,clientZ,clientGround,sprint,sneak,packet,serverWeb,serverGround,"
      + "receivedX,receivedY,receivedZ,predictedX,predictedY,predictedZ,error,physicsVL,physicsOffset,reports,correction,"
      + "setbackX,setbackY,setbackZ\n");

  void record(Scenario scenario, String mode, List<Frame> frames, List<Observation> observations) {
    var start = scenario.start().position();
    var last = observations.getLast();
    var end = frames.get(last.tick() - 1).position();
    int positions = 0;
    int webTicks = 0;
    double peakVL = 0;
    double peakOffset = 0;
    Double peakError = null;
    Integer firstReport = null;
    int reports = 0;
    for (var observation : observations) {
      var frame = frames.get(observation.tick() - 1);
      if (observation.positionSent()) {
        positions++;
      }
      if (observation.web()) {
        webTicks++;
      }
      if (observation.error() != null && (peakError == null || observation.error() > peakError)) {
        peakError = observation.error();
      }
      peakVL = Math.max(peakVL, observation.physicsVL());
      peakOffset = Math.max(peakOffset, observation.physicsOffset());
      if (observation.reports() > 0 && firstReport == null) {
        firstReport = observation.tick();
      }
      reports += observation.reports();
      String packet = observation.positionSent() ? "position" : observation.simulatedPosition() ? "inferred" : "ground";
      var setback = observation.setback();
      row(ticks, scenario, mode, observation.tick(), frame.position().getY(), frame.position().getZ(),
        frame.grounded(), frame.sprinting(), frame.sneaking(), packet, observation.web(), observation.ground(),
        observation.receivedX(), observation.receivedY(), observation.receivedZ(),
        observation.predictedX(), observation.predictedY(), observation.predictedZ(),
        observation.error(), observation.physicsVL(), observation.physicsOffset(), observation.reports(), observation.correction(),
        setback == null ? null : setback.motionX(), setback == null ? null : setback.motionY(), setback == null ? null : setback.motionZ());
    }
    Integer correction = last.correction() ? last.tick() : null;
    row(summary, scenario, mode, last.tick(), positions, webTicks, end.getY() - start.getY(), end.getZ() - start.getZ(),
      peakError, peakVL, peakOffset, reports, firstReport, correction);
    System.out.printf(Locale.ROOT, "%-17s %-17s %5d %7.2f %8d %11s%n",
      scenario, mode, last.tick(), peakVL, reports, correction == null ? "-" : correction);
  }

  private static void row(StringBuilder output, Object... fields) {
    var line = new StringJoiner(",");
    for (var value : fields) {
      line.add(value == null ? "" : value.toString());
    }
    output.append(line).append('\n');
  }

  void write(File directory) {
    var template = Resources.resourceFromJar("noweb.html").readAsString();
    var html = template.replace("{{summary}}", summary).replace("{{ticks}}", ticks);
    Resources.resourceFromFile(new File(directory, "summary.csv")).write(summary.toString());
    Resources.resourceFromFile(new File(directory, "ticks.csv")).write(ticks.toString());
    var index = new File(directory, "index.html");
    Resources.resourceFromFile(index).write(html);
    System.out.println("Results in " + index.toURI());
  }
}

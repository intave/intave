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

package de.jpx3.intave.version;

import de.jpx3.intave.resource.BulkLineCollector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collector;

final class ProtocolVersionRangesCompiler {
  private static final Pattern MAPPING = Pattern.compile("(?:(release|up to) )?(-?\\d+) is (.+)");
  private static final Pattern RELEASE_NAME = Pattern.compile("\\d+\\.\\d+(?:\\.\\d+)?");

  public static ProtocolVersionRanges apply(List<String> lines) {
    int lastEnd = Integer.MIN_VALUE;
    List<ProtocolVersionRange> ranges = new ArrayList<>();
    Map<MinecraftVersion, Integer> releases = new HashMap<>();
    for (String rawLine : lines) {
      String line = rawLine.trim();
      if (line.isEmpty() || line.startsWith("#")) {
        continue;
      }
      Matcher mapping = MAPPING.matcher(line);
      if (!mapping.matches()) {
        throw new IllegalArgumentException("Invalid protocol mapping: " + line);
      }
      String kind = mapping.group(1);
      int protocol = Integer.parseInt(mapping.group(2));
      String display = mapping.group(3);
      if ("release".equals(kind)) {
        if (protocol <= 0) {
          throw new IllegalArgumentException("Invalid release protocol: " + line);
        }
        String[] names = display.split(",", -1);
        for (String name : names) {
          String release = name.trim();
          if (!RELEASE_NAME.matcher(release).matches()) {
            throw new IllegalArgumentException("Invalid release name: " + name);
          }
          Integer previous = releases.put(new MinecraftVersion(release), protocol);
          if (previous != null && previous != protocol) {
            throw new IllegalArgumentException("Conflicting release mapping: " + name);
          }
        }
        // Older service files append their release list after all display ranges.
        if (protocol <= lastEnd) {
          continue;
        }
        display = names[0].trim();
      } else if (protocol <= lastEnd) {
        throw new IllegalArgumentException("Out-of-order protocol mapping: " + line);
      }
      int from = kind == null ? protocol : lastEnd + 1;
      ranges.add(new ProtocolVersionRange(from, protocol, display));
      lastEnd = protocol;
    }
    return new ProtocolVersionRanges(ranges, releases);
  }

  private static final Collector<String, ?, ProtocolVersionRanges> RESOURCE_COLLECTOR = BulkLineCollector.withFinisher(ProtocolVersionRangesCompiler::apply);

  public static Collector<String, ?, ProtocolVersionRanges> resourceCollector() {
    return RESOURCE_COLLECTOR;
  }
}

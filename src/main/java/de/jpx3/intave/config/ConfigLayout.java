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

import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Only applied to generated files. Use YAML source positions so list items and multiline values stay intact. */
final class ConfigLayout {
  private ConfigLayout() {
  }

  static String render(ConfigSection settings) {
    String yaml = settings.toYaml();
    MappingNode root = (MappingNode) new Yaml().compose(new StringReader(yaml));
    List<String> lines = new ArrayList<>(Arrays.asList(yaml.split("\n", -1)));
    spaceSettings(root, lines);
    String formatted = String.join("\n", lines);
    if (!settings.equals(ConfigSection.parse(formatted))) {
      throw new IllegalStateException("Formatting changed the generated configuration");
    }
    return formatted;
  }

  private static void spaceSettings(MappingNode section, List<String> lines) {
    // Work backwards so edits never shift the source positions of the remaining entries.
    List<NodeTuple> entries = section.getValue();
    for (int i = entries.size() - 1; i >= 0; i--) {
      NodeTuple entry = entries.get(i);
      ScalarNode key = (ScalarNode) entry.getKeyNode();
      Node value = entry.getValueNode();
      if (value instanceof MappingNode) {
        spaceSettings((MappingNode) value, lines);
      } else if (value instanceof ScalarNode) {
        unwrapString((ScalarNode) value, lines);
      }
      // Keep consecutive violation levels and command reroutes together.
      if (i == 0 || !Character.isLetter(key.getValue().charAt(0))) {
        continue;
      }
      int line = key.getStartMark().getLine();
      int indent = key.getStartMark().getColumn();
      while (line > 0 && lines.get(line - 1).indexOf('#') == indent) {
        line--;
      }
      if (line > 0 && !lines.get(line - 1).trim().isEmpty()) {
        lines.add(line, "");
      }
    }
  }

  private static void unwrapString(ScalarNode value, List<String> lines) {
    int start = value.getStartMark().getLine();
    int end = value.getEndMark().getLine();
    if (start == end || value.getValue().contains("\n")) {
      return;
    }
    String first = lines.get(start);
    int column = first.offsetByCodePoints(0, value.getStartMark().getColumn());
    if (first.charAt(column) != '\'') {
      return;
    }
    String last = lines.get(end);
    int closing = last.offsetByCodePoints(0, value.getEndMark().getColumn());
    String quoted = "'" + value.getValue().replace("'", "''") + "'";
    lines.set(start, first.substring(0, column) + quoted + last.substring(closing));
    lines.subList(start + 1, end + 1).clear();
  }
}

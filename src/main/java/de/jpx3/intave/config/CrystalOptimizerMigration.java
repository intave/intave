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
import org.yaml.snakeyaml.nodes.Tag;

import java.io.StringReader;

final class CrystalOptimizerMigration {
  private static final String KEY = "crystal-optimizers";
  private static final String OPTIONS = "# Crystal optimizers can be set to ALLOW, DETECT or DETECT_AND_BLOCK.";

  private CrystalOptimizerMigration() {
  }

  static boolean applyDefault(ConfigSection settings) {
    if (settings.contains(KEY)) {
      return false;
    }
    // The old switches controlled opt-outs only. Protocol detection was always active.
    boolean block = settings.getBoolean("disable-crystal-optimizers",
      settings.getBoolean("disable-marlows-crystal-optimizer", true) && settings.getBoolean("disable-fast-crystal", true));
    settings.set(KEY, (block ? CrystalOptimizerMode.DETECT_AND_BLOCK : CrystalOptimizerMode.DETECT).name());
    return true;
  }

  static String upgrade(String source, ConfigSection config, ConfigSelection selection) {
    boolean simple = selection == ConfigSelection.SIMPLE;
    ConfigSection settings = simple ? config : config.section("compatibility");
    if (settings == null) {
      if (config.contains("compatibility")) {
        return source;
      }
      settings = config.createSection("compatibility");
    }
    if (source.isEmpty() || !applyDefault(settings)) {
      return source;
    }
    return insert(source, simple, KEY + ": " + settings.getString(KEY));
  }

  private static String insert(String source, boolean simple, String entry) {
    Node root = new Yaml().compose(new StringReader(source));
    NodeTuple compatibility = simple ? null : find(root, "compatibility");
    Node section = compatibility == null ? root : compatibility.getValueNode();
    boolean addSection = !simple && compatibility == null;
    // A key with a null value can still have an owner's comment.
    if (!addSection && find(section, KEY) != null) {
      return source;
    }

    String newline = source.contains("\r\n") ? "\r\n" : "\n";
    String indent = "  ";
    if (section instanceof MappingNode) {
      int start = source.offsetByCodePoints(0, section.getStartMark().getIndex());
      if (source.charAt(start) == '{') {
        String inline = addSection ? "compatibility: {" + entry + "}" : entry;
        String separator = ((MappingNode) section).getValue().isEmpty() ? "" : ", ";
        return source.substring(0, start + 1) + inline + separator + source.substring(start + 1);
      }
      if (compatibility != null) {
        indent = source.substring(source.lastIndexOf('\n', start) + 1, start);
      }
    } else if (section != null && !Tag.NULL.equals(section.getTag())) {
      return source;
    }

    if (compatibility == null) {
      int end = root == null ? source.length() : source.offsetByCodePoints(0, root.getEndMark().getIndex());
      String block = simple ? OPTIONS + newline + entry : "compatibility:" + newline + "  " + OPTIONS + newline + "  " + entry;
      return source.substring(0, end) + newline + block + newline + source.substring(end);
    }

    int header = source.offsetByCodePoints(0, compatibility.getKeyNode().getEndMark().getIndex());
    int nextLine = source.indexOf('\n', header);
    String block = indent + OPTIONS + newline + indent + entry + newline;
    if (nextLine == -1) {
      return source + newline + block;
    }
    return source.substring(0, nextLine + 1) + block + source.substring(nextLine + 1);
  }

  private static NodeTuple find(Node node, String name) {
    if (node instanceof MappingNode) {
      for (NodeTuple pair : ((MappingNode) node).getValue()) {
        Node key = pair.getKeyNode();
        if (key instanceof ScalarNode && name.equals(((ScalarNode) key).getValue())) {
          return pair;
        }
      }
    }
    return null;
  }
}

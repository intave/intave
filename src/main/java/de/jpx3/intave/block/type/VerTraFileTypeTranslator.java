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

package de.jpx3.intave.block.type;

import de.jpx3.intave.access.IntaveResourceCompilationException;
import de.jpx3.intave.resource.BulkLineCollector;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collector;

final class VerTraFileTypeTranslator {
  private static final Pattern SELECTOR = Pattern.compile("from ([0-9]+) down to ([0-9]+) interpret", Pattern.CASE_INSENSITIVE);
  private static final Pattern MAPPING = Pattern.compile("  ([A-Z0-9_]+(?:\\|[A-Z0-9_]+)*) as ([A-Z0-9_]+(?:\\|[A-Z0-9_]+)*)");

  public static Collector<String, ?, TypeTranslations> lineCollector() {
    return BulkLineCollector.withFinisher(VerTraFileTypeTranslator::apply);
  }

  static TypeTranslations apply(List<String> lines) {
    List<TypeTranslation> translations = new ArrayList<>();
    TypeTranslation step = null;
    for (String line : lines) {
      if (line.isEmpty() || line.startsWith("#")) {
        continue;
      }
      Matcher selector = SELECTOR.matcher(line);
      if (selector.matches()) {
        try {
          int from = Integer.parseInt(selector.group(1));
          int to = Integer.parseInt(selector.group(2));
          if (from <= to) {
            throw new IntaveResourceCompilationException("Expected descending protocols in " + line);
          }
          step = new TypeTranslation(from, to);
          translations.add(step);
        } catch (NumberFormatException exception) {
          throw new IntaveResourceCompilationException("Invalid protocol in " + line, exception);
        }
        continue;
      }
      Matcher mapping = MAPPING.matcher(line);
      if (step == null || !mapping.matches()) {
        throw new IntaveResourceCompilationException("Invalid block mapping or missing protocol selector: " + line);
      }
      Material from = searchMaterial(mapping.group(1));
      Material to = searchMaterial(mapping.group(2));
      // Older servers only expose a subset of the materials in the bundled table.
      if (from != null && to != null) {
        step.add(from, to);
      }
    }
    return new TypeTranslations(translations);
  }

  private static Material searchMaterial(String names) {
    for (String name : names.split("\\|")) {
      Material material = Material.getMaterial(name);
      if (material != null) {
        return material;
      }
    }
    return null;
  }
}

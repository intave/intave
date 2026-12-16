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

import org.bukkit.Material;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

final class TypeTranslations {
  private final List<TypeTranslation> steps;

  TypeTranslations(List<TypeTranslation> steps) {
    this.steps = new ArrayList<>(steps);
    // Resolve older boundaries first so a replacement already has its final client material.
    this.steps.sort(Comparator.comparingInt(TypeTranslation::fromProtocol));
  }

  Map<Material, Material> specifiedTo(int serverProtocol, int clientProtocol) {
    if (clientProtocol < 47 || clientProtocol >= serverProtocol) {
      return Collections.emptyMap();
    }
    Map<Material, Material> resolved = new EnumMap<>(Material.class);
    for (TypeTranslation step : steps) {
      step.apply(serverProtocol, clientProtocol, resolved);
    }
    return resolved;
  }
}

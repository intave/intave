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

import java.util.HashMap;
import java.util.Map;

/** The material replacements at one backwards protocol boundary. */
final class TypeTranslation {
  private final int fromProtocol;
  private final int toProtocol;
  private final Map<Material, Material> replacements = new HashMap<>();

  TypeTranslation(int fromProtocol, int toProtocol) {
    this.fromProtocol = fromProtocol;
    this.toProtocol = toProtocol;
  }

  int fromProtocol() {
    return fromProtocol;
  }

  void add(Material from, Material to) {
    replacements.put(from, to);
  }

  void apply(int serverProtocol, int clientProtocol, Map<Material, Material> resolved) {
    if (serverProtocol >= fromProtocol && clientProtocol <= toProtocol) {
      replacements.forEach((from, to) -> resolved.put(from, resolved.getOrDefault(to, to)));
    }
  }
}

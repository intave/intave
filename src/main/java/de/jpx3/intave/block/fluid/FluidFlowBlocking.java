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

package de.jpx3.intave.block.fluid;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.version.ProtocolVersions;

import java.util.EnumSet;
import java.util.Set;

final class FluidFlowBlocking {
  private static final Set<Material> BLOCKS_26_3 = load("26.3");
  private static final Set<Material> BLOCKS_26_4 = load("26.4");

  private static Set<Material> load(String version) {
    Set<Material> blocks = EnumSet.noneOf(Material.class);
    String json = Resources.resourceFromJarOrBuild("registry/blocks_fluid_flow/" + version + ".json").readAsString();
    for (JsonElement entry : new JsonParser().parse(json).getAsJsonArray()) {
      Material material = Material.getMaterial(entry.getAsString().toUpperCase(java.util.Locale.ROOT));
      if (material != null) blocks.add(material);
    }
    return blocks;
  }

  static boolean contains(Material material, int protocol) {
    return (protocol >= ProtocolVersions.VER_26_4 ? BLOCKS_26_4 : BLOCKS_26_3).contains(material);
  }
}

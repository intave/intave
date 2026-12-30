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

package de.jpx3.intave.klass.locate;

import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.version.MinecraftVersion;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class LocateFileCompilerTest {
  private final Locations locations = Resources.resourceFromJar("locate").collectLines(LocateFileCompiler.resourceCollector());

  @Test
  void bundledResourceMapsDamageCooldownOnModernServers() {
    FieldLocations cooldown = locations.fieldLocations()
      .filterByClassKey("EntityLiving")
      .filterByFieldKey("maxNoDamageTicks");
    for (String version : List.of("1.21", "26.1.1", "26.2", "26.3", "26.4", "26.4.1")) {
      MinecraftVersion server = new MinecraftVersion(version);
      assertEquals(List.of("invulnerableDuration"), cooldown.stream()
        .filter(field -> field.matchesVersion(server))
        .map(FieldLocation::targetName).toList(), version);
    }
  }

  @Test
  void bundledResourceRemapsTeleportFlagUnpackingOnlyOnOlderServers() {
    List<MethodLocation> mappings = locations.methodLocations()
      .filterByClassKey("PacketPlayOutPosition$EnumPlayerTeleportFlags")
      .filterByMethodKey("unpack(I)Ljava/util/Set;")
      .stream().toList();
    assertEquals(1, mappings.size());
    MethodLocation mapping = mappings.getFirst();
    assertEquals("a(I)Ljava/util/Set;", mapping.target());
    assertTrue(mapping.matchesVersion(new MinecraftVersion("1.8")));
    assertTrue(mapping.matchesVersion(new MinecraftVersion("1.21.11")));
    assertFalse(mapping.matchesVersion(new MinecraftVersion("26.1.1")));
  }
}

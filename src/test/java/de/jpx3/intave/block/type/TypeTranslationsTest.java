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
import de.jpx3.intave.block.Block;
import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.resource.Resources;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class TypeTranslationsTest {
  private static final TypeTranslations MAPPINGS = Resources.resourceFromJarOrBuild("bbm.mapping")
    .collectLines(VerTraFileTypeTranslator.lineCollector());

  @Test
  void appliesOnlyCrossedBoundaries() {
    assertTrue(MAPPINGS.specifiedTo(778, 778).isEmpty());
    assertTrue(MAPPINGS.specifiedTo(754, 755).isEmpty());
    assertTrue(MAPPINGS.specifiedTo(778, -1).isEmpty());
    assertTrue(MAPPINGS.specifiedTo(-1, 47).isEmpty());
    assertFalse(MAPPINGS.specifiedTo(754, 47).containsKey(Material.POWDER_SNOW));
    assertFalse(MAPPINGS.specifiedTo(777, 755).containsKey(Material.POWDER_SNOW));
    assertEquals(Material.SNOW_BLOCK, MAPPINGS.specifiedTo(755, 754).get(Material.POWDER_SNOW));
    assertEquals(Material.WATER, MAPPINGS.specifiedTo(393, 340).get(Material.BUBBLE_COLUMN));
    assertEquals(Material.PURPLE_WOOL, MAPPINGS.specifiedTo(107, 47).get(Material.CHORUS_PLANT));
    assertEquals(Material.GRASS_BLOCK, MAPPINGS.specifiedTo(777, 47).get(Material.DIRT_PATH));
  }

  @Test
  void resolvesChainsToTheLastMaterialSupportedByTheClient() {
    assertEquals(Material.BARREL, MAPPINGS.specifiedTo(573, 498).get(Material.BEEHIVE));
    assertEquals(Material.DISPENSER, MAPPINGS.specifiedTo(573, 404).get(Material.BEEHIVE));
    assertEquals(Material.YELLOW_SHULKER_BOX, MAPPINGS.specifiedTo(777, 315).get(Material.BEE_NEST));
    assertEquals(Material.DROPPER, MAPPINGS.specifiedTo(777, 210).get(Material.BEE_NEST));
    assertEquals(Material.OAK_SIGN, MAPPINGS.specifiedTo(777, 404).get(Material.PALE_OAK_HANGING_SIGN));
    assertEquals(Material.PURPLE_WOOL, MAPPINGS.specifiedTo(777, 47).get(Material.DRIED_GHAST));
  }

  @Test
  void rejectsDottedVersionsAndInvalidSections() {
    for (String line : List.of("from 1.9 down to 1.8 interpret", "from 47 down to 107 interpret", "  STONE as AIR")) {
      assertThrows(IntaveResourceCompilationException.class, () -> VerTraFileTypeTranslator.apply(List.of(line)));
    }
  }

  @Test
  void resolvesAliasesAndChainsRegardlessOfFileOrder() {
    TypeTranslations mappings = VerTraFileTypeTranslator.apply(List.of(
      "from 573 down to 498 interpret", "  BEEHIVE as BARREL",
      "from 477 down to 404 interpret", "  BARREL as UNKNOWN_MATERIAL|DISPENSER"
    ));
    assertEquals(Material.DISPENSER, mappings.specifiedTo(573, 404).get(Material.BEEHIVE));
  }

  @Test
  void everyModernBlockAdditionHasAReplacementInThePreviousRegistry() {
    Set<String> previous = blockNames(393);
    int client = 393;
    for (int server : Blocks.supportedProtocolVersions().stream().filter(p -> p > 393).sorted().toList()) {
      Set<String> current = blockNames(server);
      var replacements = MAPPINGS.specifiedTo(server, client);
      for (String name : current) {
        Material source = Material.getMaterial(name);
        // The bundled registries can be newer than the Bukkit test API.
        if (source == null || previous.contains(name)) {
          continue;
        }
        Material target = replacements.get(source);
        assertNotNull(target, server + " missing " + name);
        assertTrue(previous.contains(target.name()), server + " " + source + " -> " + target);
      }
      client = server;
      previous = current;
    }
  }

  private static Set<String> blockNames(int protocol) {
    Set<String> names = new HashSet<>();
    BlockRegistry registry = Blocks.forProtocol(protocol);
    for (int id = 0; ; id++) {
      Block block = registry.blockById(id);
      if (block == null) {
        break;
      }
      names.add(block.material().name());
    }
    return names;
  }
}

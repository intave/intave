/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.block.state;

import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.world.PalettedContainer;
import de.jpx3.intave.world.PalettedContainerType;
import de.jpx3.intave.world.PacketTerrain;
import de.jpx3.intave.world.section.PalettedSection;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

final class BlockStateMaterialTests {
  @TestFactory
  Stream<DynamicTest> resolvesDiamondBlock() {
    return PacketTerrain.forEachVersion(protocol -> {
      BlockRegistry registry = Blocks.forProtocol(protocol);
      int id = registry.defaultStateId(Material.DIAMOND_BLOCK);
      assertEquals(Material.DIAMOND_BLOCK, registry.stateById(id).material());
    });
  }

  @TestFactory
  Stream<DynamicTest> resolvesWireStates() {
    return PacketTerrain.forEachVersion(protocol -> {
      BlockRegistry registry = Blocks.forProtocol(protocol);
      for (int id = registry.stateIdAtOrAfter(0); id >= 0; id = registry.stateIdAtOrAfter(id + 1)) {
        BlockState state = registry.stateById(id);
        assertSame(registry.blockForState(state.material()), state.block());
        assertSame(state, registry.stateById(registry.stateId(state)));
      }
    });
  }

  @TestFactory
  Stream<DynamicTest> resolvesStairStatesFromThePacketPalette() {
    return PacketTerrain.forEachVersion(protocol -> {
      BlockRegistry registry = Blocks.forProtocol(protocol);
      int[] states = new int[4096];
      int count = 0;
      for (int id = registry.stateIdAtOrAfter(0); id >= 0; id = registry.stateIdAtOrAfter(id + 1)) {
        if (registry.stateById(id).material() == Material.OAK_STAIRS) {
          states[count++] = id;
        }
      }
      assertTrue(count >= 8);
      PalettedSection section = new PalettedSection(registry, PalettedContainer.withoutPalette(PalettedContainerType.BLOCK_STATES, 16, states));
      for (int i = 0; i < count; i++) {
        assertSame(registry.stateById(states[i]), section.stateAt(i & 15, i >> 8, i >> 4 & 15));
      }
    });
  }
}

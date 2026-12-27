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

package de.jpx3.intave.block.mining;

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.item.ItemComponentPatch;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.share.MinecraftKey;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

final class MiningSpeedTest {
  @Test
  void vanillaDefaultsDistinguishMiningSpeedFromHarvestTierAcrossVersions() {
    for (int protocol : Blocks.supportedProtocolVersions()) {
      MiningBlock stone = MiningBlock.get(protocol, "stone");
      assertEquals(1.5f, stone.hardness, "protocol " + protocol);
      assertTrue(stone.requiresTool);
      assertEquals(1, stone.tool(protocol, "stone", null).speed);
      assertEquals(8, stone.tool(protocol, "stone", item("diamond_pickaxe", protocol)).speed);
      MiningBlock obsidian = MiningBlock.get(protocol, "obsidian");
      MiningBlock.Tool gold = obsidian.tool(protocol, "obsidian", item("golden_pickaxe", protocol));
      assertEquals(12, gold.speed, "protocol " + protocol);
      assertFalse(gold.correct, "protocol " + protocol);
      assertTrue(obsidian.tool(protocol, "obsidian", item("diamond_pickaxe", protocol)).correct);
      assertFalse(MiningBlock.get(protocol, "dirt").requiresTool);
    }
    assertNull(MiningBlock.get(47, "deepslate"));
  }

  @Test
  void protocolChangesPreserveOlderBlocksAndRemoveRetiredNames() {
    assertNotNull(MiningBlock.get(340, "melon_block"));
    assertNull(MiningBlock.get(393, "melon_block"));
    assertEquals(1f, MiningBlock.get(393, "melon").hardness);
    assertEquals(0.5f, MiningBlock.get(578, "piston").hardness);
    assertEquals(1.5f, MiningBlock.get(735, "piston").hardness);
  }

  @Test
  void fatigueAndEfficiencyUseTheClientFormula() {
    float base = (8f + 26f) * 1.4f * 2f * 0.2f / 5f / 1.5f / 30f;
    assertEquals(base, MiningSpeed.damage(777, 1.5f, true, 8, 26, 2, 0, 2, 0.2f, false), 1e-6f);
    assertEquals(0.0027f / 100, MiningSpeed.damage(776, 1, false, 1, 26, 0, 3, 1, 1, true), 1e-8f);
    assertEquals(0.027f / 100, MiningSpeed.damage(777, 1, false, 1, 26, 0, 3, 1, 1, true), 1e-8f);
    assertEquals(0, MiningSpeed.damage(777, -1, true, 8, 0, 0, 0, 1, 1, true));
  }

  @Test
  void patchedToolResolvesTheFirstMatchingSpeedAndDropRulesIndependently() {
    int protocol = 777;
    var stone = MiningBlock.get(protocol, "stone");
    int id = Blocks.forProtocol(protocol).blockId(Material.STONE);
    var blocks = ItemComponentValue.fields(Map.of("ids", ItemComponentValue.list(List.of(ItemComponentValue.of(id)))));
    var rules = ItemComponentValue.list(List.of(
      ItemComponentValue.fields(Map.of("blocks", blocks, "correct_for_drops", ItemComponentValue.of(false))),
      ItemComponentValue.fields(Map.of("blocks", blocks, "speed", ItemComponentValue.of(3f), "correct_for_drops", ItemComponentValue.of(true))),
      ItemComponentValue.fields(Map.of("blocks", blocks, "speed", ItemComponentValue.of(15f)))
    ));
    var stack = item("diamond_pickaxe", protocol);
    var key = MinecraftKey.withDefaultNamespace("tool");
    stack.setComponents(ItemComponentPatch.EMPTY.with(key, ItemComponentValue.fields(Map.of(
      "rules", rules, "default_mining_speed", ItemComponentValue.of(2f)))));
    assertEquals(3f, stone.tool(protocol, "stone", stack).speed);
    assertFalse(stone.tool(protocol, "stone", stack).correct);
    assertEquals(2f, MiningBlock.get(protocol, "dirt").tool(protocol, "dirt", stack).speed);
    stack.setComponents(ItemComponentPatch.EMPTY.without(key));
    assertEquals(1f, stone.tool(protocol, "stone", stack).speed);
    assertFalse(stone.tool(protocol, "stone", stack).correct);
  }

  private static ItemStack item(String name, int protocol) {
    return new ItemStack(MinecraftKey.withDefaultNamespace(name), 1, protocol);
  }
}

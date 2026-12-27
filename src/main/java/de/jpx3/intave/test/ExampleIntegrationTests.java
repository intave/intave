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

package de.jpx3.intave.test;

import de.jpx3.intave.block.type.BlockTypeAccess;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

public final class ExampleIntegrationTests extends IntegrationTests {
  private Block targetBlock;
  private Material priorMaterial;

  public ExampleIntegrationTests() {
    super("EX");
  }

  @Before
  public void setup() {
    World world = Bukkit.getWorlds().get(0);
    targetBlock = world.getBlockAt(0, 0, 0);
    priorMaterial = targetBlock.getType();
  }

  @Test(
    testCode = "MAT_CMP",
    severity = Severity.ERROR
  )
  public void test() {
    targetBlock.setType(Material.DIAMOND_BLOCK);
    Material resolvedType = BlockTypeAccess.typeAccess(targetBlock);
    assertEquals(Material.DIAMOND_BLOCK, resolvedType);
  }

  @Test(
    testCode = "MAT2_CMP",
    severity = Severity.ERROR
  )
  public void test2() {
    targetBlock.setType(Material.DIAMOND_BLOCK);
    Material resolvedType = BlockTypeAccess.typeAccess(targetBlock);
    assertEquals(Material.DIAMOND_BLOCK, resolvedType);
  }

  @After
  public void teardown() {
    targetBlock.setType(priorMaterial);
  }
}

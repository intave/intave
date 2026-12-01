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

package de.jpx3.intave.check.combat;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckConfiguration;
import de.jpx3.intave.check.combat.heuristics.HeuristicsClassicType;
import de.jpx3.intave.check.combat.heuristics.combatpatterns.AttackRequiredHeuristic;
import de.jpx3.intave.check.combat.heuristics.combatpatterns.PreAttackHeuristic;
import de.jpx3.intave.check.combat.heuristics.combatpatterns.accuracy.AccuracyHitboxCornerHeuristic;
import de.jpx3.intave.check.combat.heuristics.combatpatterns.accuracy.AccuracyLongTermHeuristic;
import de.jpx3.intave.check.combat.heuristics.combatpatterns.rotation.*;
import de.jpx3.intave.check.combat.heuristics.inventory.PacketInventoryHeuristic;
import de.jpx3.intave.check.combat.heuristics.other.*;
import de.jpx3.intave.check.combat.heuristics.testing.TestingHeuristic;

import java.util.HashMap;
import java.util.Map;

public final class Heuristics extends Check {
  private final Map<HeuristicsClassicType, Integer> classicViolationLevelMap = new HashMap<>();

  public Heuristics(IntavePlugin plugin) {
    super("Heuristics", "heuristics");
    this.loadClassicConfiguration();
    this.setupClassicHeuristics();
  }

  private void setupClassicHeuristics() {
    // for testing
    appendCheckPart(new TestingHeuristic(this));

    appendCheckPart(new RotationStandardDeviationHeuristic(this));
    appendCheckPart(new RotationSnapHeuristic(this));
    appendCheckPart(new AccuracyLongTermHeuristic(this));
    appendCheckPart(new RotationAccuracyYawHeuristic(this));
    appendCheckPart(new RotationExactHeuristic(this));
    appendCheckPart(new AccuracyHitboxCornerHeuristic(this));
    appendCheckPart(new RotationSensitivityHeuristic(this));
    appendCheckPart(new RotationModuloResetHeuristic(this));
    appendCheckPart(new PreAttackHeuristic(this));

    appendCheckPart(new AttackRequiredHeuristic(this));
    appendCheckPart(new ToolSwitchHeuristic(this));

    appendCheckPart(new PacketOrderSwingHeuristic(this));
    appendCheckPart(new PacketPlayerActionToggleHeuristic(this));
    appendCheckPart(new PacketInventoryHeuristic(this));
    appendCheckPart(new BlockingHeuristic(this));
    appendCheckPart(new NoSwingHeuristic(this));
    appendCheckPart(new CivbreakHeuristic(this));
  }

  private void loadClassicConfiguration() {
    CheckConfiguration.CheckSettings settings = configuration().settings();
    for (HeuristicsClassicType classType : HeuristicsClassicType.values()) {
      int violationLevelIncrease = settings.intBy(classType.configurationName());
      classicViolationLevelMap.put(classType, violationLevelIncrease);
    }
  }

  public Map<HeuristicsClassicType, Integer> classicViolationLevelMap() {
    return classicViolationLevelMap;
  }
}

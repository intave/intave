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

package de.jpx3.intave.check.interaction;

import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.interaction.inventory.*;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.user.UserRepository;

public final class Inventory extends Check {
  public static final double MAX_VL_DECREMENT_PER_SECOND = 1;
  private final boolean highToleranceMode;
  private final CheckViolationLevelDecrementer decrementer;

  public Inventory() {
    super("Inventory", "inventory");
    decrementer = new CheckViolationLevelDecrementer(this, MAX_VL_DECREMENT_PER_SECOND);
    this.highToleranceMode = configuration().settings().boolBy("high-tolerance", true);
    this.startDecrementTask();
    this.setupCheckParts();
  }

  private void startDecrementTask() {
    Tasks.periodicNamed(
      "Inventory.decrement",
      () -> UserRepository.applyOnOnlineUsers(user -> decrementer.decrement(user, 0.05)),
      40, 40
    ).startAsync();
  }

  private void setupCheckParts() {
    appendCheckPart(new OnMoveCheck(this));
    appendCheckPart(new NotOpenCheck(this));
    appendCheckPart(new DelayAnalyzer(this, highToleranceMode));
    appendCheckPart(new RegrDelayAnalyzer(this));
    appendCheckPart(new PacketDelayAnalyzer(this));
    appendCheckPart(new AutoTotem(this));
  }
}

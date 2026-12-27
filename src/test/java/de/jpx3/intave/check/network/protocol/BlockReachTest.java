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

package de.jpx3.intave.check.network.protocol;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.List;

import static de.jpx3.intave.check.network.protocol.LegacyBlockScenarios.block;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static org.junit.jupiter.api.Assertions.*;

final class BlockReachTest {
  @TestFactory
  List<DynamicTest> movementUncertainty() {
    return List.of(
      block("A known position allows exactly 4.5 blocks", c -> assertTrue(c.clickAfterMovement(4.5, POSITION))),
      block("A known position adds no allowance", c -> assertFalse(c.clickAfterMovement(4.501, POSITION))),
      block("Ground-only movement allows the full 0.03 blocks", c -> assertTrue(c.clickAfterMovement(4.53, FLYING))),
      block("Look-only movement allows the full 0.03 blocks", c -> assertTrue(c.clickAfterMovement(4.53, LOOK))),
      block("One omission cannot exceed 0.03 blocks", c -> assertFalse(c.clickAfterMovement(4.531, FLYING))),
      block("Mixed omissions keep the full allowance", c -> assertTrue(c.clickAfterMovement(4.53, FLYING, LOOK, FLYING))),
      block("Mixed omissions cannot stack allowances", c -> assertFalse(c.clickAfterMovement(4.531, FLYING, LOOK, FLYING))),
      block("Position resets uncertainty", c -> assertFalse(c.clickAfterMovement(4.501, LOOK, POSITION))),
      block("Position and look reset uncertainty", c -> assertFalse(c.clickAfterMovement(4.501, FLYING, POSITION_LOOK))),
      block("A new omission restores uncertainty", c -> assertTrue(c.clickAfterMovement(4.53, FLYING, POSITION, LOOK)))
    );
  }

  @TestFactory
  List<DynamicTest> delayedRotationUsesThePositionKnownAtClickTime() {
    return List.of(
      block("A later positionless movement cannot extend reach", c -> assertFalse(c.heldClickReplayed(4.52, LOOK, POSITION))),
      block("A later position cannot remove earlier uncertainty", c -> assertTrue(c.heldClickReplayed(4.53, POSITION_LOOK, FLYING))),
      block("Repeated positionless movements share one allowance", c -> assertFalse(c.heldClickReplayed(4.531, LOOK, FLYING, LOOK)))
    );
  }
}

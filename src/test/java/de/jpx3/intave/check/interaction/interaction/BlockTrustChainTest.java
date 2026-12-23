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

package de.jpx3.intave.check.interaction.interaction;

import de.jpx3.intave.share.BlockPosition;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.check.interaction.interaction.BlockTrustChain.MAXIMUM_CHAIN_AGE;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BlockTrustChainTest {
  private static final BlockPosition BASE = new BlockPosition(2, 64, 1);
  private static final BlockPosition ANCHOR = BASE.up();
  private static final BlockPosition TARGET = ANCHOR.up();

  private final BlockTrustChain chain = new BlockTrustChain();

  @Test
  void firstPlacementAgainstAnExpiredAnchorSucceedsWithoutPlacingElsewhere() {
    assertTrue(chain.tryAction(ANCHOR, BASE, 0));
    assertTrue(chain.tryAction(TARGET, ANCHOR, MAXIMUM_CHAIN_AGE + 1));
  }

  @Test
  void cancelledAnchorBlocksRetriesUntilTheExpiryBoundary() {
    assertTrue(chain.tryAction(ANCHOR, BASE, 0));
    assertTrue(chain.collapseState(ANCHOR, false));
    assertFalse(chain.tryAction(TARGET, ANCHOR, MAXIMUM_CHAIN_AGE - 1));
    assertTrue(chain.tryAction(TARGET, ANCHOR, MAXIMUM_CHAIN_AGE));
  }

  @Test
  void expiringTheQueueHeadPreservesANewerPlacementAtTheSamePosition() {
    assertTrue(chain.tryAction(ANCHOR, BASE, 0));
    assertTrue(chain.tryAction(ANCHOR, BASE, 100));
    assertTrue(chain.tryAction(TARGET, ANCHOR, MAXIMUM_CHAIN_AGE));
    assertTrue(chain.collapseState(ANCHOR, false));
    assertFalse(chain.tryAction(TARGET.up(), TARGET, MAXIMUM_CHAIN_AGE + 1));
  }
}

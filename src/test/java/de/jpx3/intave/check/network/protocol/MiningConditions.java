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

enum MiningConditions {
  GROUNDED(true, false, 6),
  AIRBORNE(false, false, 29),
  FATIGUED(true, true, 19),
  AIRBORNE_FATIGUED(false, true, 94);

  final boolean grounded;
  final boolean fatigued;
  final int normalTicks;

  MiningConditions(boolean grounded, boolean fatigued, int normalTicks) {
    this.grounded = grounded;
    this.fatigued = fatigued;
    this.normalTicks = normalTicks;
  }
}

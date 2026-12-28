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

package de.jpx3.intave.module;

public enum BootSegment {
  @Deprecated
  STAGE_1, // IntavePlugin class init
  STAGE_2, // IntavePlugin init
  STAGE_3, // onLoad
  STAGE_4, // onEnable start
  STAGE_5, // onEnable
  STAGE_6, // onEnable (alpha stage)
  STAGE_7, // onEnable (beta stage)
  STAGE_8, // configuration applied, before API and checks
  STAGE_9, // checks linked, before cloud connection
  STAGE_10, // onEnable complete
  STAGE_11, // first tick
}

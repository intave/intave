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

package de.jpx3.intave.module.feedback;

public final class FeedbackOptions {
  @Deprecated
  public static int SELF_SYNCHRONIZATION = 1;
  @Deprecated
  public static int APPEND_ON_OVERFLOW = 2;
  @Deprecated
  public static int APPEND = 4;

  public static int IN_BUNDLE = 8;
  public static final int COMPARE_BUNDLE = 1 << 4;

  public static int TRACER_ENTITY_IS_NEAR_IN_COMBAT = 1 << 16;
  public static int TRACER_ENTITY_IS_NEAR = 1 << 17;
  public static int TRACER_ENTITY_IS_FAR = 1 << 18;

  public static int TRACER_ENTITY_MOVED_CLOSER = 1 << 19;
  public static int TRACER_ENTITY_MOVED_FARTHER = 1 << 20;

  public static boolean matches(int option, int options) {
    return (options & option) != 0;
  }

  public static int onlyTracerOptions(int options) {
    return options & (TRACER_ENTITY_IS_NEAR_IN_COMBAT | TRACER_ENTITY_IS_NEAR | TRACER_ENTITY_IS_FAR | TRACER_ENTITY_MOVED_CLOSER | TRACER_ENTITY_MOVED_FARTHER);
  }
}

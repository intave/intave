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

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * A server integration test may return void or a CompletionStage.
 * The runner waits for the stage to finish before teardown and the next test.
 */

@Retention(RetentionPolicy.RUNTIME)
public @interface Test {
  String testCode() default "NOT SET";
  Severity severity() default Severity.INFO;

  /** Public static, no-argument method returning the values for a single test parameter. */
  String parameters() default "";
}

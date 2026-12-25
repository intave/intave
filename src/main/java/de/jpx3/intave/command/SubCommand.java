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

package de.jpx3.intave.command;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Class generated using IntelliJ IDEA
 * Created by Richard Strunk 2021
 */

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface SubCommand {
  String[] selectors();
  String usage() default "invalid";
  /** Grouping commands inherit visibility from their executable children. */
  String permission() default "";
  String description() default "none";
  boolean hideInHelp() default false;
  /** Restrict senders to permitted players and the local server console. */
  boolean playerOrConsole() default false;
  /** Suggest a misspelling instead of executing a destructive command. */
  boolean exactSelector() default false;
}

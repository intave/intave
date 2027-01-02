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

rootProject.name = "Intave"

pluginManagement {
  repositories {
    val mavenCentralMirror = providers.gradleProperty("mavenCentralMirror").orNull
    if (mavenCentralMirror == null) mavenCentral() else maven(mavenCentralMirror)
    gradlePluginPortal()
  }
}

plugins {
  id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

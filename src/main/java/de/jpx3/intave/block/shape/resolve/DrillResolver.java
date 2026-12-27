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

package de.jpx3.intave.block.shape.resolve;

import de.jpx3.intave.access.IntaveInternalException;
import de.jpx3.intave.block.shape.ShapeResolverPipeline;
import de.jpx3.intave.klass.rewrite.PatchyLoadingInjector;
import de.jpx3.intave.version.MinecraftVersions;

import static de.jpx3.intave.version.MinecraftVersions.VER1_13_0;
import static de.jpx3.intave.version.MinecraftVersions.VER1_9_0;

public final class DrillResolver {
  private static ShapeResolverPipeline drill = DenyShapeResolverPipeline.create();

  public static void serverInit() {
    String drillClassName;

    if (MinecraftVersions.VER1_20.atOrAbove()) {
      drillClassName = "de.jpx3.intave.block.shape.resolve.drill.v20ShapeDrill";
    } else if (MinecraftVersions.VER1_17_1.atOrAbove()) {
      drillClassName = "de.jpx3.intave.block.shape.resolve.drill.v17b1ShapeDrill";
    } else if (MinecraftVersions.VER1_14_0.atOrAbove()) {
      drillClassName = "de.jpx3.intave.block.shape.resolve.drill.v14ShapeDrill";
    } else if (VER1_13_0.atOrAbove()) {
      drillClassName = "de.jpx3.intave.block.shape.resolve.drill.v13ShapeDrill";
    } else if (MinecraftVersions.VER1_11_0.atOrAbove()) {
      drillClassName = "de.jpx3.intave.block.shape.resolve.drill.v11ShapeDrill";
      PatchyLoadingInjector.loadPatchedClass("de.jpx3.intave.block.shape.resolve.drill.acbbs.v11AlwaysCollidingBoundingBox");
    } else if (VER1_9_0.atOrAbove()) {
      drillClassName = "de.jpx3.intave.block.shape.resolve.drill.v9ShapeDrill";
      PatchyLoadingInjector.loadPatchedClass("de.jpx3.intave.block.shape.resolve.drill.acbbs.v9AlwaysCollidingBoundingBox");
    } else {
      drillClassName = "de.jpx3.intave.block.shape.resolve.drill.v8ShapeDrill";
      PatchyLoadingInjector.loadPatchedClass("de.jpx3.intave.block.shape.resolve.drill.acbbs.v8AlwaysCollidingBoundingBox");
    }

    PatchyLoadingInjector.loadPatchedClass(drillClassName);

    // server resolver
    drill = instanceOf(drillClassName);
  }

  public static void manualInit(ShapeResolverPipeline drill) {
    DrillResolver.drill = drill;
  }

  public static ShapeResolverPipeline selectedDrill() {
    return drill;
  }

  private static <T> T instanceOf(String className) {
    try {
      //noinspection unchecked
      return (T) Class.forName(className).newInstance();
    } catch (InstantiationException | IllegalAccessException | ClassNotFoundException exception) {
      throw new IntaveInternalException(exception);
    }
  }
}

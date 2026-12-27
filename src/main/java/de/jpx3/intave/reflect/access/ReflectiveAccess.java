package de.jpx3.intave.reflect.access;

import de.jpx3.intave.klass.rewrite.PatchyLoadingInjector;

public final class ReflectiveAccess {
  public static void setup() {
    PatchyLoadingInjector.loadPatchedClass("de.jpx3.intave.reflect.access.ReflectiveHandleAccess");
    PatchyLoadingInjector.loadPatchedClass("de.jpx3.intave.reflect.access.ReflectiveEntityAccess");
  }
}

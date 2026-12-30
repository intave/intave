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

package de.jpx3.intave.reflect.access;

import de.jpx3.intave.klass.rewrite.PatchyAutoTranslation;
import org.bukkit.craftbukkit.v1_8_R3.entity.CraftEntity;
import org.bukkit.entity.Entity;

@PatchyAutoTranslation
@Deprecated
public final class ReflectiveHandleAccess {
  @PatchyAutoTranslation
  public static Object handleOf(Entity entity) {
    return ((CraftEntity) entity).getHandle();
  }
}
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

package de.jpx3.intave.module.tracker.entity;

import de.jpx3.intave.entity.EntityLookup;
import de.jpx3.intave.entity.size.HitboxSize;
import de.jpx3.intave.entity.size.HitboxSizeAccess;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.reflect.access.ReflectiveHandleAccess;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class EntityTypeResolver {
  @Nullable
  Entity findServerEntity(World world, int id) {
    return EntityLookup.findEntityUncached(world, id);
  }

  @Nullable
  HitboxSize serverDimensions(World world, int id) {
    Entity target = findServerEntity(world, id);
    if (!(target instanceof LivingEntity) || (Tasks.isFoliaServer() && !Synchronizer.isOwnedByCurrentRegion(target))) return null;
    return hitBoxBoundariesByBukkitEntity(target);
  }

  public HitboxSize hitBoxBoundariesByBukkitEntity(Entity bukkitEntity) {
    return HitboxSizeAccess.dimensionsOfBukkit(bukkitEntity);
  }

  public String entityNameByBukkitEntity(Entity entity) {
    return entityNameOf(ReflectiveHandleAccess.handleOf(entity));
  }

  public EntityTypeData entityTypeDataOfBukkitEntity(Entity entity) {
    HitboxSize hitBoxSize = hitBoxBoundariesByBukkitEntity(entity);
    String name = entityNameByBukkitEntity(entity);

    if (entity.getType() == EntityType.ZOMBIE || entity.getType() == EntityType.PIG_ZOMBIE) {
      Zombie zombie = (Zombie) entity;
      if (zombie.isBaby()) {
        // setting the hitbox of the zombie to a normal zombie hitbox which is the same as a player hitbox
        hitBoxSize = HitboxSize.playerDefault();
      }
    }
    boolean isEntityLiving = entity instanceof LivingEntity;
    return new EntityTypeData(name, hitBoxSize, entity.getType().getTypeId(), isEntityLiving, 6);
  }

  private String entityNameOf(Object entity) {
    String entityName = extractSubClassFromEntity((Class<? extends Entity>) entity.getClass()).getSimpleName();
    if (entityName.startsWith("Entity")) {
      entityName = entityName.substring("Entity".length());
    }
    return entityName;
  }

  private static final Map<Class<? extends Entity>, Class<? extends Entity>> subClassCache = new ConcurrentHashMap<>();

  // support custom entity classes
  private static Class<? extends Entity> extractSubClassFromEntity(Class<? extends Entity> entityClass) {
    if (entityClass == null) {
      return null;
    }
    if (subClassCache.containsKey(entityClass)) {
      return subClassCache.get(entityClass);
    }
    // support for custom shulker entity classes
    Class<?> hierarchySearch = entityClass;
    int attempts = 0;
    while (!hierarchySearch.getPackage().getName().toLowerCase().startsWith("net.minecraft")) {
      if (hierarchySearch.getSuperclass() == null) {
        subClassCache.put(entityClass, (Class<? extends Entity>) hierarchySearch);
        return entityClass;
      }
      hierarchySearch = hierarchySearch.getSuperclass();
      if (attempts++ > 8) {
        subClassCache.put(entityClass, (Class<? extends Entity>) hierarchySearch);
        return entityClass;
      }
    }
    subClassCache.put(entityClass, (Class<? extends Entity>) hierarchySearch);
    return (Class<? extends Entity>) hierarchySearch;
  }

}

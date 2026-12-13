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

import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.entity.EntityLookup;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.reflect.access.ReflectiveHandleAccess;
import org.bukkit.Keyed;
import org.bukkit.World;
import org.bukkit.attribute.Attributable;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Phantom;
import org.bukkit.entity.PufferFish;
import org.bukkit.entity.Slime;
import org.bukkit.entity.Sniffer;
import org.bukkit.entity.Zombie;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_20_5;

public class EntityTypeResolver {
  @Nullable
  Entity findServerEntity(World world, int id) {
    return EntityLookup.findEntityUncached(world, id);
  }

  @Nullable
  public EntityTypeData entityTypeDataOfBukkitEntity(Entity entity, int protocol) {
    boolean living = entity instanceof LivingEntity;
    EntityTypeData type = EntitySpawnWirePacket.typeByName(protocol, entity.getType().name(), living);
    if (type != null) return type;
    if (MinecraftVersions.VER1_13_0.atOrAbove()) {
      String key = Keyed.class.cast(entity.getType()).getKey().getKey();
      type = EntitySpawnWirePacket.typeByName(protocol, key, living);
    } else if (entity.getType().getName() != null) {
      type = EntitySpawnWirePacket.typeByName(protocol, entity.getType().getName(), living);
    }
    if (type != null) return type;
    String nativeName = entityNameOf(ReflectiveHandleAccess.handleOf(entity));
    return EntitySpawnWirePacket.typeByName(protocol, nativeName, living);
  }

  public void recoverDimensions(Entity target, de.jpx3.intave.module.tracker.entity.Entity tracked, int protocol) {
    EntityDimensions dimensions = tracked.dimensions(protocol);
    if (target instanceof Ageable) dimensions.setBaby(!((Ageable) target).isAdult());
    else if (target instanceof Zombie) dimensions.setBaby(((Zombie) target).isBaby());
    if (target instanceof Slime) dimensions.setSize(((Slime) target).getSize());
    if (target instanceof ArmorStand) {
      ArmorStand stand = (ArmorStand) target;
      dimensions.setArmorStandFlags(stand.isSmall(), stand.isMarker());
    }
    if (MinecraftVersions.VER1_9_0.atOrAbove() && target instanceof AreaEffectCloud) {
      dimensions.setRadius(((AreaEffectCloud) target).getRadius());
    }
    if (MinecraftVersions.VER1_13_0.atOrAbove()) {
      if (target instanceof Phantom) dimensions.setSize(((Phantom) target).getSize());
      if (target instanceof PufferFish) dimensions.setVariant(((PufferFish) target).getPuffState());
    }
    if (MinecraftVersions.VER1_19_4.atOrAbove()) {
      if (target instanceof Interaction) {
        Interaction interaction = (Interaction) target;
        dimensions.setInteractionSize(interaction.getInteractionWidth(), interaction.getInteractionHeight());
      }
      if (target instanceof Sniffer && ((Sniffer) target).getState().name().equals("DIGGING")) dimensions.setVariant(5);
    }
    if (protocol >= VER_1_20_5
      && MinecraftVersions.VER1_20_5.atOrAbove() && target instanceof Attributable) {
      AttributeInstance scale = ((Attributable) target).getAttribute(ScaleAttribute.INSTANCE);
      if (scale != null) dimensions.setScale(scale.getValue());
    }
    tracked.refreshDimensions();
  }

  private static final class ScaleAttribute {
    private static final Attribute INSTANCE = resolve();

    private static Attribute resolve() {
      String name = MinecraftVersions.VER1_21_2.atOrAbove() ? "SCALE" : "GENERIC_SCALE";
      try {
        return (Attribute) Attribute.class.getField(name).get(null);
      } catch (ReflectiveOperationException exception) {
        throw new IllegalStateException("Missing Bukkit scale attribute " + name, exception);
      }
    }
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

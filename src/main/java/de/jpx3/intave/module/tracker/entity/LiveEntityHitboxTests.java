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

import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.klass.Lookup;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityMetadataEntries;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.reflect.access.ReflectiveHandleAccess;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.test.IntegrationTests;
import de.jpx3.intave.test.Severity;
import de.jpx3.intave.test.Test;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ServerProtocolVersion;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Phantom;
import org.bukkit.entity.PufferFish;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Slime;
import org.bukkit.entity.Sniffer;
import org.bukkit.entity.Zombie;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_11;

public final class LiveEntityHitboxTests extends IntegrationTests {
  private static final List<String> ENTITY_TYPES = Arrays.asList(
    "SHEEP", "COW", "PIG", "CHICKEN", "RABBIT", "HORSE", "WOLF", "VILLAGER", "ZOMBIE", "ARMOR_STAND", "SLIME", "MAGMA_CUBE",
    "AREA_EFFECT_CLOUD", "TURTLE", "PUFFERFISH", "PHANTOM", "GOAT", "CAMEL", "SNIFFER", "INTERACTION",
    "ARMADILLO", "HAPPY_GHAST", "SHULKER", "POLAR_BEAR", "CAT", "FOX", "SALMON", "DOLPHIN", "AXOLOTL",
    "HOGLIN", "STRIDER", "NAUTILUS", "SULFUR_CUBE"
  );

  public LiveEntityHitboxTests() {
    super("EHB");
  }

  @Test(testCode = "server-hitboxes", severity = Severity.ERROR)
  public void compareServerHitboxes() throws ReflectiveOperationException {
    int protocol = ServerProtocolVersion.current();
    World world = Bukkit.getWorlds().get(0);
    Location location = new Location(world, 8.5, 90, 8.5);
    for (EntityType type : EntityType.values()) {
      if (!shouldTest(type, world)) continue;
      org.bukkit.entity.Entity server = world.spawnEntity(location, type);
      try {
        EntityTypeData data = EntitySpawnWirePacket.typeByName(protocol, type.name(), server instanceof LivingEntity);
        if (data == null && protocol < VER_1_11 && type.getName() != null) {
          data = EntitySpawnWirePacket.typeByName(protocol, type.getName(), server instanceof LivingEntity);
        }
        if (data == null) fail("Missing Intave entity type for " + type + " on protocol " + protocol);
        Entity tracked = Entity.create(server.getEntityId(), data, false, protocol);
        tracked.spawnAt(Position.of(location), protocol);
        compareStates(server, tracked, protocol);
      } finally {
        server.remove();
      }
    }
  }

  private boolean shouldTest(EntityType type, World world) throws ReflectiveOperationException {
    String name = type.name();
    if (!ENTITY_TYPES.contains(name)) return false;
    if (MinecraftVersions.VER1_20.below() && (name.equals("CAMEL") || name.equals("SNIFFER"))) {
      // These mobs required the 1.20 experiment. Bukkit added the world feature check in 1.19.4.
      return MinecraftVersions.VER1_19_4.atOrAbove()
        && (boolean) EntityType.class.getMethod("isEnabledByFeature", World.class).invoke(type, world);
    }
    return true;
  }

  private void compareStates(org.bukkit.entity.Entity server, Entity tracked, int protocol) throws ReflectiveOperationException {
    if (MinecraftVersions.VER1_13_0.atOrAbove() && server instanceof PufferFish) {
      PufferFish fish = (PufferFish) server;
      int initialPuff = fish.getPuffState();
      checkBox(server, tracked.boundingBox(), protocol, "spawn before metadata");
      applyServerMetadata(server, tracked, protocol, true);
      BoundingBox initialMetadataBox = tracked.boundingBox();
      for (int puff : new int[]{1, 2, initialPuff}) {
        fish.setPuffState(puff);
        checkServerUpdate(server, tracked, protocol, "puff state " + puff);
      }
      // Full spawn metadata refreshes the legacy client box. The server refreshes when the puff state changes.
      checkBox(server, initialMetadataBox, protocol, "initial metadata at puff state " + initialPuff);
    } else {
      applyServerMetadata(server, tracked, protocol, true);
      checkBox(server, tracked.boundingBox(), protocol, "spawn");
    }
    if (server instanceof Ageable || server instanceof Zombie) {
      for (boolean baby : new boolean[]{true, false}) {
        if (server instanceof Ageable) {
          if (baby) ((Ageable) server).setBaby();
          else ((Ageable) server).setAdult();
        } else {
          ((Zombie) server).setBaby(baby);
        }
        checkServerUpdate(server, tracked, protocol, baby ? "baby" : "adult");
      }
    }
    if (server instanceof ArmorStand) {
      ArmorStand stand = (ArmorStand) server;
      stand.setSmall(true);
      checkServerUpdate(server, tracked, protocol, "small");
      if (MinecraftVersions.VER1_14_0.atOrAbove()) {
        stand.setMarker(true);
        checkServerUpdate(server, tracked, protocol, "marker");
        stand.setMarker(false);
        checkServerUpdate(server, tracked, protocol, "small after clearing marker");
      }
    }
    if (server instanceof Slime) {
      for (int size : new int[]{4, 1}) {
        ((Slime) server).setSize(size);
        checkServerUpdate(server, tracked, protocol, "size " + size);
      }
    }
    if (MinecraftVersions.VER1_9_0.atOrAbove() && server instanceof AreaEffectCloud) {
      ((AreaEffectCloud) server).setRadius(1.25F);
      checkServerUpdate(server, tracked, protocol, "radius 1.25");
    }
    if (MinecraftVersions.VER1_13_0.atOrAbove() && server instanceof Phantom) {
      ((Phantom) server).setSize(4);
      checkServerUpdate(server, tracked, protocol, "size 4");
    }
    if (MinecraftVersions.VER1_19_4.atOrAbove() && server instanceof Interaction) {
      Interaction interaction = (Interaction) server;
      interaction.setInteractionHeight(2.75F);
      checkServerUpdate(server, tracked, protocol, "custom height");
      interaction.setInteractionWidth(0.375F);
      checkServerUpdate(server, tracked, protocol, "custom width and height");
    }
    if (MinecraftVersions.VER1_20.atOrAbove() && server instanceof Sniffer) {
      ((Sniffer) server).setState(Sniffer.State.DIGGING);
      checkServerUpdate(server, tracked, protocol, "digging");
    }
    if (MinecraftVersions.VER1_20_5.atOrAbove() && server instanceof Sheep) {
      String key = MinecraftVersions.VER1_21_2.atOrAbove() ? "SCALE" : "GENERIC_SCALE";
      AttributeInstance scale = ((Sheep) server).getAttribute((Attribute) Attribute.class.getField(key).get(null));
      scale.setBaseValue(1.75);
      tracked.updateScale(protocol, scale.getValue());
      // Changing age refreshes the server box immediately after the scale change.
      ((Sheep) server).setBaby();
      checkServerUpdate(server, tracked, protocol, "scaled baby");
      Object handle = ReflectiveHandleAccess.handleOf(server);
      Class<?> poseType = Class.forName("net.minecraft.world.entity.Pose");
      for (String pose : new String[]{"SLEEPING", "STANDING"}) {
        handle.getClass().getMethod("setPose", poseType).invoke(handle, poseType.getField(pose).get(null));
        checkServerUpdate(server, tracked, protocol, "scaled baby " + pose);
      }
      ((Sheep) server).setAdult();
      checkServerUpdate(server, tracked, protocol, "scaled adult");
    }
  }

  private void checkServerUpdate(org.bukkit.entity.Entity server, Entity tracked, int protocol, String state)
    throws ReflectiveOperationException {
    applyServerMetadata(server, tracked, protocol, false);
    checkBox(server, tracked.boundingBox(), protocol, state);
  }

  /** Feed the server's own metadata encoding to the same decoder and tracked entity used for a viewer. */
  private void applyServerMetadata(org.bukkit.entity.Entity server, Entity tracked, int protocol, boolean spawn)
    throws ReflectiveOperationException {
    Object handle = ReflectiveHandleAccess.handleOf(server);
    ByteBuf buffer = Unpooled.buffer();
    try {
      VARINT.encode(buffer, PacketTypeRegistries.clientbound().idOf(ConnectionState.PLAY, Server.ENTITY_METADATA, protocol));
      if (MinecraftVersions.VER1_20_5.atOrAbove()) {
        Object watcher = handle.getClass().getMethod("getEntityData").invoke(handle);
        Object values = watcher.getClass().getMethod(spawn ? "getNonDefaultValues" : "packDirty").invoke(watcher);
        if (values == null) return;
        Class<?> packetType = Class.forName("net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket");
        Object packet = packetType.getConstructor(int.class, List.class).newInstance(server.getEntityId(), values);
        Object registries = handle.getClass().getMethod("registryAccess").invoke(handle);
        Object output = Class.forName("net.minecraft.network.RegistryFriendlyByteBuf")
          .getConstructor(ByteBuf.class, Class.forName("net.minecraft.core.RegistryAccess")).newInstance(buffer, registries);
        Class.forName("net.minecraft.network.codec.StreamEncoder").getMethod("encode", Object.class, Object.class)
          .invoke(packetType.getField("STREAM_CODEC").get(null), output, packet);
      } else {
        Class<?> serializer = Lookup.serverClass("PacketDataSerializer");
        boolean versionedPackage = MinecraftVersions.VER1_17_0.below();
        String oldPackage = serializer.getPackage().getName();
        Class<?> watcherType = Class.forName((versionedPackage ? oldPackage : "net.minecraft.network.syncher") + ".DataWatcher");
        Class<?> packetType = Class.forName((versionedPackage ? oldPackage : "net.minecraft.network.protocol.game") + ".PacketPlayOutEntityMetadata");
        Method watcherGetter = Arrays.stream(handle.getClass().getMethods())
          .filter(method -> method.getParameterCount() == 0 && method.getReturnType() == watcherType)
          .findFirst().orElseThrow(() -> new NoSuchMethodException("Missing entity data watcher getter"));
        Object watcher = watcherGetter.invoke(handle);
        Object packet;
        if (MinecraftVersions.VER1_19_3.atOrAbove()) {
          // 1.19.3 moved collection out of the packet constructor. c() packs non-default entries and b() packs dirty ones.
          Object values = watcherType.getMethod(spawn ? "c" : "b").invoke(watcher);
          if (values == null) return;
          packet = packetType.getConstructor(int.class, List.class).newInstance(server.getEntityId(), values);
        } else {
          packet = packetType.getConstructor(int.class, watcherType, boolean.class).newInstance(server.getEntityId(), watcher, spawn);
        }
        packetType.getMethod(versionedPackage ? "b" : "a", serializer)
          .invoke(packet, serializer.getConstructor(ByteBuf.class).newInstance(buffer));
      }
      EntityMetadataEntries update = WirePackets.decodePacket(PacketDirection.CLIENTBOUND, ConnectionState.PLAY, protocol, buffer);
      assertNotNull(update);
      tracked.applyMetadataEntries(update, protocol);
    } finally {
      buffer.release();
    }
  }

  private void checkBox(org.bukkit.entity.Entity server, BoundingBox tracked, int protocol, String state)
    throws ReflectiveOperationException {
    double x, y, z;
    if (MinecraftVersions.VER1_13_0.atOrAbove()) {
      org.bukkit.util.BoundingBox box = (org.bukkit.util.BoundingBox)
        org.bukkit.entity.Entity.class.getMethod("getBoundingBox").invoke(server);
      x = box.getWidthX();
      y = box.getHeight();
      z = box.getWidthZ();
    } else {
      Object handle = ReflectiveHandleAccess.handleOf(server);
      Object box = handle.getClass().getMethod("getBoundingBox").invoke(handle);
      Class<?> type = box.getClass();
      x = type.getField("d").getDouble(box) - type.getField("a").getDouble(box);
      y = type.getField("e").getDouble(box) - type.getField("b").getDouble(box);
      z = type.getField("f").getDouble(box) - type.getField("c").getDouble(box);
    }
    double width = tracked.maxX - tracked.minX, height = tracked.maxY - tracked.minY, depth = tracked.maxZ - tracked.minZ;
    double epsilon = 1.0E-6;
    if (!(Math.abs(x - width) <= epsilon && Math.abs(y - height) <= epsilon && Math.abs(z - depth) <= epsilon)) {
      fail(server.getType() + " (" + state + ") on " + Bukkit.getBukkitVersion() + " (protocol " + protocol + ") server "
        + x + " x " + y + " x " + z + ", Intave " + width + " x " + height + " x " + depth);
    }
  }
}

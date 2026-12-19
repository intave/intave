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

package de.jpx3.intave.world.chunk;

import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class ChunkProviderServerAccessTest {
  @Test
  void legacyLookupTracksProviderAvailabilityDuringWorldStartup() throws Exception {
    // Keep the 1.8 server and its Bukkit API separate from the test worker's modern API.
    URL classes = ChunkProviderServerAccess.class.getProtectionDomain().getCodeSource().getLocation();
    URL spigot = Path.of("libs/spigot-1.8.8.jar").toUri().toURL();
    try (var loader = new URLClassLoader(new URL[]{classes, spigot}, ClassLoader.getPlatformClassLoader())) {
      var lookup = loader.loadClass(ChunkProviderServerAccess.LegacyAccess.class.getName()).getDeclaredMethod(
        "chunkIfLoaded", loader.loadClass("org.bukkit.World"), int.class, int.class);
      lookup.setAccessible(true);
      // Bootstrap the item registry referenced by WorldServer's static initializer.
      loader.loadClass("net.minecraft.server.v1_8_R3.DispenserRegistry").getMethod("c").invoke(null);

      // World registers its CraftWorld before WorldServer creates the chunk provider.
      var handleType = loader.loadClass("net.minecraft.server.v1_8_R3.WorldServer");
      var handle = withoutServer(handleType);
      var world = withoutServer(loader.loadClass("org.bukkit.craftbukkit.v1_8_R3.CraftWorld"));
      var handleField = world.getClass().getDeclaredField("world");
      handleField.setAccessible(true);
      handleField.set(world, handle);
      assertNull(lookup.invoke(null, world, 0, 0));

      var providerField = handleType.getField("chunkProviderServer");
      var provider = providerField.getType().getConstructor(handleType,
        loader.loadClass("net.minecraft.server.v1_8_R3.IChunkLoader"),
        loader.loadClass("net.minecraft.server.v1_8_R3.IChunkProvider")).newInstance(handle, null, null);
      providerField.set(handle, provider);
      assertNull(lookup.invoke(null, world, 0, 0));

      var chunk = loader.loadClass("net.minecraft.server.v1_8_R3.Chunk")
        .getConstructor(handleType.getSuperclass(), int.class, int.class).newInstance(handle, 0, 0);
      var chunks = provider.getClass().getField("chunks").get(provider);
      var key = loader.loadClass("org.bukkit.craftbukkit.v1_8_R3.util.LongHash")
        .getMethod("toLong", int.class, int.class).invoke(null, 0, 0);
      chunks.getClass().getMethod("put", long.class, Object.class).invoke(chunks, key, chunk);
      var bukkitChunk = chunk.getClass().getField("bukkitChunk").get(chunk);
      assertNotNull(bukkitChunk);
      assertSame(bukkitChunk, lookup.invoke(null, world, 0, 0));
      assertNull(lookup.invoke(null, world, 1, 0));
    }
  }

  private static Object withoutServer(Class<?> type) throws ReflectiveOperationException {
    return ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(type, Object.class.getConstructor()).newInstance();
  }
}

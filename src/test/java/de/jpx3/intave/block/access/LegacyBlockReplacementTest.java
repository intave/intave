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

package de.jpx3.intave.block.access;

import net.bytebuddy.ByteBuddy;
import net.bytebuddy.dynamic.scaffold.subclass.ConstructorStrategy;
import net.bytebuddy.implementation.FixedValue;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;
import static org.junit.jupiter.api.Assertions.assertEquals;

class LegacyBlockReplacementTest {
  @Test
  void usesThePlayersSnowLayersAfterTheServerClearsTheBlock() throws Exception {
    URL classes = v8BlockAccessor.class.getProtectionDomain().getCodeSource().getLocation();
    URL spigot = Path.of("libs/spigot-1.8.8.jar").toUri().toURL();
    try (var loader = new URLClassLoader(new URL[]{classes, spigot}, ClassLoader.getPlatformClassLoader())) {
      String nms = "net.minecraft.server.v1_8_R3.";
      loader.loadClass(nms + "DispenserRegistry").getMethod("c").invoke(null);
      var blocks = loader.loadClass(nms + "Blocks");
      var state = loader.loadClass(nms + "Block").getMethod("fromLegacyData", int.class);
      var air = state.invoke(blocks.getField("AIR").get(null), 0);
      var snow = blocks.getField("SNOW_LAYER").get(null);
      var positionType = loader.loadClass(nms + "BlockPosition");
      var position = positionType.getConstructor(int.class, int.class, int.class).newInstance(0, 64, 0);

      // The client still sees snow while the live world already contains air.
      var worldType = loader.loadClass(nms + "WorldServer");
      var airWorld = new ByteBuddy().subclass(worldType, ConstructorStrategy.Default.NO_CONSTRUCTORS)
        .method(named("getType").and(takesArguments(positionType))).intercept(FixedValue.reference(air))
        .make().load(loader).getLoaded();
      var world = ReflectionFactory.getReflectionFactory()
        .newConstructorForSerialization(airWorld, Object.class.getConstructor()).newInstance();
      var accessor = loader.loadClass(v8BlockAccessor.class.getName()).getConstructor().newInstance();
      var replace = accessor.getClass().getDeclaredMethod("replacementPlace", worldType, positionType,
        loader.loadClass(nms + "IBlockData"));
      replace.setAccessible(true);

      assertEquals(false, replace.invoke(accessor, world, position, state.invoke(blocks.getField("STONE").get(null), 0)));
      assertEquals(true, replace.invoke(accessor, world, position, state.invoke(blocks.getField("TALLGRASS").get(null), 1)));
      for (int layers = 1; layers <= 8; layers++) {
        assertEquals(layers == 1, replace.invoke(accessor, world, position, state.invoke(snow, layers - 1)));
      }
    }
  }
}

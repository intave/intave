package de.jpx3.intave.klass.locate;

import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.version.MinecraftVersion;
import org.junit.jupiter.api.Test;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class LocateFileCompilerTest {
  private final Locations locations = Resources.resourceFromJar("locate").collectLines(LocateFileCompiler.resourceCollector());

  @Test
  void legacyStateTableAccessorsResolveAgainstEachServerJar() throws Exception {
    var versions = Map.of("1.8.8", "v1_8_R3", "1.9.4", "v1_9_R2", "1.10", "v1_10_R1",
      "1.11.2", "v1_11_R1", "1.12.2", "v1_12_R1");
    for (var entry : versions.entrySet()) {
      MinecraftVersion version = new MinecraftVersion(entry.getKey());
      String accessor = locations.methodLocations().filterByClassKey("Block")
        .filter(method -> method.key().equals("P()RBlockStateList;") && method.matchesVersion(version))
        .findAny().map(MethodLocation::targetMethodName).orElse("P");
      URL jar = Path.of("libs/spigot-" + entry.getKey() + ".jar").toUri().toURL();
      try (var loader = new URLClassLoader(new URL[]{jar}, ClassLoader.getPlatformClassLoader())) {
        String nms = "net.minecraft.server." + entry.getValue() + ".";
        var method = loader.loadClass(nms + "Block").getMethod(accessor);
        assertEquals(loader.loadClass(nms + "BlockStateList"), method.getReturnType(), entry.getKey());
      }
    }
  }

  @Test
  void bundledResourcePreservesWorkerThreadChunkMapping() {
    List<MethodLocation> mappings = locations.methodLocations()
      .filterByClassKey("ChunkProviderServer")
      .filter(location -> location.key().equals("c(II)RLightChunk;"))
      .stream().toList();
    assertEquals(1, mappings.size(), "The bundled resource must retain the chunk lookup mapping");
    MethodLocation mapping = mappings.get(0);
    assertEquals("getChunkForLighting(II)RLightChunk;", mapping.target());
    for (String version : List.of("26.1.1", "26.2", "26.3", "26.4", "26.4.1")) {
      assertTrue(mapping.matchesVersion(new MinecraftVersion(version)), version);
    }
  }
}

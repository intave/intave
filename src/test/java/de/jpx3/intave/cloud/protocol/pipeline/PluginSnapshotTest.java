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

package de.jpx3.intave.cloud.protocol.pipeline;

import ac.intave.cloud.protocol.packets.base.ClientboundDiagnosticsRequest;
import ac.intave.cloud.protocol.packets.base.ClientboundEnvironmentRequest;
import ac.intave.cloud.protocol.packets.base.ServerboundDiagnosticsResponse;
import ac.intave.cloud.protocol.packets.base.ServerboundEnvironmentResponse;
import ac.intave.cloud.protocol.packets.base.environment.EnvironmentPlayer;
import ac.intave.cloud.protocol.packets.base.environment.EnvironmentPlugin;
import ac.intave.cloud.protocol.packets.base.environment.EnvironmentStats;
import ac.intave.cloud.protocol.packets.base.environment.EnvironmentWorld;
import com.google.common.hash.Hashing;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonWriter;
import de.jpx3.intave.diagnostic.timings.Timings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

final class PluginSnapshotTest {
  private static final String ABC_SHA256 =
    "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

  @TempDir
  Path directory;

  @Test
  void diagnosticsIncludeRuntimeAndBoundedTimingsWithoutAPluginScan() {
    Timings.SERVER.recordDuration(10);
    Timings.BACKGROUND_PRIMARY.recordDuration(20);
    Timings.BACKGROUND_SECONDARY.recordDuration(30);
    Timings.ENTITY_RAYTRACE.recordDuration(40);
    UUID id = UUID.randomUUID();
    ClientboundDiagnosticsRequest request = new ClientboundDiagnosticsRequest(id, Arrays.asList("stats", "timings"), 3, 8192);
    ServerboundDiagnosticsResponse response = StandardClientRetriever.collectDiagnostics(request,
      () -> EnvResponsePacket.stats(120, 19.87, directory.toFile()));
    assertEquals(id, response.requestUuid());
    assertTrue(response.errors().isEmpty(), response.errors().toString());
    JsonObject data = response.diagnostics();
    assertEquals(19.87, data.getAsJsonObject("stats").get("tps").getAsDouble());
    assertEquals(3, data.getAsJsonArray("timings").size());
    JsonObject timing = data.getAsJsonArray("timings").get(0).getAsJsonObject();
    assertTrue(timing.get("recordedCalls").getAsLong() > 0);
    assertTrue(timing.has("totalDurationMillis"));
    assertTrue(timing.has("averageCallDurationMillis"));
    assertTrue(timing.has("p99CallDurationMillis"));
    assertEquals(2, data.entrySet().size());
  }

  @Test
  void performanceStatsTravelOncePerInventory() throws Exception {
    EnvironmentStats stats = EnvResponsePacket.stats(120, 19.87, directory.toFile());
    assertEquals(120, stats.maxPlayers());
    assertEquals(19.87, stats.tps());
    assertTrue(stats.uptimeMillis() >= 0);
    assertTrue(stats.usedMemoryBytes() > 0);
    assertTrue(stats.maxMemoryBytes() >= stats.usedMemoryBytes());
    assertTrue(stats.availableProcessors() > 0);
    assertTrue(stats.availableDiskSpaceBytes() >= 0);

    List<PluginSnapshot> plugins = Arrays.asList(
      new PluginSnapshot("First", "1", null), new PluginSnapshot("Second", "2", null));
    for (boolean chunked : new boolean[]{true, false}) {
      List<ServerboundEnvironmentResponse> responses = new ArrayList<>();
      EnvResponsePacket.send("Paper", plugins, Collections.emptyList(), Collections.emptyList(), stats,
        new ClientboundEnvironmentRequest(UUID.randomUUID(), chunked), responses::add, warning -> {});
      assertEquals(chunked ? 2 : 1, responses.size());
      assertEquals(stats, responses.get(0).stats());
      assertEquals(19.87, serialize(responses.get(0)).getAsJsonObject("stats").get("tps").getAsDouble());
      if (chunked) assertNull(responses.get(1).stats());
    }
  }

  @Test
  void responseContainsJarHashAndPreservesRequestMetadata() throws Exception {
    Path file = directory.resolve("plugin # one.jar");
    try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(file))) {
      entry(jar, "example/", new byte[0]);
      entry(jar, "example/Main.class", "abc".getBytes(StandardCharsets.UTF_8));
      entry(jar, "plugin.yml", "name: Example".getBytes(StandardCharsets.UTF_8));
    }
    List<String> warnings = new ArrayList<>();
    EnvironmentPlugin plugin = snapshot(file).collect(warnings::add);
    assertTrue(warnings.isEmpty());
    UUID requestId = UUID.randomUUID();
    EnvironmentPlayer player = new EnvironmentPlayer(UUID.randomUUID(), "Player", "SURVIVAL");
    EnvironmentWorld world = new EnvironmentWorld(UUID.randomUUID(), "world");
    ServerboundEnvironmentResponse response = new ServerboundEnvironmentResponse("Paper@1.21.4",
      Collections.singletonList(plugin), Collections.singletonList(player),
      Collections.singletonList(world), requestId);

    JsonObject json = serialize(response);
    assertEquals(requestId.toString(), json.get("requestUuid").getAsString());
    assertEquals("Paper@1.21.4", json.get("serverVersion").getAsString());
    assertEquals(player.id().toString(), json.getAsJsonArray("onlinePlayers")
      .get(0).getAsJsonObject().get("id").getAsString());
    assertEquals(world.id().toString(), json.getAsJsonArray("loadedWorlds")
      .get(0).getAsJsonObject().get("id").getAsString());
    JsonObject pluginJson = json.getAsJsonArray("plugins").get(0).getAsJsonObject();
    assertEquals("Example", pluginJson.get("name").getAsString());
    assertEquals("1.2.3", pluginJson.get("version").getAsString());
    assertEquals(Hashing.sha256().hashBytes(Files.readAllBytes(file)).toString(),
      pluginJson.get("sha256").getAsString());
    assertEquals(3, pluginJson.entrySet().size());
    // Windows refuses to delete the archive if the collector leaves it open.
    Files.delete(file);
  }

  @Test
  void missingPluginDoesNotPreventCollectingOtherPlugins() throws Exception {
    Path valid = directory.resolve("valid.jar");
    try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(valid))) {
      entry(jar, "example/Main.class", "abc".getBytes(StandardCharsets.UTF_8));
    }
    List<String> warnings = new ArrayList<>();
    List<EnvironmentPlugin> plugins = Arrays.asList(
      snapshot(directory.resolve("missing.jar")), snapshot(valid)
    ).stream().map(snapshot -> snapshot.collect(warnings::add)).collect(Collectors.toList());

    assertEquals(2, plugins.size());
    assertEquals("Example", plugins.get(0).name());
    assertEquals("1.2.3", plugins.get(0).version());
    assertEquals("", plugins.get(0).sha256());
    assertEquals(Hashing.sha256().hashBytes(Files.readAllBytes(valid)).toString(),
      plugins.get(1).sha256());
    assertEquals(1, warnings.size());
    assertTrue(warnings.get(0).contains("Example"));
  }

  @Test
  void nonJarFileStillGetsItsFileHash() throws Exception {
    Path invalid = Files.write(directory.resolve("invalid.jar"), "abc".getBytes(StandardCharsets.UTF_8));
    List<String> warnings = new ArrayList<>();
    EnvironmentPlugin plugin = snapshot(invalid).collect(warnings::add);

    assertEquals(ABC_SHA256, plugin.sha256());
    assertTrue(warnings.isEmpty());
    Files.delete(invalid);
  }

  @Test
  void absentCodeSourceStillReportsPluginMetadata() throws Exception {
    List<String> warnings = new ArrayList<>();
    EnvironmentPlugin plugin = new PluginSnapshot("Custom", "2.0", null)
      .collect(warnings::add);

    assertEquals("Custom", plugin.name());
    assertEquals("2.0", plugin.version());
    assertEquals("", plugin.sha256());
    assertEquals(1, warnings.size());
  }

  private PluginSnapshot snapshot(Path file) throws Exception {
    return new PluginSnapshot("Example", "1.2.3", file.toUri().toURL());
  }

  private static void entry(JarOutputStream jar, String name, byte[] bytes) throws Exception {
    jar.putNextEntry(new JarEntry(name));
    jar.write(bytes);
    jar.closeEntry();
  }

  private static JsonObject serialize(ServerboundEnvironmentResponse response) throws Exception {
    StringWriter output = new StringWriter();
    try (JsonWriter writer = new JsonWriter(output)) {
      response.serializeAttested(writer);
    }
    return new JsonParser().parse(output.toString()).getAsJsonObject();
  }
}

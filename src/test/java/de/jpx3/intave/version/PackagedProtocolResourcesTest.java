package de.jpx3.intave.version;

import org.junit.jupiter.api.Test;

import java.net.JarURLConnection;
import java.net.URL;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class PackagedProtocolResourcesTest {
  @Test
  void loadsProductionClassesAndResourcesFromTheDistributionJar() throws Exception {
    String artifact = System.getProperty("intave.test.protocolJar");
    assumeTrue(artifact != null, "Run testProtocolResources to verify the distribution JAR");
    Path jar = Path.of(artifact).toRealPath();
    for (Class<?> type : new Class<?>[]{ServerProtocolVersion.class, ProtocolVersionConverter.class}) {
      assertEquals(jar, Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath());
    }
    assertEquals("1.7.10", ProtocolVersionConverter.versionByProtocolVersion(5));
    assertEquals(5, ProtocolVersionConverter.exactProtocolVersionBy(new de.jpx3.intave.adapter.MinecraftVersion("1.7.10")));
    for (String name : new String[]{"/protocolversions", "/locate", "/registry/packet_ids/5.json",
        "/registry/entity_ids/1.7.10.json", "/registry/block_states/1.7.10.json", "/registry/entity_metadata/5.json",
        "/registry/item_ids/5.json", "/registry/enchantments/5.json"}) {
      URL resource = ProtocolVersionConverter.class.getResource(name);
      assertNotNull(resource, name + " must be bundled, without relying on the source-tree fallback");
      assertEquals("jar", resource.getProtocol(), name);
      JarURLConnection connection = (JarURLConnection) resource.openConnection();
      assertEquals(jar, Path.of(connection.getJarFileURL().toURI()).toRealPath(), name);
    }
  }
}

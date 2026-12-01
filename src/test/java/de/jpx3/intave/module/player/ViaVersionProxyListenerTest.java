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

package de.jpx3.intave.module.player;

import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.payload.PayloadInWirePacket;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MetadataBundle;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Executor;

import static de.jpx3.intave.packet.contract.PacketType.Client.CUSTOM_PAYLOAD_IN;
import static org.junit.jupiter.api.Assertions.*;

final class ViaVersionProxyListenerTest {
  private static final String REPORT = "{\"platformName\":\"Velocity\",\"platformVersion\":\"3.4.0\","
    + "\"version\":777,\"versionName\":\"26.3\",\"versionType\":\"RELEASE\",\"specVersion\":1}";
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private final List<String> errors = new ArrayList<>();
  private final List<String> kicks = new ArrayList<>();
  private Field executorField;
  private Executor previousExecutor;

  @BeforeEach
  void registerListener() throws ReflectiveOperationException {
    executorField = Synchronizer.class.getDeclaredField("synchronizationExecutor");
    executorField.setAccessible(true);
    previousExecutor = (Executor) executorField.get(null);
    executorField.set(null, (Executor) Runnable::run);
    linker.linkSubscriptionsIn(new ViaVersionProxyListener(errors::add));
  }

  @AfterEach
  void unregisterListener() throws IllegalAccessException {
    executorField.set(null, previousExecutor);
    linker.disable();
  }

  @Test
  void rejectsEachReportingConnectionOnceAndLogsTheFix() {
    User first = connection();
    receive(first, "vv:proxy_details", REPORT);
    receive(first, "vv:proxy_details", REPORT);
    assertEquals(List.of("Connection closed."), kicks);
    assertTrue(errors.get(0).contains("TestPlayer"));
    assertTrue(errors.get(1).contains("Remove ViaVersion from the proxy"));
    assertTrue(errors.get(1).contains("install it on each backend server"));
    assertEquals(2, errors.size());

    receive(connection(), "vv:proxy_details", REPORT);
    assertEquals(2, kicks.size());
    assertEquals(4, errors.size());
  }

  @Test
  void explainsTheProxyFixToOperatorsAndPlayersWithIntavePermissions() {
    receive(connection(true, Map.of()), "vv:proxy_details", REPORT);
    receive(connection(false, Map.of("intave.command", true)), "vv:proxy_details", REPORT);
    receive(connection(false, Map.of("intave.command.notify", true)), "vv:proxy_details", REPORT);
    assertEquals(3, kicks.size());
    for (String message : kicks) {
      assertTrue(message.contains("ViaVersion on the proxy"));
      assertTrue(message.contains("install it on each backend server running Intave"));
      assertTrue(message.contains("Restart the proxy and the backend servers"));
    }
  }

  @Test
  void deniedAndUnrelatedPermissionsKeepTheGenericReason() {
    receive(connection(false, Map.of("intave.command", false, "intave.command.notify", false,
      "intavex.admin", true, "minecraft.command.help", true)), "vv:proxy_details", REPORT);
    assertEquals(List.of("Connection closed."), kicks);
  }

  @Test
  void ignoresOtherSourcesAndMalformedOrUnsupportedReports() {
    User user = connection();
    for (String channel : List.of("vv:mod_details", "vv:app_details", "vv:server_details", "minecraft:brand")) {
      receive(user, channel, REPORT);
    }
    for (String report : List.of("[]", "{", "{}", REPORT + " trailing",
      REPORT.replace("\"specVersion\":1", "\"specVersion\":2"),
      REPORT.replace("\"version\":777", "\"version\":{}"),
      REPORT.replace("\"platformName\"", "\"unknown\""))) {
      receive(user, "vv:proxy_details", report);
    }
    assertTrue(errors.isEmpty());
    assertTrue(kicks.isEmpty());
    receive(user, "vv:proxy_details", REPORT);
    assertEquals(1, kicks.size());
  }

  private User connection() {
    return connection(false, Map.of());
  }

  private User connection(boolean op, Map<String, Boolean> permissions) {
    Set<PermissionAttachmentInfo> effective = new HashSet<>();
    Player player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "isOnline" -> true;
      case "isOp" -> op;
      case "hasPermission" -> permissions.getOrDefault(args[0], false);
      case "getEffectivePermissions" -> effective;
      case "kickPlayer" -> kicks.add((String) args[0]);
      default -> null;
    });
    permissions.forEach((name, value) -> effective.add(new PermissionAttachmentInfo(player, name, null, value)));
    MetadataBundle metadata = new MetadataBundle(null, null);
    return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "hasPlayer" -> true;
        case "meta" -> metadata;
        case "name" -> "TestPlayer";
        case "player" -> player;
        default -> throw new AssertionError(method);
      });
  }

  private void receive(User user, String channel, String json) {
    PayloadInWirePacket packet = new PayloadInWirePacket(channel, json.getBytes(StandardCharsets.UTF_8));
    PacketEventBus.dispatch(new PacketReceiveEvent(user, CUSTOM_PAYLOAD_IN, packet));
    assertFalse(packet.couldHaveBeenMutated());
  }
}

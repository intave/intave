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

package de.jpx3.intave.check;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.IntTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.network.Filter;
import de.jpx3.intave.check.network.filter.CommandFilter;
import de.jpx3.intave.check.network.filter.HealthFilter;
import de.jpx3.intave.command.TestCommandRegistration;
import de.jpx3.intave.command.stages.CheckStage;
import de.jpx3.intave.config.ConfigurationService;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.EntityTracker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.*;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import de.jpx3.intave.version.MinecraftVersion;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.TRUSTED_TAG;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.encodePayload;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.share.PlayerInfoAction.*;
import static de.jpx3.intave.version.MinecraftVersions.*;
import static org.junit.jupiter.api.Assertions.*;

final class FilterSubscriptionTest {
  private final CheckLinker linker = new CheckLinker();
  private NativeFeedbackTestSupport modules;
  private final List<String> kicks = new ArrayList<>();
  private final YamlConfiguration settings = new YamlConfiguration();
  private IntavePlugin plugin;
  private IntavePlugin previousPlugin;
  private Server previousServer;
  private Player viewer;
  private User user;
  private int protocol = 47;
  private boolean permitted;
  private Set<String> permissionNodes = Set.of();
  private CommandFilter.Metadata commandMetadata = new CommandFilter.Metadata();

  @BeforeEach
  void setUp() throws Exception {
    modules = new NativeFeedbackTestSupport();
    modules.register(modules.linker);
    MinecraftVersion.setCurrent(VER1_8_0);
    previousServer = Bukkit.getServer();
    viewer = player("Alice", 1);
    Player hidden = player("Bob", 2);
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    field(Bukkit.class, "server").set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class[]{Server.class},
      (proxy, method, args) -> {
        if (method.getName().equals("getWorlds")) return List.of(world);
        if (method.getName().equals("getOnlinePlayers")) return List.of(viewer, hidden);
        return null;
      }));

    previousPlugin = IntavePlugin.singletonInstance();
    plugin = withoutConstructor(IntavePlugin.class);
    field(IntavePlugin.class, "singletonInstance").set(null, plugin);
    settings.set("check.filter.enabled", true);
    settings.set("check.filter.health", true);
    settings.set("check.filter.vanish", true);
    ConfigurationService config = new ConfigurationService();
    field(ConfigurationService.class, "configuration").set(config, settings);
    field(IntavePlugin.class, "configService").set(plugin, config);
    MetadataBundle meta = withoutConstructor(MetadataBundle.class);
    user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class[]{User.class}, (proxy, method, args) -> {
      switch (method.getName()) {
        case "player": return viewer;
        case "entityId": return viewer.getEntityId();
        case "hasPlayer": return true;
        case "protocolVersion": return protocol;
        case "meta": return meta;
        case "checkMetadata":
          assertEquals(CommandFilter.Metadata.class, args[0]);
          return commandMetadata;
        case "kick": kicks.add((String) args[0]); return null;
        default: throw new AssertionError(method);
      }
    });
    field(MetadataBundle.class, "protocol").set(meta, new ProtocolMetadata(user, protocol));
    ConnectionMetadata connection = new ConnectionMetadata(viewer);
    connection.playerProfileNames.put(viewer.getUniqueId(), viewer.getName());
    field(MetadataBundle.class, "connection").set(meta, connection);
  }

  @AfterEach
  void tearDown() throws Exception {
    modules.close();
    field(Bukkit.class, "server").set(null, previousServer);
    field(IntavePlugin.class, "singletonInstance").set(null, previousPlugin);
  }

  private Check linkFilter() {
    Check filter = new Filter(plugin);
    linker.linkPacketEventSubscriptions(List.of(filter));
    return filter;
  }

  @Test
  void healthFilterFollowsItsSettingOnEveryServerVersion() {
    for (MinecraftVersion version : List.of(VER1_8_0, VER1_19, VER1_19_3, VER1_21, VER26_3)) {
      MinecraftVersion.setCurrent(version);
      for (boolean enabled : List.of(false, true)) {
        settings.set("check.filter.health", enabled);
        Check filter = new Filter(plugin);
        assertEquals(enabled, filter.checkParts().stream().anyMatch(HealthFilter.class::isInstance));
      }
    }
  }

  @Test
  void enablingFilterAtRuntimeUsesProfilesDeliveredWhileDisabled() {
    settings.set("check.filter.enabled", false);
    Check filter = linkFilter();
    modules.linker.linkSubscriptionsIn(new EntityTracker());
    UUID id = UUID.randomUUID();
    MutablePlayerInfoPacket info = WirePackets.createPlayPacket(PLAYER_INFO, protocol);
    info.setActions(Set.of(ADD_PLAYER));
    info.setPlayerIds(List.of(id));
    PacketEventBus.dispatch(new PacketSendEvent(user, info));
    assertEquals("/iac", text(receive(CHAT_IN, "/iac")));

    filter.setEnabled(true);
    linker.linkPacketEventSubscriptions(List.of(filter));
    assertCommandHiderMarker(receive(CHAT_IN, "/iac"), "/iac");
    info.setActions(Set.of(UPDATE_LATENCY));
    info.setPlayerIds(List.of(UUID.randomUUID(), id));
    PacketEventBus.dispatch(new PacketSendEvent(user, info));
    assertEquals(List.of(id), info.playerIds());

    filter.setEnabled(false);
    info.setActions(Set.of(REMOVE_PLAYER));
    PacketEventBus.dispatch(new PacketSendEvent(user, info));
    assertEquals("/iac", text(receive(CHAT_IN, "/iac")));
    filter.setEnabled(true);
    info.setActions(Set.of(UPDATE_LATENCY));
    PacketSendEvent removedPlayerUpdate = new PacketSendEvent(user, info);
    PacketEventBus.dispatch(removedPlayerUpdate);
    assertTrue(removedPlayerUpdate.isCancelled());
  }

  @Test
  void tabKickWorkaroundKeepsOnlyHealthFiltering() {
    settings.set("command.fix-tab-kicks", true);
    Check filter = linkFilter();
    assertEquals(1, filter.checkParts().size());
    assertInstanceOf(HealthFilter.class, filter.checkParts().get(0));
  }

  @Test
  void preservesMountableEntityHealthEvenWithoutARider() {
    MinecraftVersion.setCurrent(VER26_3);
    protocol = 777;
    linkFilter();
    int entityId = 2;
    for (String name : List.of("Horse", "Pig", "Strider")) {
      EntityTypeData type = new EntityTypeData(name, null, 0, true, 0);
      user.meta().connection().enterEntity(Entity.create(entityId, type, false, protocol));
      assertEquals(40F, sendHealth(entityId, 40F), name);
      entityId++;
    }
  }

  @Test
  void masksOnlyOtherTrackedLivingEntitiesAcrossClientVersions() {
    MinecraftVersion.setCurrent(VER26_3);
    ConnectionMetadata connection = user.meta().connection();
    connection.enterEntity(new Entity(viewer.getEntityId(), new EntityTypeData("Player", null, 0, true, 0), true));
    connection.enterEntity(new Entity(2, new EntityTypeData("Sheep", null, 0, true, 0), false));
    connection.enterEntity(new Entity(3, new EntityTypeData("AreaEffectCloud", null, 0, false, 0), false));
    connection.enterEntity(new Entity(4, new EntityTypeData("WitherBoss", null, 0, true, 0), false));
    connection.enterEntity(new Entity(5, new EntityTypeData("Wither", null, 0, true, 0), false));
    connection.enterEntity(new Entity(6, new EntityTypeData("EnderDragon", null, 0, true, 0), false));
    connection.enterEntity(new Entity(7, new EntityTypeData("Sheep", null, 0, true, 0), false));
    connection.removeServerEntity(7);
    linkFilter();

    for (int client : List.of(47, 759, 761, 777)) {
      protocol = client;
      float masked = sendHealth(2, 40F);
      assertTrue(masked >= 1F && masked <= 20F);
      assertEquals(0F, sendHealth(2, 0F));
      for (int id : List.of(viewer.getEntityId(), 3, 4, 5, 6, 7, 8)) {
        assertEquals(40F, sendHealth(id, 40F));
      }
    }
  }

  private float sendHealth(int id, float health) {
    MutableEntityMetadataPacket packet = WirePackets.createPlayPacket(ENTITY_METADATA, protocol);
    packet.setEntityId(id);
    packet.setHealth(health);
    PacketEventBus.dispatch(new PacketSendEvent(user, packet));
    return packet.health();
  }

  @Test
  void redirectsChatAndCompletionRequestsWithTheSamePermissionRules() {
    settings.set("command.reroute./alerts", "/Intave Verbose");
    settings.set("command.reroute./blocked", "/Root");
    linkFilter();
    for (PacketType.Client type : List.of(CHAT_IN, TAB_COMPLETE_IN)) {
      permitted = false;
      assertCommandHiderMarker(receive(type, "  /AlErTs ON  "), "/intave");
      permitted = true;
      assertEquals("/Intave Verbose on", text(receive(type, "  /AlErTs ON  ")));
      assertFalse(receive(type, "  /blocked  ").dirty());
      assertFalse(receive(type, "  Hello  ").dirty());
    }
  }

  @Test
  void legacyShortcutsMatchTheTypedPrefixAndExactTargetPermission() {
    settings.set("command.reroute./alerts", "/intave alerts");
    settings.set("command.reroute./cps", "/intave cps");
    settings.set("command.reroute./stats", "/Intave:Iac clicks");
    settings.set("command.reroute./other", "/help");
    settings.set("command.reroute./bad", "/intave unknown");
    linkFilter();
    permissionNodes = Set.of("intave.command.history");
    receive(TAB_COMPLETE_IN, "/");
    assertEquals(List.of("/help"), suggestions("/help", "/alerts", "/cps").suggestions());
    permissionNodes = Set.of("intave.command.cps");
    receive(TAB_COMPLETE_IN, "/");
    assertEquals(List.of("/help", "/cps", "/stats"), suggestions("/help", "/cps").suggestions());
    receive(TAB_COMPLETE_IN, "/C");
    assertEquals(List.of("/clear", "/cps"), suggestions("/clear").suggestions());
    assertTrue(suggestions().suggestions().isEmpty());
    assertEquals("/cps", text(receive(TAB_COMPLETE_IN, "/cps")));
    assertEquals(List.of("/cps"), suggestions().suggestions());
    assertEquals("/intave cps ", text(receive(TAB_COMPLETE_IN, "/cps ")));
    assertEquals(List.of("Alice"), suggestions("Alice").suggestions());
    assertCommandHiderMarker(receive(TAB_COMPLETE_IN, "/alerts "), "/intave");
    assertEquals("/cpstest", text(receive(CHAT_IN, "/cpstest")));
    receive(TAB_COMPLETE_IN, "c");
    assertTrue(suggestions().suggestions().isEmpty());
  }

  @Test
  void commandTreeHidesExistingIntaveLabelsIncludingNamespacedRedirects() {
    linkFilter();
    for (int version : List.of(393, 758, 759, 777, 778)) {
      protocol = version;
      permissionNodes = Set.of("intave.trust.green");
      MutableCommandsPacket tree = serverCommands();
      assertTrue(tree.couldHaveBeenMutated());
      ByteBuf out = Unpooled.buffer();
      try {
        encodePayload(tree, out);
        assertEquals(7, VARINT.decode(out));
        assertEquals(0, out.readUnsignedByte());
        assertEquals(2, VARINT.decode(out));
        assertEquals(6, VARINT.decode(out)); // iac-tools
        assertEquals(2, VARINT.decode(out)); // help
        // Existing nodes retain their IDs even when they are no longer reachable from the root.
        ByteBuf originalNodes = Unpooled.buffer();
        try {
          writeServerNodes(originalNodes);
          assertEquals(originalNodes, out);
        } finally {
          originalNodes.release();
        }
      } finally {
        out.release();
      }

      permissionNodes = Set.of("intave.command.history");
      assertFalse(serverCommands().couldHaveBeenMutated());
    }
  }

  private MutableCommandsPacket serverCommands() {
    MutableCommandsPacket tree = roundTrip(CLIENTBOUND, COMMANDS, protocol, out -> {
      out.writeByte(7).writeByte(0).writeByte(6);
      for (int id : List.of(1, 6, 3, 4, 2, 5)) VARINT.encode(out, id);
      writeServerNodes(out);
    });
    PacketEventBus.dispatch(new PacketSendEvent(user, tree));
    return tree;
  }

  private void writeServerNodes(ByteBuf out) {
    for (String label : List.of("intave", "help", "iac", "Intave:Intave", "intave:iac", "iac-tools")) {
      if (label.contains(":")) out.writeByte(9).writeByte(0).writeByte(1);
      else out.writeByte(5).writeByte(0);
      VARINT_STRING.encode(out, label);
    }
    out.writeByte(0);
  }

  @Test
  void commandTreeAddsOnlyPermittedShortcutsAndKeepsExistingNodes() {
    CheckStage.singletonInstance();
    settings.set("command.reroute./enable", "/intave check enable");
    settings.set("command.reroute./disable", "/intave check disable");
    settings.set("command.reroute./help", "/iac check");
    settings.set("command.reroute./unknown", "/intave check missing");
    linkFilter();
    for (int version : List.of(393, 758, 759, 777, 778)) {
      protocol = version;
      permissionNodes = Set.of("intave.command.history");
      assertFalse(commandTree().couldHaveBeenMutated());
      permissionNodes = Set.of("intave.command.check.enable");
      MutableCommandsPacket tree = commandTree();
      ByteBuf out = Unpooled.buffer();
      try {
        encodePayload(tree, out);
        assertEquals(4, VARINT.decode(out));
        assertEquals(0, out.readUnsignedByte());
        assertEquals(2, VARINT.decode(out));
        assertEquals(1, VARINT.decode(out));
        assertEquals(2, VARINT.decode(out));
        assertEquals(5, out.readUnsignedByte());
        assertEquals(0, VARINT.decode(out));
        assertEquals("help", VARINT_STRING.decode(out));
        assertEquals(5, out.readUnsignedByte());
        assertEquals(1, VARINT.decode(out));
        assertEquals(3, VARINT.decode(out));
        assertEquals("enable", VARINT_STRING.decode(out));
        assertEquals(22, out.readUnsignedByte());
        assertEquals(0, VARINT.decode(out));
        assertEquals("args", VARINT_STRING.decode(out));
        if (version >= 778) {
          assertEquals(20, VARINT.decode(out));
          assertEquals(0, VARINT.decode(out));
        } else {
          if (version < 759) assertEquals("brigadier:string", VARINT_STRING.decode(out));
          else assertEquals(5, VARINT.decode(out));
          assertEquals(2, VARINT.decode(out));
          assertEquals("minecraft:ask_server", VARINT_STRING.decode(out));
        }
        assertEquals(0, VARINT.decode(out));
        assertFalse(out.isReadable());
      } finally {
        out.release();
      }
    }
  }

  private MutableCommandsPacket commandTree() {
    MutableCommandsPacket tree = roundTrip(CLIENTBOUND, COMMANDS, protocol, out -> {
      out.writeByte(2).writeByte(0).writeByte(1).writeByte(1);
      out.writeByte(5).writeByte(0);
      VARINT_STRING.encode(out, "help");
      out.writeByte(0);
    });
    PacketEventBus.dispatch(new PacketSendEvent(user, tree));
    return tree;
  }

  @Test
  void emptyCompletionReplyReplacesJustTheTypedCommandName() {
    settings.set("command.reroute./alerts", "/intave alerts");
    linkFilter();
    protocol = 759;
    permissionNodes = Set.of("intave.alert.receive");
    for (String input : List.of("/al", "al")) {
      request(12, input);
      MutableTabCompleteResponsePacket packet = roundTrip(CLIENTBOUND, TAB_COMPLETE_OUT, protocol,
        out -> out.writeByte(12).writeByte(0).writeByte(0).writeByte(0));
      PacketEventBus.dispatch(new PacketSendEvent(user, packet));
      assertEquals(List.of("alerts"), packet.suggestions());
      assertEquals(input.indexOf('a'), packet.replacementStart());
      assertEquals(2, packet.replacementLength());
    }
  }

  @Test
  void rewrittenRequestsKeepTheClientRangeAndRecheckAccessOnReply() {
    settings.set("command.reroute./cps", "/intave cps");
    settings.set("command.reroute./longshortcut", "/iac cps");
    linkFilter();
    protocol = 777;
    permissionNodes = Set.of("intave.command.cps");
    assertEquals("/intave cps Al", request(3, "/CpS Al"));
    assertEquals("iac cps Al", request(4, "longshortcut Al"));
    assertEquals("longshortcut ".length(), response(4, "iac cps ".length()).replacementStart());
    MutableTabCompleteResponsePacket reply = response(3, "/intave cps ".length());
    ByteBuf out = Unpooled.buffer();
    try {
      encodePayload(reply, out);
      assertEquals(3, VARINT.decode(out));
      assertEquals("/cps ".length(), VARINT.decode(out));
      assertEquals(2, VARINT.decode(out));
      assertEquals(1, VARINT.decode(out));
      assertEquals("Alice", VARINT_STRING.decode(out));
      assertTrue(out.readBoolean());
      assertEquals(new StringTag("tooltip"), TRUSTED_TAG.decode(out));
      assertFalse(out.isReadable());
    } finally {
      out.release();
    }
    assertEquals("/intave cps ".length(), response(3, "/intave cps ".length()).replacementStart());
    request(5, "/c");
    assertEquals(List.of("Alice", "cps"), response(5, 1).suggestions());
    request(6, "/cps ");
    permissionNodes = Set.of("intave.command.history");
    assertTrue(response(6, "/intave cps ".length()).suggestions().isEmpty());
  }

  private String request(int id, String input) {
    Packet packet = roundTrip(SERVERBOUND, TAB_COMPLETE_IN, protocol, out -> {
      VARINT.encode(out, id);
      VARINT_STRING.encode(out, input);
    });
    PacketReceiveEvent event = new PacketReceiveEvent(user, packet);
    PacketEventBus.dispatch(event);
    return text(event);
  }

  private MutableTabCompleteResponsePacket response(int id, int start) {
    MutableTabCompleteResponsePacket packet = roundTrip(CLIENTBOUND, TAB_COMPLETE_OUT, protocol, out -> {
      VARINT.encode(out, id);
      VARINT.encode(out, start);
      VARINT.encode(out, 2);
      VARINT.encode(out, 1);
      VARINT_STRING.encode(out, "Alice");
      out.writeBoolean(true);
      TRUSTED_TAG.encode(out, new StringTag("tooltip"));
    });
    PacketEventBus.dispatch(new PacketSendEvent(user, packet));
    return packet;
  }

  @Test
  void renamedCommandReplacesOldLabelsAndOverridesItsOwnShortcut() throws Exception {
    try (var registration = new TestCommandRegistration("cps")) {
      settings.set("command.reroute./alerts", "/intave alerts");
      settings.set("command.reroute./cps", "/intave cps");
      linkFilter();
      assertCommandHiderMarker(receive(CHAT_IN, "/CPS info Ava"), "/cps");
      assertCommandHiderMarker(receive(CHAT_IN, "/alerts"), "/cps");
      assertCommandHiderMarker(receive(TAB_COMPLETE_IN, "/intave:cps info "), "/intave:cps");
      assertEquals("/intave info Ava", text(receive(CHAT_IN, "/intave info Ava")));
      assertEquals(List.of("/intave", "/iac"), suggestions("/cps", "/intave:cps", "/intave", "/iac").suggestions());
      permitted = true;
      assertEquals("/cps info Ava", text(receive(CHAT_IN, "/cps info Ava")));
      assertEquals("/cps alerts", text(receive(CHAT_IN, "/alerts")));
      protocol = 777;
      assertEquals("cps alerts Al", request(5, "alerts Al"));
      assertEquals("alerts ".length(), response(5, "cps alerts ".length()).replacementStart());
    }
  }

  @Test
  void commandAliasesAreVisibleWithOnlyOneActionPermission() {
    linkFilter();
    permissionNodes = Set.of("intave.command.history");
    for (String command : List.of("/intave history", "/iac logs", "/intave:iac logs", "/intave:intave history")) {
      assertEquals(command, text(receive(CHAT_IN, command)));
    }
    assertEquals(List.of("/iac", "/intave"), suggestions("/iac", "/intave").suggestions());

    permissionNodes = Set.of("intave.trust.green");
    assertCommandHiderMarker(receive(CHAT_IN, "/intave:iac logs"), "/intave:iac");
    assertEquals(List.of("/iac-tools", "iac"),
      suggestions("/iac", "/intave", "/intave:iac", "intave:iac", "/Intave:Intave", "/iac-tools", "iac").suggestions());
    assertEquals("/iac-tools", text(receive(CHAT_IN, "/iac-tools")));
  }

  @Test
  void commandHiderNoticesPrecedeRewritesAndShareARollingSecondAcrossPlayers() {
    AtomicLong now = new AtomicLong();
    List<String> notices = new ArrayList<>();
    MutableChatInPacket chat = WirePackets.createPlayPacket(CHAT_IN, protocol);
    Logger logger = new Logger("test", null) {
      @Override public void info(String message) {
        assertEquals("/iac", chat.text());
        assertTrue(message.contains("commandhider"));
        notices.add(message);
      }
    };
    CommandFilter filter = new CommandFilter(new Filter(plugin), null, logger, now::get);
    chat.setText("/iac");
    permitted = true;
    filter.receiveChat(user, chat);
    assertTrue(notices.isEmpty());
    permitted = false;
    for (int i = 0; i < 25; i++) {
      if (i == 10) {
        commandMetadata = new CommandFilter.Metadata();
        viewer = player("Charlie", 3);
        now.set(TimeUnit.MILLISECONDS.toNanos(500));
      }
      chat.setText("/iac");
      filter.receiveChat(user, chat);
      assertTrue(chat.text().startsWith("/iaccommandhider#"));
      assertEquals(Math.min(i + 1, 20), notices.size());
    }
    now.set(TimeUnit.SECONDS.toNanos(1));
    for (int i = 0; i < 11; i++) {
      chat.setText("/iac");
      filter.receiveChat(user, chat);
    }
    assertEquals(30, notices.size());
  }

  @Test
  void restoresEachCommandLabelIncludingNamespacedAliasesAndRerouteTargets() {
    settings.set("command.reroute./stats", "/Intave:Iac clicks");
    linkFilter();
    protocol = 764;
    for (String label : List.of("iac", "intave", "intave:iac", "intave:intave")) {
      String marker = assertCommandHiderMarker(receiveCommand(CHAT_COMMAND, label + " logs", false), label);
      assertCommandHiderMarker(receive(TAB_COMPLETE_IN, "/" + label + " "), "/" + label);
      PacketSendEvent event = chatJson("\"Unknown /" + marker + "\"", 1);
      assertEquals("\"Unknown /" + label + "\"", ((MutableOutboundChat) event.packet()).message().json());
    }
    assertCommandHiderMarker(receive(TAB_COMPLETE_IN, "stats "), "intave:iac");
    assertCommandHiderMarker(receiveCommand(CHAT_COMMAND, "stats Alice", false), "intave:iac");
  }

  @Test
  void onlyActiveCommandHiderMarkersForThisPlayerAreRewrittenInSystemChat() throws Exception {
    linkFilter();
    String first = assertCommandHiderMarker(receive(CHAT_IN, "/iac"), "/iac");
    String second = assertCommandHiderMarker(receive(CHAT_IN, "/intave"), "/intave");
    assertNotEquals(first, second);
    String other = first.replaceFirst("#", "#0");
    String json = "{\"text\":\"Unknown /" + first + "\",\"extra\":[{\"color\":\"red\",\"text\":\"" + second
      + " " + other + "\",\"clickEvent\":{\"action\":\"suggest_command\",\"value\":\"/" + first + "\"}}]}";

    CommandFilter.Metadata owner = commandMetadata;
    commandMetadata = new CommandFilter.Metadata();
    assertFalse(chatJson(json, 1).dirty());
    commandMetadata = owner;
    assertFalse(chatJson(json, 0).dirty());
    for (int version : List.of(47, 758, 759, 760, 764)) {
      protocol = version;
      assertFalse(chatJson(json, 2).dirty());
      assertFalse(chatJson("\"" + other + "\"", 1).dirty());
      PacketSendEvent event = chatJson(json, 1);
      assertTrue(event.dirty());
      assertEquals(json.replace(first, "iac").replace(second, "intave"),
        ((MutableOutboundChat) event.packet()).message().json());
    }

    @SuppressWarnings("unchecked")
    Map<String, Long> markers = (Map<String, Long>) field(CommandFilter.Metadata.class, "commandHiderMarkers").get(owner);
    markers.put(first, System.nanoTime() - TimeUnit.SECONDS.toNanos(10));
    assertFalse(chatJson("\"" + first + "\"", 1).dirty());
    assertTrue(chatJson("\"" + second + "\"", 1).dirty());
  }

  private PacketSendEvent chatJson(String json, int position) {
    Packet packet = roundTrip(CLIENTBOUND, protocol < 759 ? CHAT_OUT : SYSTEM_CHAT, protocol, out -> {
      VARINT_STRING.encode(out, json);
      if (protocol >= 760) out.writeBoolean(position == 2);
      else if (protocol == 759) VARINT.encode(out, position);
      else {
        out.writeByte(position);
        if (protocol >= 735) out.writeZero(16);
      }
    });
    PacketSendEvent event = new PacketSendEvent(user, packet);
    PacketEventBus.dispatch(event);
    return event;
  }

  @Test
  void systemChatRetainsTypedNbtWhenRestoringTheCommandName() {
    linkFilter();
    protocol = 777;
    String marker = assertCommandHiderMarker(receiveCommand(CHAT_COMMAND, "iac", false), "iac");
    CompoundTag component = new CompoundTag();
    component.put("translate", new StringTag("commands.generic.unknown"));
    component.put("with", new ListTag<>(List.of(new StringTag("/" + marker))));
    component.put("extraData", new IntTag(17));
    Packet packet = roundTrip(CLIENTBOUND, SYSTEM_CHAT, protocol, out -> {
      TRUSTED_TAG.encode(out, component);
      out.writeBoolean(false);
    });
    PacketEventBus.dispatch(new PacketSendEvent(user, packet));
    ByteBuf out = Unpooled.buffer();
    try {
      encodePayload(packet, out);
      component.put("with", new ListTag<>(List.of(new StringTag("/iac"))));
      assertEquals(component, TRUSTED_TAG.decode(out));
      assertFalse(out.readBoolean());
      assertFalse(out.isReadable());
    } finally {
      out.release();
    }
  }

  @Test
  void clearsAndCancelsInvalidChatAndCommands() {
    linkFilter();
    assertFalse(receive(CHAT_IN, "hello").isCancelled());
    String lookup = "${date:today}";
    assertFalse(receive(TAB_COMPLETE_IN, lookup).isCancelled());
    var event = receive(CHAT_IN, lookup);
    assertTrue(event.isCancelled());
    assertEquals("", text(event));
    assertEquals("", text(receive(CHAT_IN, lookup, true)));
    assertEquals(List.of("Invalid message", "Invalid message"), kicks);
    for (MinecraftVersion server : List.of(VER1_8_0, VER26_2)) {
      MinecraftVersion.setCurrent(server);
      protocol = 760;
      assertTrue(receiveCommand(CHAT_COMMAND, "say " + lookup, true).isCancelled());
      protocol = 776;
      assertTrue(receiveCommand(CHAT_COMMAND, "say " + lookup, false).isCancelled());
      assertTrue(receiveCommand(CHAT_COMMAND_SIGNED, "say " + lookup, true).isCancelled());
    }
  }

  @Test
  void filtersLegacySuggestionsByPermissionAndVisiblePlayers() {
    MinecraftVersion.setCurrent(VER26_2);
    linkFilter();
    assertEquals(List.of("Alice", "Bobcat", "Alice"), suggestions("Bob", "Alice", "/iac", "Bobcat", "/intave", "Alice").suggestions());
    permitted = true;
    assertEquals(List.of("/iac", "Alice"), suggestions("Bob", "/iac", "Alice").suggestions());
    assertFalse(suggestions("Alice", "Bobcat").couldHaveBeenMutated());
    assertTrue(suggestions("Bob").suggestions().isEmpty());
  }

  @Test
  void filtersMixedVersionCommandsOnTheClientWire() {
    settings.set("command.reroute./msg", "/intave verbose");
    linkFilter();
    for (MinecraftVersion server : List.of(VER1_8_0, VER1_19, VER26_2)) {
      MinecraftVersion.setCurrent(server);
      for (int client : List.of(47, 340, 393, 758)) {
        protocol = client;
        assertCommandHiderMarker(receive(CHAT_IN, "/iac"), "/iac");
        assertCommandHiderMarker(receive(TAB_COMPLETE_IN, "/iac"), "/iac");
        if (client < 393) assertEquals("iac", text(receive(TAB_COMPLETE_IN, "iac")));
        else assertCommandHiderMarker(receive(TAB_COMPLETE_IN, "iac"), "iac");
      }
      for (int client : List.of(759, 760, 761, 765, 766, 770, 776, 777)) {
        protocol = client;
        assertCommandHiderMarker(receive(TAB_COMPLETE_IN, "iac"), "iac");
        assertCommandHiderMarker(receive(TAB_COMPLETE_IN, "/intave "), "/intave");
        var signedType = client < 766 ? CHAT_COMMAND : CHAT_COMMAND_SIGNED;
        if (client >= 766) assertCommandHiderMarker(receiveCommand(CHAT_COMMAND, "iac", false), "iac");
        assertCommandHiderMarker(receiveCommand(signedType, "iac", false), "iac");
        assertFalse(receiveCommand(signedType, "msg Alice hello", true).dirty());
        MutableChatInPacket chat = WirePackets.createPlayPacket(CHAT_IN, client);
        chat.setText("/iac");
        PacketEventBus.dispatch(new PacketReceiveEvent(user, chat));
        assertEquals("/iac", chat.text());
      }
      MutableTabCompleteResponsePacket packet = WirePackets.createPlayPacket(TAB_COMPLETE_OUT, protocol);
      packet.setSuggestions(List.of("iac", "help"));
      PacketEventBus.dispatch(new PacketSendEvent(user, packet));
      assertEquals(List.of("help"), packet.suggestions());
      protocol = 47;
      assertEquals(List.of("/help"), suggestions("/intave", "/help").suggestions());
    }
    protocol = 340;
    Packet assumed = roundTrip(SERVERBOUND, TAB_COMPLETE_IN, protocol, out -> {
      VARINT_STRING.encode(out, "iac");
      out.writeBoolean(true).writeBoolean(false);
    });
    PacketReceiveEvent event = new PacketReceiveEvent(user, assumed);
    PacketEventBus.dispatch(event);
    assertCommandHiderMarker(event, "iac");
  }

  private static String assertCommandHiderMarker(PacketReceiveEvent event, String expectedLabel) {
    String command = text(event);
    assertTrue(command.matches(expectedLabel + "commandhider#[a-f0-9-]+#"), command);
    return command.startsWith("/") ? command.substring(1) : command;
  }

  private PacketReceiveEvent receiveCommand(PacketType.Client type, String command, boolean signedArguments) {
    byte[] signingData = new byte[0];
    if (type == CHAT_COMMAND_SIGNED || protocol < 766) {
      ByteBuf tail = Unpooled.buffer();
      try {
        tail.writeLong(13).writeLong(27);
        VARINT.encode(tail, signedArguments ? 1 : 0);
        if (signedArguments) {
          VARINT_STRING.encode(tail, "message");
          if (protocol < 761) VARINT.encode(tail, 256);
          tail.writeZero(256);
        }
        if (protocol <= 760) {
          tail.writeBoolean(true);
          if (protocol == 760) tail.writeByte(0).writeBoolean(false);
        } else {
          tail.writeByte(2).writeMedium(7);
          if (protocol >= 770) tail.writeByte(11);
        }
        signingData = new byte[tail.readableBytes()];
        tail.readBytes(signingData);
      } finally {
        tail.release();
      }
    }
    byte[] tail = signingData;
    Packet packet = roundTrip(SERVERBOUND, type, protocol, out -> {
      VARINT_STRING.encode(out, command);
      out.writeBytes(tail);
    });
    PacketReceiveEvent event = new PacketReceiveEvent(user, packet);
    PacketEventBus.dispatch(event);
    ByteBuf encoded = Unpooled.buffer();
    try {
      encodePayload(packet, encoded);
      assertEquals(text(event), VARINT_STRING.decode(encoded));
      byte[] remaining = new byte[encoded.readableBytes()];
      encoded.readBytes(remaining);
      assertArrayEquals(tail, remaining);
    } finally {
      encoded.release();
    }
    return event;
  }

  @Test
  void translatedRootSuggestionsKeepTheirRangeAndNbtTooltips() {
    linkFilter();
    List<String> names = List.of("Alice", "intave", "iac", "intave:intave", "intave:iac", "iachelp", "Bob");
    for (int client : List.of(393, 764, 765, 776, 777)) {
      protocol = client;
      MinecraftVersion.setCurrent(client == 776 ? VER26_2 : VER1_8_0);
      for (int start : List.of(0, 1, 5)) {
        MutableTabCompleteResponsePacket packet = roundTrip(CLIENTBOUND, TAB_COMPLETE_OUT, client, out -> {
          VARINT.encode(out, 17);
          VARINT.encode(out, start);
          VARINT.encode(out, 2);
          VARINT.encode(out, names.size());
          for (String name : names) {
            VARINT_STRING.encode(out, name);
            out.writeBoolean(true);
            if (client < 765) VARINT_STRING.encode(out, "\"" + name + "\"");
            else TRUSTED_TAG.encode(out, new StringTag(name));
          }
        });
        PacketEventBus.dispatch(new PacketSendEvent(user, packet));
        List<String> expected = start == 5 ? names.subList(0, names.size() - 1) : List.of("Alice", "iachelp");
        assertEquals(expected, packet.suggestions());
        ByteBuf encoded = Unpooled.buffer();
        try {
          encodePayload(packet, encoded);
          assertEquals(17, VARINT.decode(encoded));
          assertEquals(start, VARINT.decode(encoded));
          assertEquals(2, VARINT.decode(encoded));
          assertEquals(expected.size(), VARINT.decode(encoded));
          for (String name : expected) {
            assertEquals(name, VARINT_STRING.decode(encoded));
            assertTrue(encoded.readBoolean());
            if (client < 765) assertEquals("\"" + name + "\"", VARINT_STRING.decode(encoded));
            else assertEquals(new StringTag(name), TRUSTED_TAG.decode(encoded));
          }
          assertFalse(encoded.isReadable());
        } finally {
          encoded.release();
        }
      }
    }
  }

  @Test
  void legacyTabCompletionMatchesNamesFromThePlayerListWithoutOnlineUuids() {
    protocol = 5;
    user.meta().protocol().setProtocolVersion(protocol);
    user.meta().connection().playerProfileNames.clear();
    modules.linker.linkSubscriptionsIn(new EntityTracker());
    linkFilter();
    for (boolean add : new boolean[]{true, false}) {
      MutablePlayerInfoPacket entry = roundTrip(CLIENTBOUND, PLAYER_INFO, 5, out -> {
        VARINT_STRING.encode(out, "Alice");
        out.writeBoolean(add).writeShort(20);
      });
      PacketEventBus.dispatch(new PacketSendEvent(user, entry));
      MutableTabCompleteResponsePacket packet = roundTrip(CLIENTBOUND, TAB_COMPLETE_OUT, 5, out -> {
        VARINT.encode(out, 2);
        VARINT_STRING.encode(out, "Alice");
        VARINT_STRING.encode(out, "Bob");
      });
      PacketEventBus.dispatch(new PacketSendEvent(user, packet));
      assertEquals(add ? List.of("Alice") : List.of(), packet.suggestions());
    }
  }

  @Test
  void tracksOnlyDeliveredPlayersAndPrunesUnknownUpdates() {
    modules.linker.linkSubscriptionsIn(new EntityTracker());
    linkFilter();
    UUID id = UUID.randomUUID();
    Set<UUID> shown = user.meta().connection().playerProfileNames.keySet();
    for (int version : List.of(47, 759, 760, 761, 765, 768, 769, 777)) {
      protocol = version;
      MutablePlayerInfoPacket packet = WirePackets.createPlayPacket(PLAYER_INFO, version);
      packet.setActions(Set.of(ADD_PLAYER));
      packet.setPlayerIds(List.of(id));
      PacketEventBus.dispatch(new PacketSendEvent(user, packet, true));
      assertFalse(shown.contains(id));
      PacketEventBus.dispatch(new PacketSendEvent(user, packet));
      assertTrue(shown.contains(id));
      packet.setActions(Set.of(UPDATE_LATENCY));
      packet.setPlayerIds(List.of(UUID.randomUUID(), id));
      PacketEventBus.dispatch(new PacketSendEvent(user, packet));
      assertEquals(List.of(id), packet.playerIds());
      packet.setPlayerIds(List.of(UUID.randomUUID()));
      PacketSendEvent unknown = new PacketSendEvent(user, packet);
      PacketEventBus.dispatch(unknown);
      assertTrue(unknown.isCancelled());
      if (version < 761) {
        packet.setActions(Set.of(REMOVE_PLAYER));
        packet.setPlayerIds(List.of(id));
        PacketEventBus.dispatch(new PacketSendEvent(user, packet));
      } else {
        MutablePlayerInfoRemovePacket removal = WirePackets.createPlayPacket(PLAYER_INFO_REMOVE, version);
        removal.setPlayerIds(List.of(UUID.randomUUID(), id));
        PacketEventBus.dispatch(new PacketSendEvent(user, removal, true));
        assertTrue(shown.contains(id));
        PacketEventBus.dispatch(new PacketSendEvent(user, removal));
        assertEquals(List.of(id), removal.playerIds());
      }
      assertFalse(shown.contains(id));
    }
  }

  private PacketReceiveEvent receive(PacketType.Client type, String text) {
    return receive(type, text, false);
  }

  private PacketReceiveEvent receive(PacketType.Client type, String text, boolean cancelled) {
    Packet packet = roundTrip(SERVERBOUND, type, protocol, out -> {
      if (type == TAB_COMPLETE_IN && protocol >= 393) VARINT.encode(out, 7);
      VARINT_STRING.encode(out, text);
      if (type == TAB_COMPLETE_IN && protocol < 393) {
        if (protocol >= 107) out.writeBoolean(false);
        out.writeBoolean(false);
      }
    });
    PacketReceiveEvent event = new PacketReceiveEvent(user, packet, cancelled);
    PacketEventBus.dispatch(event);
    return event;
  }

  private static String text(PacketReceiveEvent event) {
    return ((MutableTextual) event.packet()).text();
  }

  private MutableTabCompleteResponsePacket suggestions(String... names) {
    MutableTabCompleteResponsePacket packet = roundTrip(CLIENTBOUND, TAB_COMPLETE_OUT, 47, out -> {
      VARINT.encode(out, names.length);
      for (String name : names) VARINT_STRING.encode(out, name);
    });
    PacketEventBus.dispatch(new PacketSendEvent(user, packet));
    return packet;
  }

  private Player player(String name, int entityId) {
    UUID id = UUID.randomUUID();
    return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{Player.class}, (proxy, method, args) -> {
      switch (method.getName()) {
        case "getUniqueId": return id;
        case "getEntityId": return entityId;
        case "getName": return name;
        case "hasPermission": return permitted || permissionNodes.contains(args[0]);
        default: throw new AssertionError(method);
      }
    });
  }

  private static <T> T withoutConstructor(Class<T> type) throws Exception {
    return type.cast(ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(type, Object.class.getConstructor()).newInstance());
  }

  private static Field field(Class<?> type, String name) throws Exception {
    Field field = type.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}

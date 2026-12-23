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

package de.jpx3.intave.cloud;

import ac.intave.cloud.protocol.PacketRegistry;
import ac.intave.cloud.protocol.packets.ServerboundCommand;
import ac.intave.cloud.protocol.packets.base.ServerboundKeepAlive;
import ac.intave.cloud.protocol.packets.player.ClientboundPlayerInfoSuggestions;
import ac.intave.cloud.protocol.packets.player.ClientboundPlayerStoreGive;
import ac.intave.cloud.protocol.packets.player.ClientboundMessageChannels;
import ac.intave.cloud.protocol.packets.player.ServerboundSetMessageChannels;
import ac.intave.cloud.protocol.packets.player.ClientboundRequestPermissions;
import ac.intave.cloud.protocol.packets.player.ClientboundSetPlayerId;
import ac.intave.cloud.protocol.packets.player.ServerboundBroadcast;
import ac.intave.cloud.protocol.packets.player.ServerboundICER;
import ac.intave.cloud.protocol.packets.player.ServerboundMetadataUpdate;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerInfoRequest;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerInfoSuggest;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerLogin;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerLogout;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerPermissions;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerStoreGet;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerStoreSet;
import ac.intave.cloud.protocol.packets.sampling.ClientboundSetSamplingBufferSize;
import ac.intave.cloud.protocol.packets.sampling.ServerboundPassSample;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.gson.JsonObject;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.cloud.protocol.pipeline.StandardClientRetriever;
import de.jpx3.intave.cloud.request.CloudStorageGateaway;
import de.jpx3.intave.executor.BackgroundExecutors;
import de.jpx3.intave.executor.BackgroundExecutors.ExecutorType;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.command.PlayerInfoCompletion;
import de.jpx3.intave.command.stages.BaseStage;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.module.nayoro.OperationalMode;
import de.jpx3.intave.module.player.StorageLoader;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.immutable.TabCompleteResponsePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePacketTestSupport;
import de.jpx3.intave.module.tracker.player.SettingsTracker;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableClientSettingsPacket;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.payload.PayloadInWirePacket;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.MessageChannelSubscriptions;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.user.storage.PlayerStorage;
import de.jpx3.intave.user.storage.PlaytimeStorage;
import de.jpx3.intave.user.storage.Storages;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;

import static ac.intave.cloud.protocol.Direction.CLIENTBOUND;
import static ac.intave.cloud.protocol.Direction.SERVERBOUND;
import static de.jpx3.intave.user.permission.IntavePermissions.ALERT_RECEIVE;
import static org.junit.jupiter.api.Assertions.*;

final class CloudPlayerTest {
  private static final long PLAYER_ID = 4_294_967_296L;
  private final Cloud cloud = new Cloud();
  private final Session session = new Session(null);
  private final EmbeddedChannel channel = new EmbeddedChannel(new StandardClientRetriever(session));
  private final UUID uuid = UUID.randomUUID();
  private final MetadataBundle metadata = new MetadataBundle(null, null);
  private IntSupplier playerProtocol = () -> 771;
  private PlayerStorage storage = Storages.emptyPlayerStorageFor(uuid);
  private boolean loaded;
  private boolean receivesAlerts;
  private boolean infoAllowed;
  private Binding binding;
  private MessageChannelSubscriptions channels;
  private final List<String> messages = new ArrayList<>();
  private final Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{Player.class},
    (proxy, method, args) -> switch (method.getName()) {
      case "equals" -> proxy == args[0];
      case "getUniqueId" -> uuid;
      case "getName" -> "Alice";
      case "getAddress" -> new InetSocketAddress("127.0.0.1", 25565);
      case "getEntityId" -> 1024;
      case "isOnline" -> true;
      case "isOp" -> false;
      case "getEffectivePermissions" -> Set.of();
      case "hasPermission" -> receivesAlerts && ALERT_RECEIVE.equals(args[0])
        || infoAllowed && Set.of("intave.command.info", "intave.command.history").contains(args[0]);
      default -> throw new AssertionError(method);
    });
  private final User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class[]{User.class},
    (proxy, method, args) -> switch (method.getName()) {
      case "id" -> uuid;
      case "binding" -> binding;
      case "meta" -> metadata;
      case "applyMessageChannels" -> {
        channels.apply((long) args[0], (Set<String>) args[1]);
        yield null;
      }
      case "transmitCloudPacket" -> {
        cloud.sendPlayerPacket((User) proxy, (java.util.function.LongFunction) args[0]);
        yield null;
      }
      case "toggleReceive" -> {
        channels.toggle((MessageChannel) args[0]);
        yield null;
      }
      case "receives" -> channels.active((MessageChannel) args[0]) && player.hasPermission(((MessageChannel) args[0]).permission());
      case "player" -> player;
      case "hasPlayer" -> true;
      case "protocolVersion" -> playerProtocol.getAsInt();
      case "sendMessage" -> messages.add((String) args[0]);
      case "mainStorage" -> storage;
      case "storageLoaded" -> loaded;
      case "notifyStorageLoadSubscribers" -> loaded = true;
      case "unregister" -> null;
      default -> throw new AssertionError(method);
    });
  private Map<ExecutorType, ExecutorService> executors;
  private ExecutorService previousExecutor;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void connect() throws ReflectiveOperationException {
    executors = (Map<ExecutorType, ExecutorService>) field(BackgroundExecutors.class, "executorServices").get(null);
    previousExecutor = executors.put(ExecutorType.IN_TIME, MoreExecutors.newDirectExecutorService());
    channels = new MessageChannelSubscriptions(user);
    cloud.configInit(new YamlConfiguration());
    field(Cloud.class, "session").set(cloud, session);
    field(Session.class, "channel").set(session, channel);
    field(Session.class, "started").setBoolean(session, true);
    for (var direction : List.of(CLIENTBOUND, SERVERBOUND)) {
      var names = PacketRegistry.packetNamesOf(direction);
      session.protocol().overrideAvailablePackets(direction, names);
      session.protocol().overridePacketIds(direction, new ArrayList<>(names));
    }
    UserRepository.manuallyRegisterUser(player, user);
    session.setUserId(uuid, PLAYER_ID);
  }

  @AfterEach
  void disconnect() {
    channels.unregister();
    UserRepository.unregisterUser(player);
    executors.remove(ExecutorType.IN_TIME).shutdown();
    if (previousExecutor != null) {
      executors.put(ExecutorType.IN_TIME, previousExecutor);
    }
    channel.pipeline().remove(StandardClientRetriever.class);
    channel.finishAndReleaseAll();
  }

  @Test
  void infoCommandAndCompletionReachTheCloudAndOnlyTheNewestTransactionIsAnswered() throws Exception {
    var server = field(Bukkit.class, "server");
    var previous = Bukkit.getServer();
    var executor = field(Synchronizer.class, "synchronizationExecutor");
    var previousExecutor = executor.get(null);
    var singleton = field(IntavePlugin.class, "singletonInstance");
    var previousPlugin = singleton.get(null);
    var tasks = new ArrayList<Runnable>();
    var scheduler = (BukkitScheduler) Proxy.newProxyInstance(BukkitScheduler.class.getClassLoader(),
      new Class[]{BukkitScheduler.class}, (proxy, method, args) -> {
        assertEquals("scheduleSyncDelayedTask", method.getName());
        tasks.add((Runnable) args[1]);
        return tasks.size();
      });
    var wire = new EmbeddedChannel();
    try (var modules = new NativeFeedbackTestSupport()) {
      wire.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
      wire.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
      binding = Binding.bind(wire);
      field(Binding.class, "user").set(binding, user);
      field(Binding.class, "connectionState").set(binding, ConnectionState.PLAY);
      field(Binding.class, "protocolVersion").setInt(binding, 771);
      var plugin = pluginWithCloud();
      singleton.set(null, plugin);
      server.set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class[]{Server.class},
        (proxy, method, args) -> method.getName().equals("getScheduler") ? scheduler : null));
      executor.set(null, (Executor) Runnable::run);
      var completions = new PlayerInfoCompletion();
      completions.setPlugin(plugin);
      modules.register(completions);
      modules.linker.linkSubscriptionsIn(completions);

      assertFalse(complete(1, "/intave info Ste"));
      infoAllowed = true;
      assertFalse(complete(2, "/intave info St"));
      assertTrue(complete(3, "/intave info Ste"));
      assertTrue(complete(4, "/intave info Stev"));
      assertNull(channel.readOutbound());
      tasks.get(0).run();
      assertNull(channel.readOutbound());
      tasks.get(1).run();
      var request = assertInstanceOf(ServerboundPlayerInfoSuggest.class, channel.readOutbound());
      assertEquals("Stev", request.prefix());
      channel.writeInbound(new ClientboundPlayerInfoSuggestions(PLAYER_ID, UUID.randomUUID(), List.of("Steve")));
      assertNull(wire.readOutbound());
      channel.writeInbound(new ClientboundPlayerInfoSuggestions(PLAYER_ID, request.requestUuid(), List.of("Steve")));
      wire.runPendingTasks();
      var encoded = assertInstanceOf(ByteBuf.class, wire.readOutbound());
      try {
        TabCompleteResponsePacket reply = WirePackets.decodePacket(PacketDirection.CLIENTBOUND, ConnectionState.PLAY, 771, encoded);
        assertEquals(4, reply.transactionId());
        assertEquals("/intave info ".length(), reply.replacementStart());
        assertEquals(4, reply.replacementLength());
        assertEquals(List.of("Steve"), reply.suggestions());
      } finally {
        encoded.release();
      }
      tasks.get(2).run();
      assertNull(wire.readOutbound());
      BaseStage.singletonInstance().execute(player, "info Steve 151 37");
      var info = assertInstanceOf(ServerboundPlayerInfoRequest.class, channel.readOutbound());
      assertEquals(PLAYER_ID, info.playerId());
      assertEquals("Steve", info.query());
      assertEquals(151, info.targetId());
      assertEquals(37, info.sessionId());
    } finally {
      if (binding != null) binding.close();
      wire.finishAndReleaseAll();
      server.set(null, previous);
      singleton.set(null, previousPlugin);
      executor.set(null, previousExecutor);
    }
  }

  private boolean complete(int transaction, String input) {
    var packet = WirePacketTestSupport.roundTrip(PacketDirection.SERVERBOUND, PacketType.Client.TAB_COMPLETE_IN, 771, out -> {
      ByteBufStreamCodecs.VARINT.encode(out, transaction);
      ByteBufStreamCodecs.VARINT_STRING.encode(out, input);
    });
    var event = new PacketReceiveEvent(user, packet);
    PacketEventBus.dispatch(event);
    return event.isCancelled();
  }

  @Test
  void infoUsesTheViewerIdAndOnlyNegotiatedPackets() {
    assertTrue(cloud.requestPlayerInfo(user, "Offline", 11, 42));
    var info = assertInstanceOf(ServerboundPlayerInfoRequest.class, channel.readOutbound());
    assertEquals(PLAYER_ID, info.playerId());
    assertEquals("Offline", info.query());
    assertEquals(11, info.targetId());
    assertEquals(42, info.sessionId());
    assertTrue(info.hasIdempotencyToken());
    assertTrue(cloud.canSuggestPlayerInfo(user));
    var request = UUID.randomUUID();
    cloud.suggestPlayerInfo(user, request, "Off");
    var suggestion = assertInstanceOf(ServerboundPlayerInfoSuggest.class, channel.readOutbound());
    assertEquals(PLAYER_ID, suggestion.playerId());
    assertEquals(request, suggestion.requestUuid());
    assertEquals("Off", suggestion.prefix());

    session.protocol().overrideAvailablePackets(SERVERBOUND, Set.of("HELLO"));
    assertFalse(cloud.requestPlayerInfo(user, "Offline", 0, 0));
    assertFalse(cloud.canSuggestPlayerInfo(user));
    cloud.suggestPlayerInfo(user, request, "Off");
    assertNull(channel.readOutbound());
  }

  @Test
  void cloudSeesReceivePermissionEvenWhenTheProviderDoesNotEnumerateIt() throws ReflectiveOperationException {
    Field executor = field(Synchronizer.class, "synchronizationExecutor");
    Object previous = executor.get(null);
    try {
      executor.set(null, (Executor) Runnable::run);
      receivesAlerts = true;
      channel.writeInbound(new ClientboundRequestPermissions(PLAYER_ID, UUID.randomUUID()));
      var granted = assertInstanceOf(ServerboundPlayerPermissions.class, channel.readOutbound());
      assertEquals(List.of(ALERT_RECEIVE), granted.permissions());

      receivesAlerts = false;
      channel.writeInbound(new ClientboundRequestPermissions(PLAYER_ID, UUID.randomUUID()));
      var revoked = assertInstanceOf(ServerboundPlayerPermissions.class, channel.readOutbound());
      assertTrue(revoked.permissions().isEmpty());
    } finally {
      executor.set(null, previous);
    }
  }

  @Test
  void alertRecipientsFollowLocalTogglesBeforeLoginAndLogout() {
    var recipients = MessageChannel.ALERTS.receivers();
    assertTrue(recipients.contains(player));
    user.toggleReceive(MessageChannel.ALERTS);
    assertFalse(recipients.contains(player));
    user.toggleReceive(MessageChannel.ALERTS);
    assertTrue(recipients.contains(player));
    channels.unregister();
    assertFalse(recipients.contains(player));
    assertNull(channel.readOutbound());
  }

  @Test
  void lateSnapshotsCannotResubscribeAPlayerAfterLogout() {
    var snapshot = new ClientboundMessageChannels(PLAYER_ID, Set.of("debug_ping"));
    channel.writeInbound(snapshot);
    assertTrue(MessageChannel.DEBUG_PING.receivers().contains(player));
    channels.unregister();
    channel.writeInbound(snapshot);
    assertFalse(MessageChannel.DEBUG_PING.receivers().contains(player));
    assertNull(channel.readOutbound());
  }

  @Test
  void togglingDuringLoginPreservesOtherSavedChannels() {
    user.toggleReceive(MessageChannel.ALERTS);
    assertNull(channel.readOutbound());
    channel.writeInbound(new ClientboundMessageChannels(PLAYER_ID, Set.of("alerts", "debug_ping", "other")));
    var update = assertInstanceOf(ServerboundSetMessageChannels.class, channel.readOutbound());
    assertEquals(Set.of("debug_ping", "other"), update.active());
    assertFalse(channels.active(MessageChannel.ALERTS));
    assertTrue(channels.active(MessageChannel.DEBUG_PING));
    assertTrue(MessageChannel.DEBUG_PING.receivers().contains(player));
  }

  @Test
  void debugAndAlertsUseOneSubscriptionSetAndIgnoreEarlierReplies() {
    assertTrue(channels.active(MessageChannel.ALERTS));
    channel.writeInbound(new ClientboundMessageChannels(PLAYER_ID, Set.of("alerts", "violation_fine")));
    assertTrue(MessageChannel.VIOLATION_FINE.receivers().contains(player));
    assertNull(channel.readOutbound());
    user.toggleReceive(MessageChannel.DEBUG_PACKETS);
    var first = assertInstanceOf(ServerboundSetMessageChannels.class, channel.readOutbound());
    assertEquals(PLAYER_ID, first.playerId());
    assertTrue(first.hasIdempotencyToken());
    assertEquals(Set.of("alerts", "debug_packets", "violation_fine"), first.active());
    user.toggleReceive(MessageChannel.ALERTS);
    var second = assertInstanceOf(ServerboundSetMessageChannels.class, channel.readOutbound());
    assertEquals(Set.of("debug_packets", "violation_fine"), second.active());
    channel.writeInbound(new ClientboundMessageChannels(PLAYER_ID, first.active()));
    assertFalse(channels.active(MessageChannel.ALERTS));
    channel.writeInbound(new ClientboundMessageChannels(PLAYER_ID, second.active()));
    assertTrue(channels.active(MessageChannel.DEBUG_PACKETS));
    assertNull(channel.readOutbound());
    assertTrue(messages.isEmpty());
  }

  @Test
  void staffAlertsUseOnePermissionAndFallBackLocallyOnlyWhenNeeded() throws ReflectiveOperationException {
    Field server = field(Bukkit.class, "server");
    Server previous = Bukkit.getServer();
    server.set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class[]{Server.class},
      (proxy, method, args) -> List.of(player)));
    try {
      receivesAlerts = true;
      cloud.broadcastStaffAlert("&cAlice &4Protocol &7(banned)");
      var alert = assertInstanceOf(ServerboundBroadcast.class, channel.readOutbound());
      assertTrue(alert.hasIdempotencyToken());
      assertEquals(List.of("intave.alert.receive"), alert.requiredPermissions());
      assertEquals("Alice Protocol (banned)", alert.message().toPlainText());
      assertTrue(alert.message().toLegacyText().endsWith("§cAlice §4Protocol §7(banned)"));
      assertTrue(messages.isEmpty());

      session.protocol().overrideAvailablePackets(SERVERBOUND, Set.of("HELLO"));
      cloud.broadcastStaffAlert("&cAlice &4Movement &7(kicked)");
      field(Cloud.class, "session").set(cloud, null);
      cloud.broadcastStaffAlert("&cAlice &4Protocol &7(banned)");
      user.toggleReceive(MessageChannel.ALERTS);
      cloud.broadcastStaffAlert("Muted");
      user.toggleReceive(MessageChannel.ALERTS);
      receivesAlerts = false;
      cloud.broadcastStaffAlert("Permission revoked");
      assertEquals(List.of("§cAlice §4Movement §7(kicked)", "§cAlice §4Protocol §7(banned)"), messages);
      assertNull(channel.readOutbound());
    } finally {
      server.set(null, previous);
    }
  }

  @Test
  void repliesMatchPlayerAndKeyInRequestOrderIncludingMissingKeys() {
    List<JsonObject> results = new ArrayList<>();
    assertTrue(cloud.requestPlayerStore(user, "settings", results::add));
    assertTrue(cloud.requestPlayerStore(user, "settings", results::add));
    for (int i = 0; i < 2; i++) {
      var get = assertInstanceOf(ServerboundPlayerStoreGet.class, channel.readOutbound());
      assertEquals(PLAYER_ID, get.playerId());
      assertEquals("settings", get.key());
      assertTrue(get.hasIdempotencyToken());
    }
    channel.writeInbound(new ClientboundPlayerStoreGive(0, "settings", null));
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "another", null));
    assertTrue(results.isEmpty());
    JsonObject value = new JsonObject();
    value.addProperty("enabled", true);
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "settings", value));
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "settings", null));
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "settings", value));
    assertEquals(2, results.size());
    assertEquals(value, results.get(0));
    assertNull(results.get(1));
  }

  @Test
  void lateRepliesForExpiredReadsCannotCompleteANewerRead() {
    List<JsonObject> results = new ArrayList<>();
    assertTrue(cloud.requestPlayerStore(user, "settings", ignored -> fail("Expired request completed")));
    session.garbageCollectCallbacks(Long.MAX_VALUE);
    assertTrue(cloud.requestPlayerStore(user, "settings", ignored -> fail("Expired request completed")));
    session.garbageCollectCallbacks(Long.MAX_VALUE);
    assertTrue(cloud.requestPlayerStore(user, "settings", results::add));

    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "settings", new JsonObject()));
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "settings", null));
    assertTrue(results.isEmpty());
    JsonObject current = new JsonObject();
    current.addProperty("revision", 3);
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "settings", current));
    assertEquals(List.of(current), results);
  }

  @Test
  void expiredReadsDoNotBlockOtherKeysOrALaterLogin() {
    List<String> results = new ArrayList<>();
    assertTrue(cloud.requestPlayerStore(user, "settings", ignored -> fail("Expired request completed")));
    session.garbageCollectCallbacks(Long.MAX_VALUE);
    assertTrue(cloud.requestPlayerStore(user, "other", ignored -> results.add("other")));
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "other", null));
    session.sendUserLogout(user);
    session.setUserId(uuid, PLAYER_ID);
    assertTrue(cloud.requestPlayerStore(user, "settings", ignored -> results.add("new login")));
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "settings", null));
    assertEquals(List.of("other", "new login"), results);
  }

  private IntavePlugin pluginWithCloud() throws ReflectiveOperationException {
    var plugin = (IntavePlugin) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(IntavePlugin.class, Object.class.getConstructor()).newInstance();
    field(IntavePlugin.class, "cloud").set(plugin, cloud);
    return plugin;
  }

  private void assertMetadata(long id, String brand, String language) {
    var update = assertInstanceOf(ServerboundMetadataUpdate.class, channel.readOutbound());
    assertTrue(update.hasIdempotencyToken());
    assertEquals(id, update.playerId());
    assertEquals(brand, update.clientBrand());
    assertEquals(language, update.language());
  }

  @Test
  void onlyChangedSettingsSendFullMetadataForMappedPlayers() throws ReflectiveOperationException {
    var tracker = new SettingsTracker();
    tracker.setPlugin(pluginWithCloud());
    var brand = PayloadInWirePacket.of("minecraft:brand", new byte[]{6, 'f', 'a', 'b', 'r', 'i', 'c'});
    tracker.receivePayloadPacket(user, brand);
    assertEquals("en_US", metadata.protocol().locale());
    assertMetadata(PLAYER_ID, "fabric", "Unknown");
    tracker.receivePayloadPacket(user, brand);
    MutableClientSettingsPacket options = WirePackets.createPlayPacket(PacketType.Client.SETTINGS, 771);
    options.setLocale("en_US");
    tracker.receiveClientOptions(user, options);
    assertMetadata(PLAYER_ID, "fabric", "en_US");
    tracker.receiveClientOptions(user, options);
    assertNull(channel.readOutbound());
    options.setLocale("ja_jp");
    tracker.receiveClientOptions(user, options);
    assertMetadata(PLAYER_ID, "fabric", "ja_jp");
    session.sendUserLogout(user);
    assertInstanceOf(ServerboundPlayerLogout.class, channel.readOutbound());
    options.setLocale("de_de");
    tracker.receiveClientOptions(user, options);
    assertNull(channel.readOutbound());
  }

  private void withCloudLogin(Runnable test) throws ReflectiveOperationException {
    Field singleton = field(IntavePlugin.class, "singletonInstance");
    Object previousPlugin = singleton.get(null);
    Field version = field(MinecraftVersion.class, "currentVersion");
    Object previousVersion = version.get(null);
    try {
      singleton.set(null, pluginWithCloud());
      MinecraftVersion.setCurrent(new MinecraftVersion(1, 21, 6));
      session.removeUserId(user);
      test.run();
    } finally {
      singleton.set(null, previousPlugin);
      version.set(null, previousVersion);
    }
  }

  @Test
  void playerOnlineBeforeInjectionCanRegisterAndLoadStorage() throws ReflectiveOperationException {
    var client = new EmbeddedChannel();
    try {
      withCloudLogin(() -> {
        playerProtocol = () -> Binding.of(client).protocolVersion();
        metadata.protocol().setProtocolVersion(47);
        assertTrue(client.isActive());
        session.announceUser(user);
        var login = assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
        assertEquals(47, login.playerVersion());

        var loader = new StorageLoader();
        loader.setStorageGateway(new CloudStorageGateaway(cloud));
        loader.requestStorageFor(player);
        assertNull(channel.readOutbound());
        channel.writeInbound(new ClientboundSetPlayerId(login.identity(), PLAYER_ID));
        assertMetadata(PLAYER_ID, "Unknown", "Unknown");
        var get = assertInstanceOf(ServerboundPlayerStoreGet.class, channel.readOutbound());
        assertEquals(PLAYER_ID, get.playerId());
        channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, get.key(), null));
        assertTrue(loaded);

        session.clarifyUnknownPlayerId(user, PLAYER_ID);
        assertEquals(47, assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound()).playerVersion());
        assertMetadata(PLAYER_ID, "Unknown", "Unknown");
      });
    } finally {
      client.finishAndReleaseAll();
    }
  }

  @Test
  void missingBindingAndUnknownProtocolLeaveLoginRetryable() throws ReflectiveOperationException {
    var client = new EmbeddedChannel();
    try {
      withCloudLogin(() -> {
        playerProtocol = () -> Binding.of(client).protocolVersion();
        metadata.protocol().setProtocolVersion(-1);
        assertThrows(IllegalStateException.class, () -> session.announceUser(user));
        assertNull(channel.readOutbound());

        playerProtocol = () -> 771;
        session.announceUser(user);
        assertEquals(771, assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound()).playerVersion());
      });
    } finally {
      client.finishAndReleaseAll();
    }
  }

  @Test
  void eachLoginSendsLatestMetadataOnceAfterIdAssignment() throws ReflectiveOperationException {
    withCloudLogin(() -> {
      metadata.protocol().setProtocolVersion(47);
      for (long id : List.of(PLAYER_ID, PLAYER_ID + 1)) {
        session.announceUser(user);
        var login = assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
        assertEquals(771, login.playerVersion());
        if (id == PLAYER_ID) {
          metadata.protocol().setClientBrand("vanilla");
          metadata.protocol().setLocale("de_de");
          cloud.updatePlayerMetadata(user);
        }
        assertNull(channel.readOutbound());
        var assigned = new ClientboundSetPlayerId(login.identity(), id);
        channel.writeInbound(assigned);
        assertMetadata(id, "vanilla", "de_de");
        session.announceUser(user);
        assertNull(channel.readOutbound());
        session.clarifyUnknownPlayerId(user, id);
        assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
        assertMetadata(id, "vanilla", "de_de");
        assertNull(channel.readOutbound());
        session.sendUserLogout(user);
        assertInstanceOf(ServerboundPlayerLogout.class, channel.readOutbound());
      }
    });
  }

  @Test
  void rejoinBeforeFirstIdLoadsStorageOnlyForTheNewLogin() throws ReflectiveOperationException {
    withCloudLogin(() -> {
      StorageLoader loader = new StorageLoader();
      loader.setStorageGateway(new CloudStorageGateaway(cloud));
      session.announceUser(user);
      var first = assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
      loader.requestStorageFor(player);
      session.sendUserLogout(user);
      session.announceUser(user);
      loader.requestStorageFor(player);
      assertNull(channel.readOutbound());

      channel.writeInbound(new ClientboundSetPlayerId(first.identity(), PLAYER_ID));
      assertEquals(PLAYER_ID, assertInstanceOf(ServerboundPlayerLogout.class, channel.readOutbound()).playerId());
      var second = assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
      assertNull(channel.readOutbound());
      channel.writeInbound(new ClientboundSetPlayerId(second.identity(), PLAYER_ID + 1));
      assertMetadata(PLAYER_ID + 1, "Unknown", "Unknown");
      var get = assertInstanceOf(ServerboundPlayerStoreGet.class, channel.readOutbound());
      assertEquals(PLAYER_ID + 1, get.playerId());
      assertNull(channel.readOutbound());
      channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, get.key(), null));
      assertFalse(loaded);
      channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID + 1, get.key(), null));
      assertTrue(loaded);
    });
  }

  @Test
  void roundTripsPlayerStorageAndQueuesTheSaveBeforeLogout() {
    StorageLoader loader = new StorageLoader();
    loader.setStorageGateway(new CloudStorageGateaway(cloud));
    loader.requestStorageFor(player);
    var get = assertInstanceOf(ServerboundPlayerStoreGet.class, channel.readOutbound());
    loader.saveStorageFor(player);
    assertNull(channel.readOutbound(), "Do not replace a pending load with empty player data");
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, get.key(), null));
    assertTrue(loaded);
    storage.storageOf(PlaytimeStorage.class).incrementMinutesPlayedBy(23);
    loader.saveStorageFor(player);
    session.sendUserLogout(user);
    var set = assertInstanceOf(ServerboundPlayerStoreSet.class, channel.readOutbound());
    assertEquals(PLAYER_ID, set.playerId());
    assertEquals(get.key(), set.key());
    assertTrue(set.hasIdempotencyToken());
    assertInstanceOf(ServerboundPlayerLogout.class, channel.readOutbound());

    loaded = false;
    storage = Storages.emptyPlayerStorageFor(uuid);
    session.setUserId(uuid, PLAYER_ID + 1);
    loader.requestStorageFor(player);
    assertInstanceOf(ServerboundPlayerStoreGet.class, channel.readOutbound());
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID + 1, set.key(), set.value()));
    assertTrue(loaded);
    assertEquals(23, storage.storageOf(PlaytimeStorage.class).minutesPlayed());
  }

  @Test
  void logoutAndReassignmentDiscardOutstandingCallbacks() {
    List<JsonObject> results = new ArrayList<>();
    cloud.requestPlayerStore(user, "key", results::add);
    session.sendUserLogout(user);
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "key", null));
    session.setUserId(uuid, PLAYER_ID);
    cloud.requestPlayerStore(user, "key", results::add);
    session.setUserId(UUID.randomUUID(), PLAYER_ID);
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "key", null));
    assertTrue(results.isEmpty());
  }

  @Test
  void commandReportsAreAttestedAndIndependentOfStorageSettings() {
    YamlConfiguration settings = new YamlConfiguration();
    settings.set("check.cloud.features.storage", false);
    cloud.configInit(settings);
    assertFalse(cloud.requestPlayerStore(user, "key", ignored -> fail()));
    assertFalse(cloud.setPlayerStore(user, "key", new JsonObject()));
    cloud.reportCommandExecution(user, "warn %player%", "warn Alice", "physics", "thresholds");
    var report = assertInstanceOf(ServerboundICER.class, channel.readOutbound());
    assertTrue(report.hasIdempotencyToken());
    assertEquals(PLAYER_ID, report.playerId());
    assertEquals("warn %player%", report.rawCommand());
    assertEquals("warn Alice", report.command());
    assertEquals("physics", report.check());
    assertEquals("thresholds", report.threshold());
    assertNull(channel.readOutbound());
  }

  @Test
  void bufferPacketsChangeAnOpenRecordingWithoutLosingDataOrRestartingIt() throws Exception {
    var singleton = field(IntavePlugin.class, "singletonInstance");
    var previous = singleton.get(null);
    try (var modules = new NativeFeedbackTestSupport()) {
      singleton.set(null, pluginWithCloud());
      var nayoro = new Nayoro();
      modules.register(nayoro);
      var id = UUID.randomUUID();
      try (var output = nayoro.writeStreamFor(player, null, OperationalMode.CLOUD_TRANSMISSION, id)) {
        output.write(new byte[1024]);
        output.flush();
        assertNull(channel.readOutbound());
        channel.writeInbound(new ClientboundSetSamplingBufferSize(PLAYER_ID, 1024));
        output.flush();
        var first = assertInstanceOf(ServerboundPassSample.class, channel.readOutbound());
        assertEquals(id, first.transmissionId());
        assertEquals(0, first.sampleSubIndex());
        assertEquals(1024, first.data().remaining());
        channel.writeInbound(new ClientboundSetSamplingBufferSize(PLAYER_ID, 8192));
        output.write(new byte[1024]);
        output.flush();
        assertNull(channel.readOutbound());
        output.write(new byte[7168]);
        output.flush();
        var next = assertInstanceOf(ServerboundPassSample.class, channel.readOutbound());
        assertEquals(id, next.transmissionId());
        assertEquals(1, next.sampleSubIndex());
        assertEquals(8192, next.data().remaining());
      }
      var end = assertInstanceOf(ServerboundPassSample.class, channel.readOutbound());
      assertEquals(2, end.sampleSubIndex());
      assertFalse(end.data().hasRemaining());
      assertNull(channel.readOutbound());
    } finally {
      singleton.set(null, previous);
    }
  }

  @Test
  void cloudWritesRunOnTheBackgroundExecutorInSubmissionOrderAcrossLogout() throws Exception {
    List<Thread> writers = new ArrayList<>();
    channel.pipeline().addLast(new ChannelOutboundHandlerAdapter() {
      @Override
      public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
        writers.add(Thread.currentThread());
        context.write(message, promise);
      }
    });
    try (var worker = Executors.newSingleThreadExecutor()) {
      executors.put(ExecutorType.IN_TIME, worker).shutdown();
      CountDownLatch resume = new CountDownLatch(1);
      worker.submit(() -> {
        resume.await();
        return null;
      });
      try {
        assertTrue(cloud.sendCommand(user, "test"));
        cloud.reportCommandExecution(user, "warn %player%", "warn Alice", "physics", "thresholds");
        cloud.uploadSample(player, ByteBuffer.wrap(new byte[]{1}), UUID.randomUUID(), 0);
        assertTrue(cloud.setPlayerStore(user, "settings", new JsonObject()));
        session.sendUserLogout(user);
        session.setUserId(uuid, PLAYER_ID + 1);
        cloud.broadcastStaffAlert("alert");
        session.keepAliveTick();
        assertNull(channel.readOutbound());
      } finally {
        resume.countDown();
      }
      Thread sender = worker.submit(Thread::currentThread).get(5, TimeUnit.SECONDS);
      assertEquals(java.util.Collections.nCopies(7, sender), writers);
    }

    assertEquals(PLAYER_ID, assertInstanceOf(ServerboundCommand.class, channel.readOutbound()).playerId());
    assertEquals(PLAYER_ID, assertInstanceOf(ServerboundICER.class, channel.readOutbound()).playerId());
    assertEquals(PLAYER_ID, assertInstanceOf(ServerboundPassSample.class, channel.readOutbound()).playerId());
    assertEquals(PLAYER_ID, assertInstanceOf(ServerboundPlayerStoreSet.class, channel.readOutbound()).playerId());
    assertEquals(PLAYER_ID, assertInstanceOf(ServerboundPlayerLogout.class, channel.readOutbound()).playerId());
    assertInstanceOf(ServerboundBroadcast.class, channel.readOutbound());
    assertInstanceOf(ServerboundKeepAlive.class, channel.readOutbound());
    assertNull(channel.readOutbound());
  }

  @Test
  void heartbeatRespectsCommandReportRetryDelay() {
    cloud.reportCommandExecution(user, "warn %player%", "warn Alice", "physics", "thresholds");
    var report = assertInstanceOf(ServerboundICER.class, channel.readOutbound());
    UUID requestId = report.requestId();
    assertNotNull(requestId);

    session.retryMissedAttestations();

    assertNull(channel.readOutbound());
    assertEquals(requestId, report.requestId());
  }

  @Test
  void missingNegotiatedPacketsDisableOnlyTheAffectedOperations() {
    session.protocol().overrideAvailablePackets(CLIENTBOUND, Set.of("DISCONNECT"));
    assertFalse(cloud.requestPlayerStore(user, "key", ignored -> fail()));
    session.protocol().overrideAvailablePackets(SERVERBOUND, Set.of("PLAYER_LOGIN"));
    cloud.updatePlayerMetadata(user);
    assertFalse(cloud.setPlayerStore(user, "key", new JsonObject()));
    cloud.reportCommandExecution(user, "warn %player%", "warn Alice", "physics", "thresholds");
    assertNull(channel.readOutbound());
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}
